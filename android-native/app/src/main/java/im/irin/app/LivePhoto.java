package im.irin.app;

import java.io.*;
import java.util.*;
import java.util.function.Function;
import java.nio.*;
import java.nio.channels.FileChannel;

final class LivePhoto {
 record Clip(long start,long length){}
 // Only pair unique stems within one selection, entry or directory.
 static <T> Map<T,T> pairs(Collection<T> files,Function<T,String> name){
  Map<String,List<T>> photos=new HashMap<>(),movies=new HashMap<>();
  for(T file:files){
   String n=name.apply(file);
   if(n==null)continue;
   int dot=n.lastIndexOf('.');
   if(dot<=0)continue;
   String base=n.substring(0,dot).toLowerCase(Locale.ROOT),ext=n.substring(dot+1).toLowerCase(Locale.ROOT);
   var group=switch(ext){case "jpg","jpeg","heic","heif" -> photos;case "mov","mp4" -> movies;default -> null;};
   if(group!=null)group.computeIfAbsent(base,k->new ArrayList<>()).add(file);
  }
  Map<T,T> result=new HashMap<>();
  photos.forEach((base,list)->{List<T> video=movies.get(base);if(list.size()==1&&video!=null&&video.size()==1)result.put(list.get(0),video.get(0));});
  return result;
 }
 // Positional reads leave the shared decoder's file offset untouched.
 static Clip scan(FileChannel channel)throws IOException{
  long end=channel.size();if(end<32)return null;
  ByteBuffer buf=ByteBuffer.allocate(65536);
  int attempts=0,marker=0;
  for(long pos=0;pos<end&&!Thread.currentThread().isInterrupted();){
   buf.clear();int read=channel.read(buf,pos);if(read<=0)break;
   byte[] b=buf.array();
   for(int i=0;i<read;i++){
    marker=(marker<<8)|(b[i]&255);
    long start=pos+i-7;
    if(marker!=0x66747970||start<4)continue;
    Clip clip=movie(channel,start,end);
    if(clip!=null)return clip;
    if(++attempts>=32)return null;
   }
   pos+=read;
  }
  return null;
 }
 static Clip movie(FileChannel ch,long start,long end)throws IOException{
  ByteBuffer h=ByteBuffer.allocate(16);
  boolean moov=false,mdat=false;long pos=start;
  for(int n=0;n<256&&pos<=end-8;n++){
   h.clear();
   while(h.hasRemaining()&&pos+h.position()<end)if(ch.read(h,pos+h.position())<=0)return null;
   h.flip();
   long size=Integer.toUnsignedLong(h.getInt());int type=h.getInt(),header=8;
   if(size==1){if(h.remaining()<8)return null;size=h.getLong();header=16;}
   else if(size==0&&type==0x6d646174)size=end-pos;
   if(size<header||size>end-pos)return null;
   if(n==0&&(type!=0x66747970||size<header+8))return null;
   if(type==0x6d6f6f76&&size>header)moov=true;
   if(type==0x6d646174&&size>header)mdat=true;
   pos+=size;
   if(moov&&mdat)return new Clip(start,pos-start);
  }
  return null;
 }
 static void copy(InputStream in,OutputStream out,long limit)throws IOException{
  byte[] buf=new byte[65536];int n;
  while((n=in.read(buf))!=-1){
   if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
   if(n>limit)throw new IOException("照片和动态视频合计超出大小限制");
   out.write(buf,0,n);limit-=n;
  }
 }
}
