package im.irin.app;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.*;
import java.util.concurrent.*;
import okhttp3.*;

public class LanWireTest {
 LanWire read(String headers,String data)throws Exception{
  return new LanWire(new ByteArrayInputStream(("POST /api/localsend/v2/upload?sessionId=x&fileId=42&token=hello%20world HTTP/1.1\r\n"+headers+"\r\n\r\n"+data).getBytes(StandardCharsets.UTF_8)));
 }
 @Test public void streaming()throws Exception{
  for(LanWire req:new LanWire[]{read("Content-Length: 5","hello"),read("Transfer-Encoding: chunked","2\r\nhe\r\n3\r\nllo\r\n0\r\n\r\n")}){
   ByteArrayOutputStream out=new ByteArrayOutputStream();
   assertEquals(5,req.transfer(out,5,n->{}));assertEquals("hello",out.toString("UTF-8"));
   assertEquals("hello world",req.params.get("token"));assertEquals("upload",req.path);
  }
  assertThrows(IOException.class,()->read("Content-Length: 6","hello").transfer(new ByteArrayOutputStream(),6,n->{}));
  assertThrows(IOException.class,()->read("Content-Length: 5","hello").transfer(new ByteArrayOutputStream(),4,n->{}));
  assertThrows(IOException.class,()->read("Content-Length: 5\r\nTransfer-Encoding: chunked",""));
  assertEquals("ok.pdf",LanWire.name("../../ok.pdf"));assertThrows(IllegalArgumentException.class,()->LanWire.name(".."));
 }
 @Test public void encryptedLocalTransfer()throws Exception{
  LanTls server=new LanTls(),sender=new LanTls();
  try(SSLServerSocket listener=(SSLServerSocket)server.credentials.sslContext().getServerSocketFactory().createServerSocket(0,4,java.net.InetAddress.getByName("127.0.0.1"))){
   listener.setSoTimeout(7000);
   FutureTask<String> result=new FutureTask<>(()->{
    try(java.net.Socket socket=listener.accept()){
     socket.setSoTimeout(5000);
     LanWire req=new LanWire(socket.getInputStream());ByteArrayOutputStream buf=new ByteArrayOutputStream();
     req.transfer(buf,1024,n->{});LanWire.respond(socket.getOutputStream(),200,null);return buf.toString("UTF-8");
    }
   });
   new Thread(result).start();
   String url="https://127.0.0.1:"+listener.getLocalPort()+LanWire.API+"upload";
   Request req=new Request.Builder().url(url).post(RequestBody.create("test",MediaType.get("application/octet-stream"))).build();
   try(Response res=sender.client("127.0.0.1",server.id).newCall(req).execute()){assertEquals(200,res.code());}
   assertEquals("test",result.get(7,TimeUnit.SECONDS));
   assertThrows(java.security.cert.CertificateException.class,()->new LanTls.PeerTrust(sender.id).checkServerTrusted(new java.security.cert.X509Certificate[]{server.self.certificate()},"EC"));
  }
 }
}
