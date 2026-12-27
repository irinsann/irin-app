package im.irin.app;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class OriginalCacheTest {
 @Rule public TemporaryFolder folder=new TemporaryFolder();
 @Test public void originalBytesAndClear()throws Exception{
  OriginalCache c=new OriginalCache(folder.getRoot(),OriginalCache.LIMIT);
  byte[] image={7,1,3,5,9};
  try(FileInputStream in=c.read("one",out->out.write(image))){assertArrayEquals(image,in.readAllBytes());}
  try(FileInputStream in=c.read("one",out->fail())){assertArrayEquals(image,in.readAllBytes());}
  assertEquals(image.length,c.used());c.clear();assertEquals(0,c.used());
 }
 @Test public void failureDoesNotPublish()throws Exception{
  OriginalCache c=new OriginalCache(folder.getRoot(),1024);
  try{c.read("a",o->{o.write(1);throw new IOException();});fail();}catch(IOException expected){}
  assertEquals(0,c.used());
  try{c.read("b",o->o.write(new byte[1025]));fail();}catch(IOException expected){}
  assertEquals(0,c.used());
 }
 @Test public void evictColdOnly()throws Exception{
  OriginalCache c=new OriginalCache(folder.getRoot(),524288);
  byte[] b=new byte[262144];
  c.read("a",o->o.write(b)).close();c.read("b",o->o.write(b)).close();
  for(File f:folder.getRoot().listFiles())assertTrue(f.setLastModified(10000));
  c.read("a",o->fail()).close();c.read("c",o->o.write(b)).close();
  c.read("a",o->fail()).close();c.read("c",o->fail()).close();
  assertEquals(524288,c.used());
 }
 @Test public void deduplicate()throws Exception{
  OriginalCache c=new OriginalCache(folder.getRoot(),OriginalCache.LIMIT);
  AtomicInteger writes=new AtomicInteger();ExecutorService pool=Executors.newFixedThreadPool(2);
  Callable<Integer> job=()->{try(FileInputStream in=c.read("same",o->{writes.incrementAndGet();o.write(42);})){return in.read();}};
  try{Future<Integer> x=pool.submit(job),y=pool.submit(job);assertEquals(42,x.get().intValue());assertEquals(42,y.get().intValue());assertEquals(1,writes.get());}finally{pool.shutdownNow();}
 }
 @Test public void purgeDuringWrite()throws Exception{
  OriginalCache c=new OriginalCache(folder.getRoot(),OriginalCache.LIMIT);
  try{c.read("a",o->{o.write(1);c.clear();});fail();}catch(IOException expected){}
  assertEquals(0,c.used());
 }
 @Test public void weekday(){assertEquals("2000年1月1日  星期六",DiaryTime.heading("2000-01-01"));assertEquals("2024年2月29日  星期四",DiaryTime.heading("2024-02-29"));}
}
