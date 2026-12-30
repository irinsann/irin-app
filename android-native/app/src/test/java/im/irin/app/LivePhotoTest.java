package im.irin.app;
import static org.junit.Assert.*;
import org.junit.Test;
import java.io.*;
import java.util.*;
import java.util.function.Function;

public class LivePhotoTest {
 @Test public void pairsOnlyUniqueStems(){
  var pair=LivePhoto.pairs(List.of("a.HEIC","A.mov","b.jpg","x.mp4"),Function.identity());
  assertEquals(Map.of("a.HEIC","A.mov"),pair);
  assertTrue(LivePhoto.pairs(List.of("a.jpg","A.mov","a.heic"),Function.identity()).isEmpty());
 }
 @Test public void completeMovieAcrossBufferBoundary()throws Exception{
  File file=File.createTempFile("motion",".jpg");
  try(RandomAccessFile f=new RandomAccessFile(file,"rw")){
   f.seek(65530);f.writeInt(16);f.writeBytes("ftypisom0000");
   f.writeInt(12);f.writeBytes("mdatdata");f.writeInt(12);f.writeBytes("moovinfo");f.writeBytes("SEFT");
   f.seek(7);
   assertEquals(new LivePhoto.Clip(65530,40),LivePhoto.scan(f.getChannel()));
   assertEquals(7,f.getFilePointer());
   f.setLength(65569);assertNull(LivePhoto.scan(f.getChannel()));
   f.setLength(20);assertNull(LivePhoto.scan(f.getChannel()));
  }finally{file.delete();}
 }
 @Test public void sizeLimit()throws Exception{
  assertThrows(IOException.class,()->LivePhoto.copy(new ByteArrayInputStream(new byte[4]),new ByteArrayOutputStream(),3));
 }
}
