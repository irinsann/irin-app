package im.irin.app;

import android.app.AlertDialog;
import android.widget.*;
import android.view.WindowManager;
import org.json.*;
import java.util.*;
import java.time.*;
import static im.irin.app.Api.*;

final class QuickEntry {
 private final MainActivity a;
 private final Modules m;
 private AlertDialog dialog;
 private EditText input;
 private Spinner mode;
 private TextView hint;
 private Button next;
 private boolean busy;
 private int epoch;
 QuickEntry(MainActivity a){this.a=a;m=a.modules;}

 void open(String text,String key){
  MainActivity.Form form=a.new Form();
  mode=form.select("记录到",Natural.LABELS,Arrays.asList(Natural.KEYS).indexOf(key));
  input=form.field("说一句，或每行写一条",text,true);
  input.setHint("明天下午三点半开会\n午饭二十五块五\n下周五交作业截止");
  input.setSelection(text.length());input.setMaxLines(6);
  a.action(form.content,"语音输入",false,()->a.dictate(input));
  hint=a.text("",14,a.muted,false);form.content.addView(hint);
  dialog=new AlertDialog.Builder(a).setTitle("智能记录").setView(form.scroll)
   .setNegativeButton("关闭",null).setPositiveButton("生成草稿",null).create();
  dialog.getWindow().setWindowAnimations(R.style.IrinSheetMotion);
  dialog.setOnShowListener(x->{
   a.styleSheet(dialog);
   dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
   next=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
   next.setOnClickListener(v->submit());
   if(input.getTag()!=null){preview();return;}
   input.setTag(Boolean.TRUE);
   input.addTextChangedListener(new android.text.TextWatcher(){
    public void afterTextChanged(android.text.Editable e){preview();}
    public void beforeTextChanged(CharSequence s,int p,int c,int n){}
    public void onTextChanged(CharSequence s,int p,int c,int n){}
   });
   mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
    public void onItemSelected(AdapterView<?> v,android.view.View child,int i,long id){preview();}
    public void onNothingSelected(AdapterView<?> v){}
   });
   preview();
  });
  dialog.show();
 }
 String route(String s){
  int i=mode.getSelectedItemPosition();
  return i<=0?Natural.route(s):Natural.KEYS[i];
 }
 void preview(){
  if(next==null||busy)return;
  List<String> lines=Natural.split(m.value(input));
  next.setEnabled(!lines.isEmpty());
  next.setText(lines.size()>1?"核对第一条":"生成草稿");
  if(lines.isEmpty()){hint.setText("按换行或分号分隔，逐条确认后保存");return;}
  if(lines.get(0).length()>600){next.setEnabled(false);hint.setText("首条超过 600 字，请拆分");return;}
  String key=route(lines.get(0));
  String label=Natural.LABELS[Arrays.asList(Natural.KEYS).indexOf(key)];
  hint.setText((lines.size()>1?"共 "+lines.size()+" 条，首条":"将生成")+"「"+label+"」草稿，可在上方改选");
 }
 private List<String> pending;
 void saving(){
  busy=true;next.setEnabled(false);hint.setText("正在保存…");
  input.setEnabled(false);mode.setEnabled(false);dialog.dismiss();
 }
 void saved(){
  if(!a.api.loggedIn()||pending.size()==1){dialog.dismiss();return;}
  input.setText(String.join("\n",pending.subList(1,pending.size())));input.setSelection(input.length());reset();
 }
 void reset(){
  if(a.isDestroyed()||a.isFinishing()||!a.api.loggedIn()){dialog.dismiss();return;}
  busy=false;input.setEnabled(true);mode.setEnabled(true);preview();
  if(!dialog.isShowing())dialog.show();
 }
 void submit(){
  String source=m.value(input);
  List<String> lines=Natural.split(source);
  if(busy||lines.isEmpty())return;
  String s=lines.get(0),key=route(s);
  boolean ledger=key.equals("ledger"),sub=key.equals("subscription");
  if(s.length()>(ledger?500:600)){a.toast("单条最多 "+(ledger?500:600)+" 字，请拆分");return;}
  if(s.matches("^(请|帮我|把|给我|一下|我想)*(删除|删掉|移除|清空|取消(?!自动续费)).*")){a.toast("请在对应详情中确认删除或取消");return;}
  epoch=a.epoch;busy=true;next.setEnabled(false);hint.setText("正在解析「"+Natural.LABELS[Arrays.asList(Natural.KEYS).indexOf(key)]+"」…");
  pending=lines;
  Runnable failed=()->{if(dialog.isShowing())reset();};
  a.run(()->{
   if(ledger){
    JSONObject r=a.api.post("/ledger/ai/parse-text",obj("text",Natural.money(s)));
    r.put("ai_raw",s);
    return new JSONObject[]{a.api.get("/ledger/bootstrap"),r};
   }
   LocalDate today=LocalDate.now(DiaryTime.ZONE);
   Map<String,String> quick=null;
   if(!sub)try{quick=Natural.quick(s,today,key.equals("countdown"));}
   catch(DateTimeException e){throw new java.io.IOException("日期或时间无效，请检查月份、日期和时分");}
   if(quick!=null)return new JSONObject[]{null,new JSONObject(quick)};
   JSONObject draft=item(a.api.post("/planner/draft",obj("module",key,"today",today.toString(),"text",Natural.money(s))),"draft");
   if(str(draft,"title").trim().isEmpty())throw new java.io.IOException("请补充名称后重试");
   if(!Natural.change(s)){
    if(!str(draft,"original").isEmpty())throw new java.io.IOException("如需修改，请注明修改和原名称");
    if(!sub)draft.put("kind",key.equals("calendar")?"schedule":"deadline");
    if(!sub&&str(draft,"date").isEmpty())draft.put("date",today.toString());
    return new JSONObject[]{null,draft};
   }
   String original=m.first(draft,"original","title");
   JSONArray rows=array(a.api.get(sub?"/subscriptions/members":"/countdown/events"),sub?"members":"events");
   JSONObject match=null;
   for(int i=0;i<rows.length();i++){
    JSONObject row=rows.getJSONObject(i);
    if(original.equalsIgnoreCase(str(row,sub?"name":"title"))){
     if(match!=null)throw new java.io.IOException("有多个同名条目，请在详情中编辑");
     match=row;
    }
   }
   if(match==null)throw new java.io.IOException("找不到要修改的条目，请核对原名称");
   return new JSONObject[]{match,draft};
  },pair->{
   if(!dialog.isShowing())return;
   reset();
   if(epoch!=a.epoch||!a.api.loggedIn()){dialog.dismiss();return;}
   if(!source.equals(m.value(input))||!key.equals(route(s))){a.toast("输入已变化，请重新生成");return;}
   if(ledger){m.ledgerData=pair[0];m.txEdit(null,pair[1],this);}
   else new Planner(a).edit(pair[0],pair[1],sub,this,s);
  },failed);
 }
}
