package im.irin.app;
import java.time.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class NaturalTest {
 final LocalDate today=LocalDate.of(2026,12,31);
 @Test public void speech(){
  var draft=Natural.quick("提醒我明天下午三点半开会",today,false);
  assertEquals("开会",draft.get("title"));
  assertEquals("2027-01-01",draft.get("date"));
  assertEquals("15:30",draft.get("time"));
  assertEquals("18:45",Natural.quick("下周一晚上六点三刻取快递",today,false).get("time"));
  assertEquals("08:05",Natural.quick("明天８：０５上课",today,false).get("time"));
 }
 @Test public void dates(){
  assertEquals("2027-01-04",Natural.quick("下周一开会",today,false).get("date"));
  assertEquals("2027-01-03",Natural.quick("三天后交作业",today,true).get("date"));
  assertEquals("2027-01-02",Natural.quick("一月二号考试",today,true).get("date"));
  assertEquals("deadline",Natural.quick("下周五交作业截止",today,true).get("kind"));
  assertThrows(DateTimeException.class,()->Natural.quick("2月30号开会",today,false));
  assertThrows(DateTimeException.class,()->Natural.quick("今天25:30出发",today,false));
 }
 @Test public void conservative(){
  assertNull(Natural.quick("把开会改到明天",today,false));
  assertNull(Natural.quick("明天和后天下午开会",today,false));
  assertNull(Natural.quick("明天上午开会",today,false));
  assertNull(Natural.quick("明天三点到五点上课",today,false));
  assertTrue(Natural.change("将开会时间推迟到明天"));
  assertFalse(Natural.change("明天开会"));
 }
 @Test public void queue(){
  assertEquals(List.of("午饭20元","明天上课","会员续费","考试截止"),Natural.split("午饭20元；明天上课。\n会员续费 下一条考试截止"));
  assertEquals("subscription",Natural.route("会员续费20美元"));
  assertEquals("ledger",Natural.route("午饭二十五块五"));
  assertEquals("countdown",Natural.route("下周五交作业截止"));
  assertEquals("calendar",Natural.route("明天开会"));
 }
 @Test public void money(){
  assertEquals("午饭25.5元",Natural.money("午饭二十五块五"));
  assertEquals("20美元",Natural.money("二十美元"));
  assertEquals("原价30元实付19.99元",Natural.money("原价三十元实付19.99元"));
  assertEquals("一百二十元",Natural.money("一百二十元"));
 }
}
