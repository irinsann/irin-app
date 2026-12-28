package im.irin.app;

import org.json.*;
import java.util.*;
import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;

final class Inventory {
 static final String[] STATES={"使用中","闲置","已出掉","报废","心愿"};
 static final String[] FIELDS={"id","name","category","tags","icon","image","link","note","state","price","bought","retired","recovery","uses","deleted","fees"};
 static final String HEADER="编号,名称,分类,标签,图标,图片,链接,备注,状态,购买或预估价_分,购买日期,退役日期,回血_分,使用次数,已删除,关联费用_JSON";
 static final int CAP=990000;
 static void require(boolean ok,String msg){if(!ok)throw new IllegalArgumentException(msg);}
 static long cents(String s){
  require(s.matches("[0-9]{1,9}([.][0-9]{1,2})?"),"金额需为非负数，最多两位小数");
  return new BigDecimal(s).movePointRight(2).longValueExact();
 }
 static String money(long n){return BigDecimal.valueOf(n,2).toPlainString();}
 static String yuan(double n){return String.format(Locale.CHINA,"¥%.2f",n/100);}
 static boolean retired(String s){return "已出掉".equals(s)||"报废".equals(s);}
 static LocalDate date(String s){
  require(s.matches("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}"),"日期请填写 YYYY-MM-DD");
  try{return LocalDate.parse(s);}catch(Exception e){throw new IllegalArgumentException("日期不存在："+s);}
 }
 static long number(JSONObject j,String key,long max){
  Object n=j.opt(key);
  require((n instanceof Integer||n instanceof Long)&&j.optLong(key)>=0&&j.optLong(key)<=max,"无效数值："+key);
  return j.optLong(key);
 }
 static String string(JSONObject j,String key,int max){
  require(j.opt(key) instanceof String&&j.optString(key).length()<=max,"字段缺失或过长："+key);
  return j.optString(key);
 }
 static long gross(JSONObject x){
  long total=x.optLong("price");JSONArray fees=x.optJSONArray("fees");
  for(int i=0;i<fees.length();i++)total+=fees.optJSONObject(i).optLong("amount");
  return total;
 }
 static long net(JSONObject x){return gross(x)-x.optLong("recovery");}
 static long days(JSONObject x,String today){
  return 1+ChronoUnit.DAYS.between(date(x.optString("bought")),date(retired(x.optString("state"))?x.optString("retired"):today));
 }
 static double daily(JSONObject x,String today){return (double)net(x)/days(x,today);}
 static void validate(JSONArray rows,String today)throws Exception{
  require(rows.length()<=2000,"最多 2000 条记录");
  Set<String> ids=new HashSet<>();
  for(int i=0;i<rows.length();i++){
   JSONObject x=rows.getJSONObject(i);
   String id=string(x,"id",80);
   require(id.matches("[a-zA-Z0-9_-]+")&&ids.add(id),"编号无效或重复");
   require(!string(x,"name",120).trim().isEmpty()&&!string(x,"category",60).trim().isEmpty(),"请填写名称和分类");
   string(x,"tags",300);string(x,"icon",32);string(x,"note",3000);string(x,"link",2048);
   String image=string(x,"image",2048);
   require(image.isEmpty()||image.matches("https://[^\\s]+"),"图片需使用 HTTPS 地址");
   String state=string(x,"state",10);
   require(Arrays.asList(STATES).contains(state)&&x.opt("deleted") instanceof Boolean,"状态无效");
   number(x,"price",99999999999L);number(x,"uses",1000000000);number(x,"recovery",99999999999L);
   JSONArray fees=x.getJSONArray("fees");
   require(fees.length()<=500,"每件物品最多 500 笔费用");
   String end=string(x,"retired",10),begin=string(x,"bought",10);
   if(!retired(state))require(end.isEmpty()&&x.optLong("recovery")==0,"未退役不能结算");
   if(state.equals("心愿")){
    require(begin.isEmpty()&&fees.length()==0&&x.optLong("uses")==0,"心愿不能有使用数据");continue;
   }
   if(!retired(state))end=today;
   require(!date(end).isBefore(date(begin))&&end.compareTo(today)<=0,"购买日不能晚于退役日，日期不能在未来");
   for(int f=0;f<fees.length();f++){
    JSONObject fee=fees.getJSONObject(f);
    require(!string(fee,"name",80).trim().isEmpty(),"请填写费用名称");
    number(fee,"amount",99999999999L);
    String when=string(fee,"date",10);date(when);
    require(when.compareTo(begin)>=0&&when.compareTo(end)<=0,"费用日期须在购买和结算之间");
   }
   require(gross(x)<=999999999999L,"总成本超过上限");
  }
  require(rows.toString().getBytes(StandardCharsets.UTF_8).length<=CAP,"归物容量不足，请先导出备份");
 }
 static String csv(JSONArray rows)throws Exception{
  StringBuilder out=new StringBuilder("\ufeff"+HEADER+"\r\n");
  for(int i=0;i<rows.length();i++){
   JSONObject row=rows.getJSONObject(i);
   for(int j=0;j<FIELDS.length;j++){
    String v=row.get(FIELDS[j]).toString();
    if(v.matches("(?s)^[\\s]*[=+@'\\-].*")||v.startsWith("\t")||v.startsWith("\r"))v="'"+v;
    if(j!=0)out.append(',');
    out.append('"').append(v.replace("\"","\"\"")).append('"');
   }
   out.append("\r\n");
  }
  return out.toString();
 }
 static JSONArray parse(String source)throws Exception{
  String s=source.startsWith("\ufeff")?source.substring(1):source;
  if(s.trim().startsWith("{")){
   JSONObject wrapper=new JSONObject(s);
   require(wrapper.getInt("version")==1,"不支持的备份版本");
   return wrapper.getJSONArray("items");
  }
  if(s.trim().startsWith("["))return new JSONArray(s);
  require(s.startsWith(HEADER+"\r\n")||s.startsWith(HEADER+"\n"),"请选择归物导出的 JSON 或 CSV");
  JSONArray result=new JSONArray();List<String> row=new ArrayList<>();
  StringBuilder field=new StringBuilder();boolean quoted=false,closed=false;
  for(int i=s.indexOf('\n')+1;i<=s.length();i++){
   char c=i==s.length()?'\n':s.charAt(i);
   if(quoted){
    if(c!='"')field.append(c);
    else if(i+1<s.length()&&s.charAt(i+1)=='"'){field.append('"');i++;}
    else{quoted=false;closed=true;}
   }else if(c==','||c=='\n'||c=='\r'){
    String v=field.toString();row.add(v.startsWith("'")?v.substring(1):v);field.setLength(0);closed=false;
    if(c==',')continue;
    if(c=='\r'&&i+1<s.length()&&s.charAt(i+1)=='\n')i++;
    if(row.size()==1&&row.get(0).isEmpty()){row.clear();continue;}
    require(row.size()==FIELDS.length,"CSV 列数不一致");
    JSONObject x=new JSONObject();
    for(int j=0;j<FIELDS.length;j++){
     String k=FIELDS[j],value=row.get(j);
     if(k.equals("fees"))x.put(k,new JSONArray(value));
     else if(k.equals("deleted")){require(value.equals("true")||value.equals("false"),"删除状态无效");x.put(k,Boolean.parseBoolean(value));}
     else if(k.equals("price")||k.equals("recovery")||k.equals("uses"))x.put(k,Long.parseLong(value));
     else x.put(k,value);
    }
    result.put(x);row.clear();
   }else if(c=='"'&&field.length()==0&&!closed)quoted=true;
   else{require(!closed&&c!='"',"CSV 引号错误");field.append(c);}
  }
  require(!quoted&&row.isEmpty(),"CSV 不完整");return result;
 }
}
