package im.irin.app;
import android.widget.*;
import android.view.*;
import java.time.*;
import java.util.*;
import org.json.*;
import static im.irin.app.Api.*;

final class Planner {
 final MainActivity a;
 final Modules m;
 Planner(MainActivity host){a=host;m=a.modules;}
 final HashMap<LocalDate,TextView> cells=new HashMap<>();
 LinearLayout dateBox,events;
 JSONArray rows=new JSONArray();
 void show(){
  LocalDate day=a.selectedDay;
  YearMonth month=YearMonth.from(day);
  LinearLayout calendar=a.body,agenda=a.body;
  if(a.getResources().getConfiguration().screenWidthDp>=760){
   LinearLayout split=a.row();split.setGravity(Gravity.TOP);a.body.addView(split,-1,-2);
   calendar=a.col();agenda=a.col();a.weight(split,calendar);a.hgap(split,18);a.weight(split,agenda);
  }
  dateBox=a.col();calendar.addView(dateBox);
  LinearLayout panel=a.card(calendar),head=a.row();panel.addView(head);
  panel.setPadding(a.dp(9),a.dp(10),a.dp(9),a.dp(12));
  head.addView(a.button("‹",false,()->select(a.selectedDay.minusMonths(1))),a.dp(44),-2);
  a.weight(head,a.button(day.getYear()+"年 "+day.getMonthValue()+"月",false,()->select(LocalDate.now(DiaryTime.ZONE))));
  head.addView(a.button("›",false,()->select(a.selectedDay.plusMonths(1))),a.dp(44),-2);
  head.getChildAt(0).setContentDescription("上个月");
  head.getChildAt(1).setContentDescription(day.getYear()+"年"+day.getMonthValue()+"月，回到今天");
  head.getChildAt(2).setContentDescription("下个月");
  for(int n=0;n<3;n++)a.tap(head.getChildAt(n),a.surface,15,false);
  a.gap(panel,8);LinearLayout week=a.row();panel.addView(week);a.gap(panel,6);
  for(String w:new String[]{"一","二","三","四","五","六","日"}){TextView t=a.text(w,13,("六".equals(w)||"日".equals(w))?Design.seal(a.dark):a.muted,false);t.setGravity(Gravity.CENTER);a.weight(week,t);}
  int start=month.atDay(1).getDayOfWeek().getValue()-1;
  cells.clear();
  for(int n=0;n<start+month.lengthOfMonth();n+=7){
   LinearLayout row=a.row();panel.addView(row);a.gap(panel,2);
   for(int j=0;j<7;j++){
    int i=n+j-start+1;
    if(i<1||i>month.lengthOfMonth()){a.weight(row,new Space(a));continue;}
    LocalDate date=month.atDay(i);
    TextView t=a.text(""+i,15,a.ink,false);
    t.setGravity(Gravity.CENTER);t.setMinHeight(a.dp(42));t.setFontFeatureSettings("tnum");
    t.setContentDescription(date.toString());t.setOnClickListener(v->{if(date.equals(a.selectedDay))choose(date);else select(date);});
    cells.put(date,t);a.weight(row,t);
   }
  }
  a.actions(agenda,"添加安排",()->choose(a.selectedDay),"AI 记录",()->smart(false));
  events=a.col();agenda.addView(events);
  paintDay();
  a.loadGet("/countdown/events",r->{rows=array(r,"events");paintDay();});
 }
 void paintDay(){
  LocalDate day=a.selectedDay;
  dateBox.removeAllViews();
  Scenery.dateCard(a,dateBox,day,()->select(LocalDate.now(DiaryTime.ZONE)));
  events.removeAllViews();
  a.gap(events,2);a.heading(events,DiaryTime.heading(day.toString())+" · 安排");
  String today=DiaryTime.today();
  cells.forEach((date,t)->{
   boolean sel=day.equals(date),now=date.toString().equals(today);
   t.setSelected(sel);t.setTextColor(sel?(a.dark?a.paper:0xffffffff):now?a.accent:a.ink);
   t.setTypeface(android.graphics.Typeface.create(t.getTypeface(),sel||now?680:485,false));
   a.tap(t,sel?Design.seal(a.dark):now?a.soft:a.surface,22,false);
   t.setCompoundDrawables(null,null,null,null);t.setPadding(0,0,0,0);
  });
  int count=0;
  for(int i=0;i<rows.length();i++){
   JSONObject j=rows.optJSONObject(i);if(j==null)continue;
   LocalDate date;
   try{date=LocalDate.parse(str(j,"target_date"));}catch(DateTimeException invalid){continue;}
   if(str(j,"repeat").equals("yearly"))date=date.withYear(day.getYear());
   TextView t=cells.get(date);
   if(t!=null){var dot=a.bg(t.getCurrentTextColor(),3,false);dot.setBounds(0,0,a.dp(4),a.dp(4));t.setCompoundDrawables(null,null,null,dot);t.setPadding(0,a.dp(4),0,0);}
   if(date.equals(day)){count++;a.listItem(events,str(j,"title"),str(j,"note"),()->edit(j,j,false));}
  }
  if(count==0)a.empty(events,"当天暂无安排");
 }
 void select(LocalDate d){
  if(d.equals(a.selectedDay))return;
  a.selectedDay=d;
  if(cells.containsKey(d))paintDay();else a.navigate("home");
 }
 void choose(LocalDate d){a.sheet(DiaryTime.heading(d.toString()),new String[]{"设置截止日","添加日程"},i->edit(null,obj("date",d.toString(),"kind",i==1?"schedule":"deadline"),false));}
 void smartButton(boolean sub){a.action(a.body,"AI 记录",false,()->smart(sub));}
 void smart(boolean sub){
  MainActivity.Form f=a.new Form();EditText input=f.field("描述要新增或修改的内容","",true);
  a.action(f.content,"语音输入",false,()->a.dictate(input));
  String module=sub?"subscription":a.current.equals("home")?"calendar":"countdown";
  int epoch=a.epoch;
  f.show("AI 记录","生成草稿",()->{
   String text=m.value(input);if(text.isEmpty()||text.length()>600)throw new IllegalArgumentException("请输入 1–600 字");
   return obj("text",text,"module",module,"today",DiaryTime.today());
  },body->{
   a.toast("正在解析…");
   a.run(()->{
    JSONObject draft=item(a.api.post("/planner/draft",body),"draft");
    JSONArray rows=array(a.api.get(sub?"/subscriptions/members":"/countdown/events"),sub?"members":"events");
    String key=m.first(draft,"original","title");JSONObject match=null;
    for(int i=0;i<rows.length();i++){
     JSONObject row=rows.getJSONObject(i);
     if(key.equalsIgnoreCase(str(row,sub?"name":"title"))){
      if(match!=null)throw new java.io.IOException("有多个同名条目，请在详情中编辑");
      match=row;
     }
    }
    if(match==null&&!str(draft,"original").isEmpty())throw new java.io.IOException("找不到要修改的条目");
    return new JSONObject[]{match,draft};
   },result->{if(epoch==a.epoch)edit(result[0],result[1],sub);});
  });
 }
 void edit(JSONObject old,JSONObject d,boolean sub){
  JSONObject before=old==null?obj():old;
  MainActivity.Form f=a.new Form();String name=m.first(d,"title","name");
  EditText title=f.field("名称",name,false);
  boolean schedule=str(d,"kind").equals("schedule")||str(before,"note").startsWith("日程 · ");
  JSONObject last=item(before,"current");
  String target=d.optString("date",sub?str(last,"expiry_date"):before.optString("target_date",a.selectedDay.toString()));
  EditText date=f.field(sub?"到期日期（可空）":"日期 YYYY-MM-DD",target,false);
  String previous=str(before,"note");
  String time=previous.matches("(?s)^日程 · [0-9]{2}:[0-9]{2}.*")?previous.substring(5,10):"09:00";
  EditText clock=schedule?f.field("时间 HH:mm",d.optString("time",time),false):null;
  EditText note=f.field("备注",d.optString("note",previous.replaceFirst("^日程 · [0-9:]+\\s*","")),true);
  EditText price=sub?f.field("金额（可空）",d.optString("price",str(last,"price")),false):null;
  EditText start=sub?f.field("开始日期",d.optString("start",last.optString("start_date",DiaryTime.today())),false):null;
  CheckBox renew=sub?f.check("自动续费",d.optBoolean("renew",before.optInt("auto_renew")==1)):null;
  String currency=d.optString("currency",last.optString("currency","CNY")),period=d.optString("period",last.optString("period","month"));
  if(sub)a.line(f.content,"币种 "+currency+" · 周期 "+period,14,false);
  f.show((old==null?"新增":"更新")+(sub?"订阅":schedule?"日程":"截止日"),"保存",()->{
   if(m.value(title).isEmpty())throw new IllegalArgumentException("请填写名称");
   String day=m.value(date);if(!day.isEmpty()||!sub)LocalDate.parse(day);
   if(!sub)return obj("title",m.value(title),"target_date",day,"note",(schedule?"日程 · "+LocalTime.parse(m.value(clock))+"  ":"")+m.value(note),"repeat",before.optString("repeat","none"),"pinned",before.optInt("pinned")==1||before.optBoolean("pinned"));
   JSONObject data=obj("name",m.value(title),"note",m.value(note),"auto_renew",renew.isChecked());
   if(!m.value(price).isEmpty()||!day.isEmpty()){
    JSONObject rec=obj("price",m.value(price).isEmpty()?0:Double.parseDouble(m.value(price)),"start_date",LocalDate.parse(m.value(start)).toString(),"currency",currency,"period",period,"note",str(last,"note"));
    if(!day.isEmpty())rec.put("expiry_date",day);
    data.put("record",rec);
   }
   return data;
  },data->a.run(()->{
   if(!sub)return old==null?a.api.post("/countdown/events",data):a.api.put("/countdown/events/"+m.id(old),data);
   if(old==null)return a.api.post("/subscriptions/members",data);
   JSONObject rec=(JSONObject)data.remove("record");
   if(rec!=null){rec.put("member_id",str(old,"id"));if(last.has("id"))a.api.patch("/subscriptions/records/"+m.id(last),rec);else a.api.post("/subscriptions/records",rec);}
   return a.api.patch("/subscriptions/members/"+m.id(old),data);
  },res->{if(!sub)a.selectedDay=LocalDate.parse(str(data,"target_date"));a.toast("已保存");m.refresh();}));
 }
}
