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
  },res->{if(!sub)a.selectedDay=LocalDate.parse(str(data,"target_date"));a.confirmed();a.toast("已保存");m.refresh();if(queue!=null)queue.saved();},()->{if(queue!=null)queue.reset();});});
 }
}
