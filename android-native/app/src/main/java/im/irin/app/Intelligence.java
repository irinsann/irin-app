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
 final LinearLayout intro;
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
  w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  LinearLayout root=a.col();root.setBackground(new Scenery(a,a.paper,0));
  root.setOnApplyWindowInsetsListener((v,in)->{
   var b=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
   v.setPadding(b.left+a.dp(14),b.top+a.dp(6),b.right+a.dp(14),b.bottom+a.dp(8));return in;
  });
  log=a.col();intro=a.col();
  LinearLayout head=a.row();root.addView(head);
  head.addView(a.tool(11,"返回",dialog::dismiss));a.weight(head,a.text(chat?"AI 对话":"翻译与查词",21,a.ink,true));
  head.addView(a.button(chat?"新对话":"收藏夹",false,()->{
   if(chat)a.confirm("清空当前对话并重新开始？",()->{generation++;turns.clear();log.removeAllViews();log.addView(intro);ready();});
   else favorites();
  }));
  a.gap(root,10);LinearLayout bar=a.row();root.addView(bar);
  selector=spinner(new String[]{"加载模型…"});a.weight(bar,selector);
  target=spinner(languages);if(!chat){a.hgap(bar,6);a.weight(bar,target);target.setSelection(a.prefs().getInt("translateTarget",0));}
  scroll=new ScrollView(a);scroll.addView(log);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  log.setPadding(0,a.dp(14),0,a.dp(10));scroll.setVerticalScrollBarEnabled(false);
  log.addView(intro);intro.setGravity(Gravity.CENTER_HORIZONTAL);
  a.gap(intro,32);
  ImageView icon=new ImageView(a);icon.setImageResource(chat?R.drawable.ir_chat:R.drawable.ir_language);
  icon.setColorFilter(a.accent);intro.addView(icon,a.dp(36),a.dp(36));a.gap(intro,12);
  intro.addView(a.text(chat?"想聊点什么？":"翻译文本，或查一个词",20,a.ink,true));a.gap(intro,6);
  TextView hint=a.text(chat?"对话仅保留在当前窗口":"查词可查看读音、释义和双语例句",14,a.muted,false);
  hint.setGravity(Gravity.CENTER);intro.addView(hint);
  field=a.new Form().field("", "",true);
  ((ViewGroup)field.getParent()).removeView(field);
  field.setHint(chat?"输入消息…":"输入单词、短语或段落…");field.setMinLines(2);field.setMaxLines(5);
  root.addView(field,-1,-2);a.gap(root,6);
  LinearLayout buttons=a.row();root.addView(buttons);
  FrameLayout logo=a.brandButton();
  logo.setOnClickListener(v->{dialog.dismiss();a.switcher();});
  buttons.addView(logo,a.dp(50),a.dp(50));a.hgap(buttons,8);
  buttons.addView(a.button("语音",false,()->a.dictate(field)));a.hgap(buttons,6);
  lookup=a.button("查词",false,()->submit("lookup"));lookup.setEnabled(false);
  if(!chat){a.weight(buttons,lookup);a.hgap(buttons,6);}
  send=a.button(chat?"发送":"翻译",true,()->submit(chat?"chat":"translate"));a.weight(buttons,send);send.setEnabled(false);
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
 boolean active(){return dialog.isShowing()&&!a.isDestroyed()&&session==a.api.token;}
 Spinner spinner(String[] values){
  Spinner v=new Spinner(a,Spinner.MODE_DROPDOWN);v.setDropDownWidth(Math.min(a.dp(265),a.getResources().getDisplayMetrics().widthPixels-a.dp(32)));v.setPopupBackgroundDrawable(a.bg(a.surface,10,true));v.setMinimumHeight(a.dp(48));v.setBackground(a.bg(a.surface,9,true));v.setAdapter(options(values));return v;
 }
 ArrayAdapter<String> options(String[] values){
  return new ArrayAdapter<String>(a,android.R.layout.simple_spinner_dropdown_item,values){
   @Override public View getView(int i,View old,ViewGroup parent){
    TextView t=a.text(getItem(i)+"  ▾",14,a.ink,true);t.setMaxLines(2);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
    t.setPadding(a.dp(10),0,a.dp(6),0);return t;
   }
   @Override public View getDropDownView(int i,View old,ViewGroup parent){
    TextView t=a.text(getItem(i),15,a.ink,false);t.setMinHeight(a.dp(48));t.setGravity(Gravity.CENTER_VERTICAL);
    t.setPadding(a.dp(14),a.dp(6),a.dp(12),a.dp(6));return t;
   }
  };
 }
 void load(){
  a.run(()->a.api.get("/assistant"),r->{
   if(!active())return;
   models=array(r,"models");String[] names=new String[models.length()];int selected=0;
   for(int i=0;i<names.length;i++){
    JSONObject m=models.getJSONObject(i);names[i]=str(m,"name");
    if(str(m,"id").equals(a.prefs().getString("model"+chat,"")))selected=i;
   }
   selector.setAdapter(options(names));selector.setSelection(selected);ready();
  },()->{if(active())a.action(log,"重新加载模型",false,()->{log.removeAllViews();log.addView(intro);load();});});
 }
 void ready(){busy=false;selector.setEnabled(true);target.setEnabled(true);send.setText(chat?"发送":"翻译");send.setEnabled(models.length()>0);lookup.setEnabled(models.length()>0);}
 void submit(String task){
  String input=a.modules.value(field);
  if(busy||!active()||models.length()==0)return;
  if(input.isEmpty()||input.length()>8000){a.toast("请输入 1–8000 字");return;}
  String model=str(models.optJSONObject(selector.getSelectedItemPosition()),"id"),lang=languages[target.getSelectedItemPosition()];
  a.prefs().edit().putString("model"+chat,model).putInt("translateTarget",chat?a.prefs().getInt("translateTarget",0):target.getSelectedItemPosition()).apply();
  JSONArray messages=new JSONArray();int start=turns.size(),length=input.length();
  if(chat)while(start>0&&turns.size()-start<12){
   JSONObject t=turns.get(start-1);length+=str(t,"input").length()+str(t,"text").length();if(length>42000)break;start--;
  }
  for(int i=start;i<turns.size();i++){
   JSONObject t=turns.get(i);messages.put(obj("role","user","content",str(t,"input")));messages.put(obj("role","assistant","content",str(t,"text")));
  }
  messages.put(obj("role","user","content",input));
  int id=++generation;busy=true;send.setText("处理中…");send.setEnabled(false);lookup.setEnabled(false);selector.setEnabled(false);target.setEnabled(false);
  a.run(()->a.api.post("/assistant",obj("task",task,"model",model,"messages",messages,"target",lang)),r->{
   if(!active()||id!=generation)return;
   ready();r.put("input",input);r.put("target",lang);r.put("task",task);turns.add(r);
   if(chat&&input.equals(a.modules.value(field)))field.setText("");
   if(!chat||turns.size()==1)log.removeAllViews();
   View reply=render(log,r,false);
   scroll.post(()->scroll.scrollTo(0,chat?reply.getTop():0));
  },()->{if(active()&&id==generation)ready();});
 }
 View render(LinearLayout list,JSONObject turn,boolean saved){
  LinearLayout c=a.card(list);String q=str(turn,"input"),answer=str(turn,"text");
  TextView prompt=a.text(q,16,a.ink,false);prompt.setTextIsSelectable(true);
  prompt.setBackground(a.bg(a.soft,12,false));prompt.setPadding(a.dp(12),a.dp(9),a.dp(12),a.dp(9));
  LinearLayout.LayoutParams bubble=new LinearLayout.LayoutParams(-2,-2);bubble.gravity=Gravity.END;
  c.addView(prompt,bubble);a.gap(c,14);
  String kind="lookup".equals(str(turn,"task"))?"查词":"翻译";
  c.addView(a.text(str(turn,"model")+(chat?"":" · "+kind+" · "+str(turn,"target")),13,a.accent,true));
  a.gap(c,5);new ReplyMarkdown(a).show(c,answer);
  if(turn.optBoolean("truncated"))a.line(c,"已达到单次输出上限",13,false);
  a.gap(c,12);LinearLayout buttons=a.row();c.addView(buttons);
  a.weight(buttons,a.button("复制",false,()->a.copy(answer)));a.hgap(buttons,6);
  if(!saved)a.weight(buttons,a.button("用量",false,()->usage(turn)));
  if(!chat){
   a.hgap(buttons,5);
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
