package im.irin.app;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ChatHistoryTest {
 @Test public void resumeInOriginalOrder() throws Exception {
  ArrayList<JSONObject> turns=new ArrayList<>();
  for(int n=0;n<14;n++)turns.add(new JSONObject().put("input","question"+n).put("text","answer"+n));
  JSONArray messages=ChatHistory.messages(turns,"continue");
  assertEquals(25,messages.length());
  assertEquals("question2",messages.getJSONObject(0).getString("content"));
  assertEquals("answer13",messages.getJSONObject(23).getString("content"));
  assertEquals("continue",messages.getJSONObject(24).getString("content"));
 }
 @Test public void longContextDropsWholePairs() throws Exception {
  JSONObject pair=new JSONObject().put("input","a").put("text","b".repeat(22000));
  assertEquals(3,ChatHistory.messages(Arrays.asList(pair,pair),"go").length());
  assertEquals(1,ChatHistory.messages(Collections.emptyList(),"new").length());
 }
}
