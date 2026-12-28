package im.irin.app;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.*;
import static im.irin.app.Inventory.*;
public class InventoryTest {
 JSONObject example()throws Exception{
  return new JSONObject().put("id","aa").put("name","=测试,\"逗号\"").put("category","数码")
   .put("tags","学习,日常").put("icon","📦").put("image","").put("note","第一行\r\n第二行").put("link","")
   .put("state","已出掉").put("price",50000).put("recovery",20000).put("uses",3).put("deleted",false)
   .put("bought","2024-02-28").put("retired","2024-03-01")
   .put("fees",new JSONArray().put(new JSONObject().put("amount",6000).put("date","2024-02-29").put("name","维修")));
 }
 @Test public void cost()throws Exception{
  JSONObject x=example();assertEquals(56000,gross(x));assertEquals(36000,net(x));
  assertEquals(3,days(x,"2026-01-01"));assertEquals(12000,daily(x,"2026-01-01"),0);
  assertEquals(1999,cents("19.99"));assertThrows(IllegalArgumentException.class,()->cents("1.234"));
  x.put("state","使用中").put("retired","").put("recovery",0);
  assertEquals(1,days(x,"2024-02-28"));
 }
 @Test public void csvAndJson()throws Exception{
  JSONArray rows=new JSONArray().put(example());
  validate(rows,"2025-01-01");
  String data=csv(rows);assertTrue(data.contains("'=测试"));
  assertEquals(data,csv(parse(data)));
  assertEquals(data,csv(parse(new JSONObject().put("version",1).put("items",rows).toString())));
  assertThrows(Exception.class,()->validate(new JSONArray().put(example()).put(example()),"2025-01-01"));
  assertThrows(Exception.class,()->validate(new JSONArray().put(example().put("retired","2024-02-27")),"2025-01-01"));
  assertThrows(Exception.class,()->parse(HEADER+"\n\"unfinished"));
 }
}
