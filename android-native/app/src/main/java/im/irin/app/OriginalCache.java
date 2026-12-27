package im.irin.app;

import java.io.*;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

// Store original image bytes only. Readers hold an open descriptor across eviction.
final class OriginalCache {
 static final long LIMIT=2_000_000_000L;
 private static final Object LOCK=new Object();
 private static final Object[] lanes=new Object[32];
 private static final Map<File,Long> pending=new HashMap<>();
 private static long generation;
 static{Arrays.setAll(lanes,i->new Object());}
 interface Writer { void write(OutputStream out)throws Exception; }
 private final File dir;
 volatile long limit;
 void resize(long cap)throws IOException{
  synchronized(LOCK){limit=cap;File sentinel=new File(dir,"limit.part");try{reserve(sentinel,0);}finally{pending.remove(sentinel);}}
 }
 OriginalCache(File dir,long limit){this.dir=dir;this.limit=limit;}
 private File[] files()throws IOException{
  if(!dir.isDirectory()&&!dir.mkdirs()&&!dir.isDirectory())throw new IOException("无法创建图片缓存");
  File[] files=dir.listFiles();if(files==null)throw new IOException("缓存目录不可读");return files;
 }
 private void reserve(File part,long size)throws IOException{
  if(size>limit)throw new IOException("原图超过缓存上限");
  File[] all=files();long total=size;
  for(File f:all){
   if(f.equals(part))continue;
   if(pending.containsKey(f))total+=pending.get(f);
   else if(f.getName().endsWith(".part")&&f.delete())continue;
   else total+=f.length();
  }
  if(total>limit){
   Arrays.sort(all,Comparator.comparingLong(File::lastModified));
   for(File f:all){
    if(f.equals(part)||pending.containsKey(f))continue;
    long len=f.length();if(f.delete())total-=len;
    if(total<=limit)break;
   }
  }
  if(total>limit)throw new IOException("缓存空间不足");
  pending.put(part,size);
 }
 private static String key(String source)throws Exception{
  byte[] hash=MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
  return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
 }
 long used()throws IOException{synchronized(LOCK){long n=0;for(File f:files())n+=f.length();return n;}}
 void clear()throws IOException{
  synchronized(LOCK){generation++;for(File f:files())if(!f.delete()&&f.exists())throw new IOException("未能清空缓存");}
 }
 FileInputStream read(String source,Writer writer)throws Exception{
  File target=new File(dir,key(source)+".original");long ticket;
  synchronized(LOCK){ticket=generation;}
  synchronized(lanes[Math.floorMod(target.hashCode(),lanes.length)]){
   File part;
   synchronized(LOCK){
    if(ticket!=generation)throw new InterruptedIOException();
    if(target.isFile()&&target.length()>0){
     target.setLastModified(System.currentTimeMillis());return new FileInputStream(target);
    }
    if(!dir.isDirectory())files();
    part=File.createTempFile("in-",".part",dir);pending.put(part,0L);
   }
   try{
    try(FileOutputStream file=new FileOutputStream(part)){
     OutputStream out=new OutputStream(){
      long count,capacity;
      public void write(int v)throws IOException{write(new byte[]{(byte)v},0,1);}
      public void write(byte[] bytes,int off,int len)throws IOException{
       long next=count+len;
       if(next>capacity)synchronized(LOCK){
        if(ticket!=generation)throw new InterruptedIOException();
        capacity=Math.min(limit,Math.max(next,capacity==0?Math.min(limit,262144L):capacity+1048576L));
        if(next>limit)throw new IOException("文件过大");
        reserve(part,capacity);
       }
       file.write(bytes,off,len);count=next;
      }
     };
     writer.write(out);
    }
    synchronized(LOCK){
     if(ticket!=generation||part.length()==0||!part.renameTo(target))throw new IOException("原图未完整保存");
     pending.remove(part);return new FileInputStream(target);
    }
   }finally{synchronized(LOCK){pending.remove(part);part.delete();}}
  }
 }
}
