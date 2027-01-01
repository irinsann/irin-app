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
   calendar=a.col();agenda=a.col();a.weight(split,calendar);a.hgap(split,Design.CONTROL_GAP);a.weight(split,agenda);
  }
  dateBox=a.col();calendar.addView(dateBox);
  LinearLayout panel=a.card(calendar),head=a.row();panel.addView(head);
  head.addView(a.button("‹",false,()->select(a.selectedDay.minusMonths(1))),a.dp(Design.TOUCH),-2);
  a.weight(head,a.button(day.getYear()+"年 "+day.getMonthValue()+"月",false,()->select(LocalDate.now(DiaryTime.ZONE))));
  head.addView(a.button("›",false,()->select(a.selectedDay.plusMonths(1))),a.dp(Design.TOUCH),-2);
  head.getChildAt(0).setContentDescription("上个月");
  head.getChildAt(1).setContentDescription(day.getYear()+"年"+day.getMonthValue()+"月，回到今天");
  head.getChildAt(2).setContentDescription("下个月");
  for(int n=0;n<3;n++)a.tap(head.getChildAt(n),a.surface,Design.RADIUS,false);
  a.gap(panel,Design.CONTROL_GAP);LinearLayout week=a.row();panel.addView(week);a.gap(panel,Design.CONTROL_GAP);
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
  a.actions(agenda,"写日迹",()->{if(a.editor==null)m.diaryEdit(null);},"智能记录",this::smart);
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
   a.tap(t,sel?Design.seal(a.dark):now?a.soft:a.surface,Design.RADIUS,false);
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
 void smartButton(){a.action(a.body,"智能记录",false,this::smart);}
 void smart(){new QuickEntry(a).open("");}
 void edit(JSONObject old,JSONObject d,boolean sub){edit(old,d,sub,null,"");}
 void edit(JSONObject old,JSONObject d,boolean sub,QuickEntry queue,String source){
  JSONObject before=old==null?obj():old;
  MainActivity.Form f=a.new Form();String name=m.first(d,"title","name");
  if(!source.isEmpty()){
   a.line(f.content,"原文 · "+source,14,false);
   if(old!=null)a.line(f.content,"将更新 · "+m.first(old,"name","title")+" "+str(old,"target_date"),14,true);
   if(old==null&&!sub&&str(d,"date").isEmpty())a.line(f.content,"模型未提供日期，请核对后保存",14,false);
   if(old==null&&!sub&&str(d,"kind").equals("schedule")&&str(d,"time").isEmpty())a.line(f.content,"未识别到具体时间，暂填 09:00，请核对",14,false);
  }
  EditText title=f.field("名称",name,false);
  boolean schedule=!sub&&(str(d,"kind").equals("schedule")||!d.has("kind")&&str(before,"note").startsWith("日程 · "));
  JSONObject last=item(before,"current");
  String target=d.optString("date",sub?str(last,"expiry_date"):before.optString("target_date",a.selectedDay.toString()));
  EditText eventDate=sub?null:f.field("日期 YYYY-MM-DD",target,false);
  String previous=str(before,"note");
  String time=previous.matches("(?s)^日程 · [0-9]{2}:[0-9]{2}.*")?previous.substring(5,10):"09:00";
  EditText clock=schedule?f.field("时间 HH:mm",d.optString("time",time),false):null;
  EditText note=f.field("备注",d.optString("note",previous.replaceFirst("^日程 · [0-9:]+\\s*","")),true);
  EditText price=sub?f.field("金额（可空）",d.optString("price",str(last,"price")),false):null;
  EditText start=sub?f.field("开始日期",d.optString("start",last.optString("start_date",DiaryTime.today())),false):null;
  CheckBox renew=sub?f.check("自动续费",d.optBoolean("renew",before.optInt("auto_renew")==1)):null;
  String currency=d.optString("currency",last.optString("currency","CNY")),period=d.optString("period",last.optString("period","month"));
  String[] currencies=java.util.stream.Stream.of("CNY","USD",currency).distinct().toArray(String[]::new);
  String[] periods=java.util.stream.Stream.of("day","week","month","quarter","half_year","year","lifetime",period).distinct().toArray(String[]::new);
  Spinner unit=sub?f.select("币种",currencies,Arrays.asList(currencies).indexOf(currency)):null;
  Spinner cycle=sub?f.select("周期",periods.length==7?new String[]{"日","周","月","季度","半年","年","永久"}:new String[]{"日","周","月","季度","半年","年","永久",period},Arrays.asList(periods).indexOf(period)):null;
  CheckBox automatic=sub?f.check("按开始日期和周期计算到期日",d.optBoolean("autoExpiry")||target.isEmpty()&&!"custom".equals(period)):null;
  EditText date=sub?f.field("到期日期（含当天）",target,false):eventDate;
  if(sub){
   Runnable refreshDates=()->{
    String key=periods[UiState.index(cycle.getSelectedItemPosition(),periods.length)];
    boolean forever="lifetime".equals(key),custom="custom".equals(key);
    automatic.setEnabled(!forever&&!custom);
    boolean auto=automatic.isChecked()&&!custom;
    date.setEnabled(!forever&&!auto);
    date.setHint(forever?"永久有效":"YYYY-MM-DD");
    if(forever){date.setText("");return;}
    if(auto)try{date.setText(SubscriptionDates.expiry(m.value(start),key));}
    catch(DateTimeException invalid){date.setText("");}
   };
   start.addTextChangedListener(new android.text.TextWatcher(){
    public void beforeTextChanged(CharSequence t,int i,int count,int after){}
    public void onTextChanged(CharSequence t,int i,int before,int count){}
    public void afterTextChanged(android.text.Editable t){refreshDates.run();}
   });
   cycle.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
    public void onItemSelected(AdapterView<?> v,View row,int pos,long id){refreshDates.run();}
    public void onNothingSelected(AdapterView<?> v){}
   });
   automatic.setOnCheckedChangeListener((v,on)->refreshDates.run());
   refreshDates.run();
  }
  f.show((old==null?"新增":"更新")+(sub?"订阅":schedule?"日程":"截止日"),"保存",()->{
   if(m.value(title).isEmpty())throw new IllegalArgumentException("请填写名称");
   String day=m.value(date);if(!day.isEmpty()||!sub)LocalDate.parse(day);
   if(!sub)return obj("title",m.value(title),"target_date",day,"note",(schedule?"日程 · "+LocalTime.parse(m.value(clock))+"  ":"")+m.value(note),"repeat",before.optString("repeat","none"),"pinned",before.optInt("pinned")==1||before.optBoolean("pinned"));
   JSONObject data=obj("name",m.value(title),"note",m.value(note),"auto_renew",renew.isChecked());
   String selectedPeriod=periods[UiState.index(cycle.getSelectedItemPosition(),periods.length)];
   boolean auto=automatic.isChecked()&&!"custom".equals(selectedPeriod);
   if(!m.value(price).isEmpty()||(!auto&&!day.isEmpty())||d.has("period")||last.has("id")){
    LocalDate first=LocalDate.parse(m.value(start));
    if(!auto&&!"lifetime".equals(selectedPeriod)&&(day.isEmpty()||LocalDate.parse(day).isBefore(first)))
     throw new IllegalArgumentException("请填写不早于开始日期的到期日");
    JSONObject rec=obj("price",m.value(price).isEmpty()?0:Double.parseDouble(m.value(price)),"start_date",first.toString(),"currency",currencies[unit.getSelectedItemPosition()],"period",selectedPeriod,"note",str(last,"note"));
    if(!auto&&!day.isEmpty()&&!"lifetime".equals(selectedPeriod))rec.put("expiry_date",day);
    data.put("record",rec);
   }
   return data;
  },data->{if(queue!=null)queue.saving();a.run(()->{
   if(!sub)return old==null?a.api.post("/countdown/events",data):a.api.put("/countdown/events/"+m.id(old),data);
   if(old==null)return a.api.post("/subscriptions/members",data);
   JSONObject rec=(JSONObject)data.remove("record");
   if(rec!=null){rec.put("member_id",str(old,"id"));if(last.has("id"))a.api.patch("/subscriptions/records/"+m.id(last),rec);else a.api.post("/subscriptions/records",rec);}
   return a.api.patch("/subscriptions/members/"+m.id(old),data);
  },res->{if(!sub)a.selectedDay=LocalDate.parse(str(data,"target_date"));a.toast("已保存");m.refresh();if(queue!=null)queue.saved();},()->{if(queue!=null)queue.reset();});});
 }
}
