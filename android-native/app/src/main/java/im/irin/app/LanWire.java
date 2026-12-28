package im.irin.app;

import java.io.*;
import java.util.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.json.*;

// One request per TLS connection. Both fixed and streaming LocalSend bodies are supported.
final class LanWire {
 static final int PORT=53317;
 static final String API="/api/localsend/v2/";
 static final long MAX=32L*1024*1024*1024;
 static String hex(byte[] b){
  StringBuilder s=new StringBuilder();for(byte n:b)s.append(String.format(Locale.ROOT,"%02X",n&255));return s.toString();
 }
 static String fingerprint(java.security.cert.Certificate c)throws Exception{
  return hex(MessageDigest.getInstance("SHA-256").digest(c.getEncoded()));
 }
 static String name(String raw){
  String s=raw.replace('\\','/');s=s.substring(s.lastIndexOf('/')+1).replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim();
  if(s.isEmpty()||s.startsWith(".")||s.getBytes(StandardCharsets.UTF_8).length>220)throw new IllegalArgumentException("文件名无效或过长");
  return s;
 }
 static String line(InputStream in)throws IOException{
  StringBuilder s=new StringBuilder();
  for(int n=0;n<8192;n++){
   int c=in.read();if(c<0)throw new EOFException();
   if(c==13){if(in.read()!=10)throw new IOException();return s.toString();}
   if(c<32&&c!=9)throw new IOException();s.append((char)c);
  }
  throw new IOException("请求头过长");
 }
 final String method,path;
 final Map<String,String> params=new HashMap<>();
 final InputStream input;
 final boolean chunked,expect;
 final long length;
 LanWire(InputStream stream)throws Exception{
  input=new BufferedInputStream(stream,65536);
  String[] first=line(input).split(" ");
  if(first.length!=3||!first[1].startsWith(API)||!first[2].equals("HTTP/1.1"))throw new IOException();
  method=first[0];
  URI uri=URI.create(first[1]);path=uri.getRawPath().substring(API.length());
  if(uri.getRawQuery()!=null)for(String pair:uri.getRawQuery().split("&")){
   String[] kv=pair.split("=",2);if(kv.length==2)params.put(kv[0],URLDecoder.decode(kv[1],"UTF-8"));
  }
  Map<String,String> headers=new HashMap<>();int size=0;
  while(true){
   String l=line(input);if(l.isEmpty())break;
   size+=l.length();int i=l.indexOf(':');if(size>32768||i<1)throw new IOException();
   String k=l.substring(0,i).trim().toLowerCase(Locale.ROOT);
   if(headers.put(k,l.substring(i+1).trim())!=null&&(k.equals("content-length")||k.equals("transfer-encoding")))throw new IOException();
  }
  expect="100-continue".equalsIgnoreCase(headers.get("expect"));
  chunked="chunked".equalsIgnoreCase(headers.get("transfer-encoding"));
  if(headers.containsKey("transfer-encoding")&&(!chunked||headers.containsKey("content-length")))throw new IOException();
  length=Long.parseLong(headers.getOrDefault("content-length","0"));
  if(length<0||length>MAX)throw new IOException();
 }
 interface Progress{void bytes(long n)throws IOException;}
 long transfer(OutputStream out,long limit,Progress tick)throws IOException{
  byte[] buf=new byte[65536];long total=0;
  do{
   long left=chunked?Long.parseLong(line(input).split(";",2)[0].trim(),16):length;
   if(left<0||left>limit-total)throw new IOException("大小超出声明值");
   if(chunked&&left==0){if(!line(input).isEmpty())throw new IOException();break;}
   while(left>0){
    int n=input.read(buf,0,(int)Math.min(left,buf.length));if(n<0)throw new EOFException();
    out.write(buf,0,n);left-=n;total+=n;tick.bytes(total);
   }
   if(chunked&&!line(input).isEmpty())throw new IOException();
  }while(chunked);
  return total;
 }
 JSONObject json()throws Exception{
  ByteArrayOutputStream out=new ByteArrayOutputStream();transfer(out,262144,n->{});
  return new JSONObject(out.toString("UTF-8"));
 }
 static void respond(OutputStream out,int code,JSONObject data)throws IOException{
  byte[] b=data==null?new byte[0]:data.toString().getBytes(StandardCharsets.UTF_8);
  out.write(("HTTP/1.1 "+code+(code==200?" OK":" Error")+"\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: "+b.length+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
  out.write(b);out.flush();
 }
}
