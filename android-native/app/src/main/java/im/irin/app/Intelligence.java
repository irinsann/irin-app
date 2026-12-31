package im.irin.app;

import android.app.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static im.irin.app.Api.*;

final class Intelligence {
 final MainActivity a;
 final Dialog dialog;
 final boolean chat;
 final JSONObject session;
 final LinearLayout log;
 final ScrollView scroll;
 final EditText field;
 final Spinner selector,target;
 final TextView send,lookup;

 final ArrayList<JSONObject> turns=new ArrayList<>();
 final String[] languages={"中英互译","简体中文","英语","日语","韩语","法语","德语","西班牙语"};
 JSONArray models=new JSONArray(),stars=new JSONArray();
 String store;
 int generation;
 boolean busy;

 Intelligence(MainActivity host,boolean conversation){
  a=host;chat=conversation;session=a.api.token;
  dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
  Window w=dialog.getWindow();w.setDecorFitsSystemWindows(false);
  w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
  LinearLayout root=a.col();root.setBackground(new Scenery(a,a.paper,0));a.insetEditor(root);
  root.setFocusableInTouchMode(true);
  scroll=new ScrollView(a);scroll.setVerticalScrollBarEnabled(false);
  root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout page=a.col();scroll.addView(page);
  log=a.col();
  LinearLayout head=a.row();page.addView(head);
  a.weight(head,a.text(chat?"AI 对话":"翻译与查词",21,a.ink,true));
  head.addView(a.button(chat?"新对话":"收藏夹",false,()->{
   if(chat)resetChat();else favorites();
  }));
  a.gap(page,Design.GAP);
  MainActivity.Form form=a.new Form();
  field=form.field("","",true);
  form.content.removeView(field);
  field.setHint(chat?"输入问题或粘贴文本…":"输入单词、短语或段落…");
  field.setContentDescription(chat?"对话消息":"翻译或查词原文");
  field.setMinLines(chat?3:4);field.setMaxLines(8);
  page.addView(field,-1,-2);a.gap(page,Design.CONTROL_GAP);

  LinearLayout bar=a.row();page.addView(bar);
  selector=a.choiceMenu(new String[]{"加载模型…"});selector.setEnabled(false);
  selector.setContentDescription("选择模型");
  target=a.choiceMenu(languages);target.setContentDescription("翻译方向");
  if(!chat){
   target.setSelection(UiState.index(a.prefs().getInt("translateTarget",0),languages.length));
   a.weight(bar,target);a.hgap(bar,Design.CONTROL_GAP);
  }
  a.weight(bar,selector);
  a.gap(page,Design.CONTROL_GAP);
  LinearLayout buttons=a.row();page.addView(buttons);
  a.weight(buttons,a.button("语音",false,()->a.dictate(field)));a.hgap(buttons,Design.CONTROL_GAP);
  lookup=a.button("查词",false,()->submit("lookup"));lookup.setEnabled(false);
  if(!chat){a.weight(buttons,lookup);a.hgap(buttons,Design.CONTROL_GAP);}
  send=a.button(chat?"发送":"翻译",true,()->submit(chat?"chat":"translate"));a.weight(buttons,send);send.setEnabled(false);
  a.gap(page,Design.GAP);page.addView(log);
  LinearLayout dock=a.row();dock.setPadding(a.dp(6),a.dp(8),a.dp(6),a.dp(6));root.addView(dock);
  FrameLayout logo=a.brandButton();
  logo.setOnClickListener(v->a.switcher(chat?"chat":"language",dialog));
  dock.addView(logo,a.dp(56),a.dp(56));a.weight(dock,new Space(a));
  TextView resume=a.button(chat?"继续提问":"编辑原文",false,()->{
   field.requestFocus();field.setSelection(field.length());
   scroll.scrollTo(0,field.getTop());
   field.post(()->w.getInsetsController().show(WindowInsets.Type.ime()));
  });
  resume.setVisibility(View.GONE);dock.addView(resume);
  scroll.setOnScrollChangeListener((View v,int x,int y,int oldX,int oldY)->
   resume.setVisibility(y>=field.getBottom()?View.VISIBLE:View.GONE));
  a.assistantWindow=dialog;
  dialog.setOnDismissListener(d->{if(a.assistantWindow==dialog)a.assistantWindow=null;});
  dialog.setContentView(root);dialog.show();
  w.setLayout(-1,-1);
  int light=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
  w.getInsetsController().setSystemBarsAppearance(a.dark?0:light,light);
  a.run(()->{
   try(InventoryStore scope=new InventoryStore(a,a.api)){
    return "phrases:"+scope.owner;
   }
  },key->{if(active()){store=key;JSONObject saved=a.api.vault.get(key);if(saved!=null)stars=array(saved,"items");}});
  load();
 }
 void resetChat(){
  if(turns.isEmpty()&&!busy&&field.length()==0)return;
  a.confirm("清空当前对话和输入，重新开始？",()->{
   generation++;turns.clear();field.setText("");scroll.scrollTo(0,0);
   if(models.length()>0){log.removeAllViews();ready();}
  });
 }
 boolean active(){return dialog.isShowing()&&!a.isDestroyed()&&session==a.api.token;}
 void load(){
  a.run(()->a.api.get("/assistant"),r->{
   if(!active())return;
   models=array(r,"models");String[] names=new String[models.length()];int selected=0;
   for(int i=0;i<names.length;i++){
    JSONObject m=models.getJSONObject(i);names[i]=str(m,"name");
    if(str(m,"id").equals(a.prefs().getString("model"+chat,"")))selected=i;
   }
   if(names.length==0){retry();return;}
   selector.setAdapter(a.choiceOptions(names));selector.setSelection(selected);ready();
  },()->{if(active())retry();});
 }
 void retry(){
  selector.setAdapter(a.choiceOptions(new String[]{"暂无可用模型"}));
  a.action(log,"重新加载模型",false,()->{log.removeAllViews();load();});
 }
 void ready(){busy=false;lookup.setText("查词");selector.setEnabled(true);target.setEnabled(true);send.setText(chat?"发送":"翻译");send.setEnabled(models.length()>0);lookup.setEnabled(models.length()>0);}
 void submit(String task){
  String input=a.modules.value(field);
  if(busy||!active()||models.length()==0)return;
  if(input.isEmpty()||input.length()>8000){a.toast("请输入 1–8000 字");return;}
  String model=str(models.optJSONObject(UiState.index(selector.getSelectedItemPosition(),models.length())),"id"),lang=languages[UiState.index(target.getSelectedItemPosition(),languages.length)];
  a.prefs().edit().putString("model"+chat,model).putInt("translateTarget",chat?a.prefs().getInt("translateTarget",0):target.getSelectedItemPosition()).apply();
  JSONArray messages=new JSONArray();int start=turns.size(),length=input.length();
  if(chat)while(start>0&&turns.size()-start<12){
   JSONObject t=turns.get(start-1);length+=str(t,"input").length()+str(t,"text").length();if(length>42000)break;start--;
  }
  for(int i=start;i<turns.size();i++){
   JSONObject t=turns.get(i);messages.put(obj("role","user","content",str(t,"input")));messages.put(obj("role","assistant","content",str(t,"text")));
  }
  messages.put(obj("role","user","content",input));
  field.clearFocus();dialog.getWindow().getInsetsController().hide(WindowInsets.Type.ime());
  int id=++generation;busy=true;
  if(task.equals("lookup"))lookup.setText("查询中…");else send.setText(chat?"回复中…":"翻译中…");send.setEnabled(false);lookup.setEnabled(false);selector.setEnabled(false);target.setEnabled(false);
  a.run(()->a.api.post("/assistant",obj("task",task,"model",model,"messages",messages,"target",lang)),r->{
   if(!active()||id!=generation)return;
   ready();r.put("input",input);r.put("target",lang);r.put("task",task);turns.add(r);
   if(chat&&input.equals(a.modules.value(field)))field.setText("");
   if(!chat)log.removeAllViews();
   // Keep the latest answer next to the composer without reversing API history.
   LinearLayout latest=a.col();log.addView(latest,0);render(latest,r,false);
   scroll.post(()->{
    if(active()&&id==generation&&!field.hasFocus()&&log.getTop()>scroll.getHeight()/2)
     scroll.scrollTo(0,log.getTop());
   });
  },()->{if(active()&&id==generation)ready();});
 }
 View render(LinearLayout list,JSONObject turn,boolean saved){
  LinearLayout c=a.card(list);String q=str(turn,"input"),answer=str(turn,"text");
  if(chat||saved||!q.equals(a.modules.value(field))){
   TextView prompt=a.text(q,16,a.ink,false);prompt.setTextIsSelectable(true);
   prompt.setBackground(a.bg(a.soft,Design.RADIUS,false));
   prompt.setPadding(a.dp(Design.INSET),a.dp(8),a.dp(Design.INSET),a.dp(8));
   LinearLayout.LayoutParams bubble=new LinearLayout.LayoutParams(-2,-2);bubble.gravity=Gravity.END;
   c.addView(prompt,bubble);a.gap(c,Design.GAP);
  }
  String kind="lookup".equals(str(turn,"task"))?"查词":"翻译";
  c.addView(a.text(str(turn,"model")+(chat?"":" · "+kind+" · "+str(turn,"target")),13,a.accent,true));
  a.gap(c,Design.TIGHT);new ReplyMarkdown(a).show(c,answer);
  if(turn.optBoolean("truncated"))a.line(c,"已达到单次输出上限",13,false);
  a.gap(c,Design.GAP);LinearLayout buttons=a.row();c.addView(buttons);
  a.weight(buttons,a.button("复制",false,()->a.copy(answer)));a.hgap(buttons,Design.CONTROL_GAP);
  if(!saved)a.weight(buttons,a.button("用量",false,()->usage(turn)));
  if(!chat){
   a.hgap(buttons,Design.TIGHT);
   TextView star=a.button(saved?"移除":"收藏",false,()->{});
   star.setOnClickListener(v->{
    if(store==null||!active()){a.toast("收藏暂不可用，请重新登录");return;}
    JSONArray updated=new JSONArray();
    for(int i=0;i<stars.length();i++){
     JSONObject other=stars.optJSONObject(i);
     if(q.equals(str(other,"input"))&&str(turn,"target").equals(str(other,"target"))&&str(turn,"task").equals(str(other,"task")))continue;
     updated.put(other);
    }
    if(!saved)updated.put(turn);
    try{a.api.vault.put(store,obj("items",updated));stars=updated;if(saved)list.removeView(c);else star.setText("已收藏");a.toast(saved?"已移除":"已收藏到本机");}
    catch(Exception e){a.toast("收藏保存失败");}
   });a.weight(buttons,star);
  }
  return c;
 }
 void favorites(){
  if(stars.length()==0){a.toast("暂无收藏");return;}
  MainActivity.Form f=a.new Form();
  for(int i=stars.length()-1;i>=0;i--)render(f.content,stars.optJSONObject(i),true);
  AlertDialog d=new AlertDialog.Builder(a).setTitle("本机收藏").setView(f.scroll).setPositiveButton("关闭",null).show();a.styleSheet(d);
 }
 void usage(JSONObject turn){
  JSONObject u=turn.optJSONObject("usage");if(u==null){a.alert("本次用量","模型未返回用量，无法估算费用");return;}
  long tokens=0;double cost=0;int missing=0;
  for(JSONObject t:turns){JSONObject v=t.optJSONObject("usage");if(v==null){missing++;continue;}tokens+=v.optLong("total");cost+=v.optDouble("usd");}
  a.alert("Token · "+str(turn,"model"),String.format(Locale.US,"输入 %,d（缓存 %,d）\n输出 %,d\n本次 %,d · $%.8f\n\n当前窗口累计 %,d · $%.8f\n按模型公开单价估算，未抵扣免费额度。",u.optLong("input"),u.optLong("cached"),u.optLong("output"),u.optLong("total"),u.optDouble("usd"),tokens,cost)+(missing>0?"\n有 "+missing+" 次未返回用量。":""));
 }
}
