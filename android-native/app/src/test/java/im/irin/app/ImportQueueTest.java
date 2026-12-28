package im.irin.app;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

public class ImportQueueTest {
 @Test public void pictureLimits(){
  assertTrue(ImportMedia.eligible(50L*1024*1024,"image/heic"));
  assertTrue(ImportMedia.eligible(1024,"video/webm"));
  assertFalse(ImportMedia.eligible(50L*1024*1024+1,"image/jpeg"));
  assertFalse(ImportMedia.eligible(0,"image/png"));
  for(String kind:new String[]{"audio/mp4","text/plain","application/zip","application/pdf","image/fake",""})
   assertFalse(ImportMedia.eligible(10,kind));
 }
 @Test public void mediaOnlySelection()throws Exception{
  JSONObject data=new JSONObject().put("name","document.jpg").put("mime","image/jpeg").put("size",20);
  assertFalse(ImportQueue.media(new Inbox.Item(new File("a"),new File("b"),data)));
  data.put("media","video/mp4").put("mime","application/octet-stream");
  assertTrue(ImportQueue.media(new Inbox.Item(new File("a"),new File("b"),data)));
 }
 @Test public void duplicatesAndLongNames(){
  Set<String> used=new HashSet<>();
  assertEquals("合同.pdf",LocalSend.uniqueName("合同.pdf",used));
  assertEquals("合同 (2).pdf",LocalSend.uniqueName("合同.pdf",used));
  assertEquals("文件.env",LocalSend.uniqueName(".env",used));
  String s=LocalSend.uniqueName("春".repeat(100)+".zip",used);
  assertTrue(s.endsWith(".zip"));assertTrue(s.getBytes(StandardCharsets.UTF_8).length<=220);
 }
}
