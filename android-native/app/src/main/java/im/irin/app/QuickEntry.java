package im.irin.app;

import android.app.AlertDialog;
import android.widget.*;
import android.view.WindowManager;
import org.json.*;
import static im.irin.app.Api.*;

final class QuickEntry {
 private final MainActivity a;
 private final Modules m;
 private AlertDialog dialog;
 private EditText input;
 private TextView hint;
 private Button next;
 private android.net.Uri photo;
 private LinearLayout attachment;
 private void attach(android.net.Uri still){
  if(busy||!dialog.isShowing())return;
  photo=still;items=null;index=0;attachment.removeAllViews();
  if(photo!=null){
   a.actions(attachment,"查看原图",()->PhotoViewer.draft(a,java.util.List.of(photo),0,
     java.util.List.of(photo),false),"移除图片",()->attach(null));
   a.line(attachment,"仅发送静态预览给 AI，不保存原图或声音",13,false);
  }
  preview();
 }
 private boolean busy,inventoryOnly;
 private JSONArray items;
 private int index;
 QuickEntry(MainActivity a){this.a=a;m=a.modules;}

 void inventory(){inventoryOnly=true;open("");}
 void open(String text){
  MainActivity.Form form=a.new Form();
  input=form.field("输入想记录的内容",text,true);
  input.setHint(inventoryOnly?"昨天买了耳机 399 元，放在书桌左抽屉":"明天下午三点半开会，今天午饭花了二十五块五");
  input.setSelection(text.length());input.setMaxLines(7);
  a.actions(form.content,"添加图片",()->{if(!busy)m.pickPhoto(this::attach);},"语音输入",()->{if(!busy)a.dictate(input);});
  if(!inventoryOnly)a.action(form.content,"添加安排 · "+a.selectedDay,false,()->{
   if(!busy){if(m.value(input).isEmpty()&&photo==null)dialog.dismiss();new Planner(a).choose(a.selectedDay);}
  });
  attachment=a.col();form.content.addView(attachment);
  hint=a.text("",14,a.muted,false);form.content.addView(hint);
  dialog=new AlertDialog.Builder(a).setCustomTitle(form.title(inventoryOnly?"归物 · 智能记录":"智能记录")).setView(form.scroll)
   .setNegativeButton("关闭",null).setPositiveButton("生成草稿",null).create();
  input.addTextChangedListener(new android.text.TextWatcher(){
   public void afterTextChanged(android.text.Editable e){items=null;index=0;preview();}
   public void beforeTextChanged(CharSequence s,int p,int c,int n){}
   public void onTextChanged(CharSequence s,int p,int c,int n){}
  });
  dialog.setOnShowListener(x->{
   a.styleSheet(dialog);
   dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
   next=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
   next.setOnClickListener(v->submit());
   preview();
  });
  dialog.show();
 }
 void preview(){
  if(next==null||busy)return;
  String s=m.value(input);
  next.setEnabled((photo!=null||!s.isEmpty())&&s.length()<=1800);
  next.setText(items==null?"生成草稿":"核对草稿");
  hint.setText(s.length()>1800?"最多 1800 字，请缩短内容":items==null?"可一次输入多件事，由 AI 整理，确认后保存":"待核对 "+(items.length()-index)+" 条 · 编辑原文后将重新解析");
 }
 private String remaining(){
  StringBuilder text=new StringBuilder();
  for(int i=index;i<items.length();i++){
   if(i>index)text.append('\n');
   text.append(str(items.optJSONObject(i),"source"));
  }
  return text.toString();
 }
 void saving(){
  busy=true;next.setEnabled(false);dialog.dismiss();
 }
 void saved(){
  if(!a.api.loggedIn()||++index>=items.length()){dialog.dismiss();return;}
  JSONArray cached=items;int position=index;
  photo=null;attachment.removeAllViews();
  input.setText(remaining());input.setSelection(input.length());
  items=cached;index=position;reset();
 }
 void reset(){
  if(a.isDestroyed()||a.isFinishing()||!a.api.loggedIn()){dialog.dismiss();return;}
  busy=false;input.setEnabled(true);preview();
  if(!dialog.isShowing())dialog.show();
 }
 void submit(){
  String source=m.value(input);
  if(busy||(photo==null&&source.isEmpty())||source.length()>1800)return;
  int epoch=a.epoch;
  busy=true;next.setEnabled(false);input.setEnabled(false);hint.setText("正在整理记录…");
  JSONArray cached=items;int position=index;
  a.run(()->{
   JSONObject request=obj("module","auto","text",source,"inventory",true,"scope",inventoryOnly?"belongings":"auto");
   if(cached==null&&photo!=null)request.put("image",android.util.Base64.encodeToString(ImagePreview.jpeg(a,photo),android.util.Base64.NO_WRAP));
   JSONArray batch=cached!=null?cached:array(a.api.post("/planner/draft",request),"items");
   if(batch.length()==0)throw new java.io.IOException("未生成草稿，请补充内容后重试");
   return batch;
  },batch->{
   if(!dialog.isShowing())return;
   if(epoch!=a.epoch||!a.api.loggedIn()){dialog.dismiss();return;}
   items=batch;
   JSONObject entry=batch.getJSONObject(position);
   String key=entry.getString("module"),action=entry.getString("action");
   if(key.equals("belongings")){
    if(a.belongings==null||a.belongings.store.session!=a.api.token)a.belongings=new Belongings(a);
    a.belongings.draft(this,entry);return;
   }
   if(inventoryOnly)throw new java.io.IOException("未识别出物品，请补充物品名称或用途");
   boolean sub=key.equals("subscription"),ledger=key.equals("ledger");
   if(!ledger&&!sub&&!key.equals("calendar")&&!key.equals("countdown"))throw new java.io.IOException("不支持的记录类型");
   if(!action.equals("create")&&!action.equals("update"))throw new java.io.IOException("不支持的操作");
   hint.setText("正在准备第 "+(position+1)+" 条，共 "+batch.length()+" 条");
   a.run(()->{
    if(ledger){
     JSONObject r=a.api.post("/ledger/ai/parse-text",obj("text",entry.getString("ledgerText"),"modelOnly",true));
     r.put("ai_raw",entry.getString("source"));
     return new JSONObject[]{a.api.get("/ledger/bootstrap"),r};
    }
    JSONObject draft=entry.getJSONObject("draft");
    if(action.equals("create"))return new JSONObject[]{null,draft};
    String original=draft.getString("original");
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
    if(epoch!=a.epoch||!a.api.loggedIn()){dialog.dismiss();return;}
    reset();
    if(ledger){m.ledgerData=pair[0];m.txEdit(null,pair[1],this);}
    else new Planner(a).edit(pair[0],pair[1],sub,this,entry.getString("source"));
   },this::failed);
  },this::failed);
 }
 boolean active(){return dialog.isShowing()&&!a.isDestroyed()&&a.api.loggedIn();}
 void failed(){if(dialog.isShowing())reset();}
}
