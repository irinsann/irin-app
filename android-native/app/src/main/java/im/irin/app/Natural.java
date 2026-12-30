package im.irin.app;

import java.time.*;
import java.util.*;
import java.util.regex.*;
import java.text.Normalizer;

/** Pure rules only for unambiguous input. Unknown grammar stays intact for AI. */
final class Natural {
 static final String[] KEYS={"auto","calendar","countdown","subscription","ledger"};
 static final String[] LABELS={"自动判断","日程","倒数日","订阅","记账"};
 static final String N="[零〇一二两三四五六七八九十\\d]{1,3}";
 static final Pattern DATE=Pattern.compile("大后天|后天|明天|明日|今天|今日|昨天|前天|("+N+")天后|(下下|下|这|本)?(?:周|星期|礼拜)([一二三四五六日天])|(?:(\\d{4})年)?("+N+")月("+N+")[号日]|(\\d{4}-\\d{2}-\\d{2})");
 static final Pattern CLOCK=Pattern.compile("(凌晨|早上|早晨|上午|中午|下午|傍晚|晚上)?\\s*("+N+")(?:点钟?|时|:)(半|一刻|三刻|"+N+"分?)?");
 static final Pattern CASH=Pattern.compile("([零〇一二两三四五六七八九十百千万\\d]+(?:[.点]\\d+)?)(块钱?|元|人民币|美元|美金)(?:([一二两三四五六七八九\\d])(?:毛|角)?)?");
 static List<String> split(String s){
  List<String> parts=new ArrayList<>();
  for(String p:s.split("[;；\\r\\n。]+|(?:然后|接着)?再记一笔|下一条")){
   p=p.trim().replaceAll("^[，,\\s]+|[，,\\s]+$","");
   if(!p.isEmpty())parts.add(p);
  }
  return parts;
 }
 static boolean change(String s){return s.matches(".*(改成|改为|改到|修改|调整|更改|延后|提前|推迟|延期|更新|换成|改一下|移到|改至|改名|取消自动续费|关闭自动续费|开启自动续费).*");}
 static String route(String s){
  if(s.matches(".*(订阅|续费|会员到期|包月|包年|月费|年费|每月.{0,8}(元|美元|块)).*"))return "subscription";
  if(s.matches(".*(倒数日|倒计时|截止|纪念日|生日).*"))return "countdown";
  if(s.matches(".*(提醒|开会|会议|日程|安排|预约).*"))return "calendar";
  if(CASH.matcher(s).find()||s.matches(".*(记账|支出|收入|转账|报销|实付|到账|花了|打车|早餐|午饭|晚饭|工资|[¥￥$]\\d).*"))return "ledger";
  return "calendar";
 }
 static int num(String raw){
  String s=raw.replace('两','二').replace('〇','零');
  if(s.matches("\\d+"))return Integer.parseInt(s);
  if(!s.matches("[一二三四五六七八九]?十[一二三四五六七八九]?|[零一二三四五六七八九]{1,2}"))throw new IllegalArgumentException("请核对数字");
  int i=s.indexOf('十');
  if(i>=0)return (i==0?1:num(s.substring(0,i)))*10+(i==s.length()-1?0:num(s.substring(i+1)));
  int n=0;for(char c:s.toCharArray())n=10*n+"零一二三四五六七八九".indexOf(c);
  return n;
 }
 static LocalDate date(Matcher m,LocalDate now){
  if(m.group(1)!=null)return now.plusDays(num(m.group(1)));
  if(m.group(3)!=null){
   int day="一二三四五六日天".indexOf(m.group(3))+1;
   int delta=Math.min(day,7)-now.getDayOfWeek().getValue();
   String prefix=m.group(2);
   if(prefix==null&&delta<0)delta+=7;
   if("下".equals(prefix))delta+=7;
   if("下下".equals(prefix))delta+=14;
   return now.plusDays(delta);
  }
  if(m.group(7)!=null)return LocalDate.parse(m.group(7));
  if(m.group(5)!=null){
   int month=num(m.group(5)),day=num(m.group(6));
   int year=m.group(4)==null?now.getYear():Integer.parseInt(m.group(4));
   if(m.group(4)==null&&(month<now.getMonthValue()||month==now.getMonthValue()&&day<now.getDayOfMonth()))year++;
   return LocalDate.of(year,month,day);
  }
  return now.plusDays(switch(m.group()){case "前天"->-2;case "昨天"->-1;case "明天","明日"->1;case "后天"->2;case "大后天"->3;default->0;});
 }
 static String time(Matcher m){
  int h=num(m.group(2));String part=m.group(1),min=m.group(3);
  if(m.group().endsWith(":"))throw new IllegalArgumentException("请补全分钟");
  int minutes=min==null?0:switch(min){case "半"->30;case "一刻"->15;case "三刻"->45;default->num(min.replace("分",""));};
  if(part!=null){
   if(part.matches("下午|傍晚|晚上")&&h<12||part.equals("中午")&&h>=1&&h<=3)h+=12;
   if(part.equals("凌晨")&&h==12)h=0;
  }
  return LocalTime.of(h,minutes).toString();
 }
 static Map<String,String> quick(String raw,LocalDate today,boolean deadline){
  String s=Normalizer.normalize(raw,Normalizer.Form.NFKC).trim();
  if(s.length()>160||change(s)||s.matches(".*(每天|每周|每月|每年|工作日|重复|取消|删除|分钟后|小时后|个小时|点多|左右|备注|提前|提醒时间|[，,、]|或者|到期|明年|去年|今晚|明早|明晚|后晚|下个周|下个星期|上个星期|下个礼拜|上个礼拜|下下个月|下个月|上周|上星期|农历).*"))return null;
  Matcher d=DATE.matcher(s);if(!d.find())return null;
  LocalDate day=date(d,today);
  if(d.find())return null;
  s=d.replaceFirst("").trim();
  Matcher t=CLOCK.matcher(s);String clock=null;
  if(t.find()){
   if(t.group().matches(".*晚上(12|十二)点.*"))return null;
   clock=time(t);if(t.find())return null;
   s=t.replaceFirst("").trim();
  }
  if(s.matches(".*(上午|下午|早上|中午|晚上|凌晨|傍晚|今晚|明早|明晚|[0-9]点|[0-9]:|[到至]?[0-9]+分|[0-9]+号).*"))return null;
  s=s.replaceFirst("^(?:(?:请|帮我|给我|提醒我|添加|安排|新建|设置|创建|一个|日程|倒计时|倒数日|截止日|记一下|记得)\\s*)+","").replaceFirst("(截止|到期)$","").trim();
  if(s.isEmpty()||s.length()>70||s.matches(".*(之后|之前|改|每隔|直到|点半|[0-9]时|点到|至|持续|小时).*"))return null;
  Map<String,String> out=new HashMap<>();
  out.put("title",s);out.put("date",day.toString());
  out.put("kind",clock==null&&deadline?"deadline":"schedule");
  if(clock!=null)out.put("time",clock);
  return out;
 }
 static String money(String s){
  Matcher m=CASH.matcher(s);StringBuffer out=new StringBuffer();
  while(m.find()){
   String whole=m.group(1);
   if(whole.matches(".*[十百千万].*")&&!whole.matches("[一二三四五六七八九两]?十[一二三四五六七八九]?"))continue;
   if(whole.matches("\\d+[.点]\\d+")||whole.length()>3&&!whole.matches("\\d+"))continue;
   if(m.group(3)!=null&&m.end()<s.length()&&Character.isDigit(s.charAt(m.end())))continue;
   if(m.group(3)==null&&whole.matches("\\d+"))continue;
   try{
    String value=whole.matches("\\d+")?whole:String.valueOf(num(whole));
    if(m.group(3)!=null)value+="."+num(m.group(3));
    m.appendReplacement(out,Matcher.quoteReplacement(value+(m.group(2).startsWith("美")?"美元":"元")));
   }catch(IllegalArgumentException ignored){}
  }
  return m.appendTail(out).toString();
 }
}
