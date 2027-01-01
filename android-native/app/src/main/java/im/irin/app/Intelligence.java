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
 final boolean chat,dictionary;
 final String pageKey;
 final JSONObject session;
 final LinearLayout log;
 final ScrollView scroll;
 final EditText field;
 final Spinner selector;
 final TextView send,from,to,swap;

 final ArrayList<JSONObject> turns=new ArrayList<>();
 String source,language;
 String actionLabel(){return chat?"发送":dictionary?"查词":"翻译";}
 void direction(String src,String dst){
  source=src;language=dst;
  from.setText(src+" ▾");to.setText(dst+" ▾");
  from.setContentDescription("源语言 "+src);to.setContentDescription("目标语言 "+dst);
  swap.setEnabled(!busy&&!src.equals(LanguagePicker.AUTO));
  a.prefs().edit().putString(pageKey+"From",src).putString(pageKey+"To",dst).apply();
 }
 JSONArray models=new JSONArray(),stars=new JSONArray();
 String store;
 int generation;
 boolean busy;

 Intelligence(MainActivity host,String keyName){
  a=host;pageKey=keyName;chat="chat".equals(pageKey);dictionary="lookup".equals(pageKey);session=a.api.token;
  dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
  Window w=dialog.getWindow();w.setDecorFitsSystemWindows(false);
  w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
  LinearLayout root=a.col();root.setBackground(new Scenery(a,a.paper,0));a.insetEditor(root);
  root.setFocusableInTouchMode(true);
  scroll=new ScrollView(a);scroll.setVerticalScrollBarEnabled(false);
  FrameLayout viewport=new FrameLayout(a);
  root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
  viewport.addView(scroll,-1,-1);
  scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
  LinearLayout page=a.col();scroll.addView(page);
  log=a.col();
  LinearLayout head=a.row();page.addView(head);
  a.weight(head,a.text(chat?"AI 对话":dictionary?"查词":"翻译",21,a.ink,true));
  head.addView(a.button(chat?"新对话":"收藏夹",false,()->{
   if(chat)resetChat();else favorites();
  }));
  a.gap(page,Design.GAP);
  from=a.button("",false,()->LanguagePicker.open(a,true,name->direction(name,language)));
  to=a.button("",false,()->LanguagePicker.open(a,false,name->direction(source,name)));
  swap=a.button("⇄",false,()->direction(language,source));swap.setTypeface(android.graphics.Typeface.DEFAULT);
  swap.setContentDescription("交换源语言和目标语言");
  if(!chat){
   LinearLayout pair=a.row();page.addView(pair);a.weight(pair,from);a.hgap(pair,Design.CONTROL_GAP);
   pair.addView(swap,a.dp(Design.TOUCH),-2);a.hgap(pair,Design.CONTROL_GAP);a.weight(pair,to);
   direction(a.prefs().getString(pageKey+"From","简体中文"),a.prefs().getString(pageKey+"To","英语"));
   a.gap(page,Design.CONTROL_GAP);
  }else{
   a.line(page,"最近 12 轮对话加密保存在本机，可继续追问。",13,false);
  }
  MainActivity.Form form=a.new Form();
  field=form.field("","",true);
  form.content.removeView(field);
  field.setHint(chat?"输入问题或粘贴文本…":dictionary?"输入单词或短语…":"输入要翻译的文本…");
  field.setContentDescription(chat?"对话消息":"翻译或查词原文");
  field.setMinLines(dictionary?2:3);field.setMaxLines(8);
  page.addView(field,-1,-2);a.gap(page,Design.CONTROL_GAP);

  LinearLayout bar=a.row();page.addView(bar);
  selector=a.choiceMenu(new String[]{"加载模型…"});selector.setEnabled(false);
  selector.setContentDescription("选择模型");
  a.weight(bar,selector);
  a.gap(page,Design.CONTROL_GAP);
  LinearLayout buttons=a.row();page.addView(buttons);
  a.weight(buttons,a.button("语音",false,()->a.dictate(field)));a.hgap(buttons,Design.CONTROL_GAP);
  send=a.button(actionLabel(),true,()->submit(chat?"chat":dictionary?"lookup":"translate"));a.weight(buttons,send);send.setEnabled(false);
  a.gap(page,Design.GAP);page.addView(log);
  LinearLayout dock=a.row();dock.setPadding(a.dp(6),0,a.dp(6),a.dp(8));
  viewport.addView(dock,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
  FrameLayout logo=a.brandButton();
  logo.setOnClickListener(v->a.switcher(pageKey,dialog));
  dock.addView(logo,a.dp(56),a.dp(56));a.weight(dock,new Space(a));
  TextView resume=a.button(chat?"继续提问":"编辑原文",false,()->{
   field.requestFocus();field.setSelection(field.length());
   scroll.scrollTo(0,field.getTop());
   field.post(()->w.getInsetsController().show(WindowInsets.Type.ime()));
  });
  resume.setVisibility(View.INVISIBLE);dock.addView(resume);
  dock.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
   int clearance=b-t+a.dp(Design.GAP);
   if(page.getPaddingBottom()!=clearance)page.setPadding(0,0,0,clearance);
  });
  viewport.setOnApplyWindowInsetsListener((v,insets)->{
   dock.setVisibility(insets.isVisible(WindowInsets.Type.ime())?View.INVISIBLE:View.VISIBLE);
   return insets;
  });
  scroll.setOnScrollChangeListener((View v,int x,int y,int oldX,int oldY)->{
   WindowInsets insets=v.getRootWindowInsets();
   boolean typing=insets!=null&&insets.isVisible(WindowInsets.Type.ime());
   dock.setVisibility(UiState.showDock(y,oldY,v.canScrollVertically(1),typing)?View.VISIBLE:View.INVISIBLE);
   resume.setVisibility(y>=field.getBottom()?View.VISIBLE:View.INVISIBLE);
  });
  a.assistantWindow=dialog;
  dialog.setOnDismissListener(d->{if(a.assistantWindow==dialog)a.assistantWindow=null;});
  dialog.setContentView(root);dialog.show();Motion.reveal(page,a.dp(6),.8f);
  w.setLayout(-1,-1);
  int light=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
  w.getInsetsController().setSystemBarsAppearance(a.dark?0:light,light);
  a.run(()->{
   try(InventoryStore scope=new InventoryStore(a,a.api)){
    String key=(chat?"chat:":"phrases:")+scope.owner;
    return new Object[]{key,a.api.vault.get(key)};
   }
  },data->{
   if(!active())return;
   store=(String)data[0];JSONObject saved=(JSONObject)data[1];
   if(saved!=null){
    JSONArray items=array(saved,"items");
    if(chat){
     for(int i=Math.max(0,items.length()-ChatHistory.LIMIT);i<items.length();i++){
      JSONObject t=items.optJSONObject(i);
      if(t==null||str(t,"text").isEmpty()||str(t,"input").isEmpty())continue;
      turns.add(t);LinearLayout row=a.col();log.addView(row,0);render(row,t,false);
     }
    }else stars=items;
   }
   load();
  },()->{if(active())load();});
 }
 void persist(){
  if(store==null){a.toast("本轮对话仅保留在当前窗口");return;}
  try{a.api.vault.put(store,obj("items",new JSONArray(turns)));}
  catch(Exception e){a.toast("对话未能保存到本机");}
 }
 void resetChat(){
  if(store==null&&models.length()==0){a.toast("请稍后再试");return;}
  if(turns.isEmpty()&&!busy&&field.length()==0)return;
  a.confirm("清空当前对话和输入，重新开始？",()->{
   generation++;turns.clear();if(store!=null)a.api.vault.delete(store);field.setText("");scroll.scrollTo(0,0);
   log.removeAllViews();if(models.length()>0)ready();else retry();
  });
 }
 boolean active(){return !a.isFinishing()&&dialog.isShowing()&&!a.isDestroyed()&&session==a.api.token;}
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
  TextView retry=a.button("重新加载模型",false,()->{});retry.setOnClickListener(v->{log.removeView(v);load();});log.addView(retry,0);
 }
 void controls(boolean enabled){
  selector.setEnabled(enabled);from.setEnabled(enabled);to.setEnabled(enabled);
  swap.setEnabled(enabled&&!LanguagePicker.AUTO.equals(source));send.setEnabled(enabled);
 }
 void ready(){busy=false;send.setText(actionLabel());controls(models.length()>0);}
 void submit(String task){
  String input=a.modules.value(field);
  if(busy||!active()||models.length()==0)return;
  if(input.isEmpty()||input.length()>8000){a.toast("请输入 1–8000 字");return;}
  String model=str(models.optJSONObject(UiState.index(selector.getSelectedItemPosition(),models.length())),"id");
  String lang=chat?"":language,src=chat?"":source;
  a.prefs().edit().putString("model"+chat,model).apply();
  JSONArray messages=ChatHistory.messages(chat?turns:Collections.emptyList(),input);
  field.clearFocus();dialog.getWindow().getInsetsController().hide(WindowInsets.Type.ime());
  int id=++generation;busy=true;
  send.setText(dictionary?"查询中…":chat?"回复中…":"翻译中…");controls(false);
  a.run(()->a.api.post("/assistant",obj("task",task,"model",model,"messages",messages,"source",src,"target",lang)),r->{
   if(!active()||id!=generation)return;
   ready();r.put("input",input);r.put("target",lang);r.put("source",src);r.put("task",task);turns.add(r);
   if(chat&&input.equals(a.modules.value(field)))field.setText("");
   if(!chat)log.removeAllViews();
   else{
    if(turns.size()>ChatHistory.LIMIT){turns.remove(0);log.removeViewAt(log.getChildCount()-1);}
    persist();
   }
   // Keep the latest answer next to the composer without reversing API history.
   LinearLayout latest=a.col();log.addView(latest,0);render(latest,r,false);
   latest.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
    public void onLayoutChange(View v,int l,int t,int right,int bottom,int ol,int ot,int or,int ob){
     v.removeOnLayoutChangeListener(this);
     scroll.post(()->{
      if(active()&&id==generation&&!field.hasFocus()&&latest.isAttachedToWindow()){
       int offset=UiState.replyOffset(log.getTop(),latest.getHeight(),scroll.getHeight(),scroll.getChildAt(0).getPaddingBottom());
       scroll.scrollTo(0,offset);
      }
     });
    }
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
  c.addView(a.text(str(turn,"model")+(chat?"":" · "+kind+" · "+(str(turn,"source").isEmpty()?"":str(turn,"source")+" → ")+str(turn,"target")),13,a.accent,true));
  a.gap(c,Design.TIGHT);new ReplyMarkdown(a).show(c,answer);
  if(turn.optBoolean("truncated"))a.line(c,"已达到单次输出上限",13,false);
  a.gap(c,Design.GAP);LinearLayout buttons=a.row();c.addView(buttons);
  a.weight(buttons,a.button("复制",false,()->a.copy(answer)));a.hgap(buttons,Design.CONTROL_GAP);
  if(!saved){a.weight(buttons,a.button("用量",false,()->usage(turn)));if(!chat)a.hgap(buttons,Design.CONTROL_GAP);}
  if(!chat){

   TextView star=a.button(saved?"移除":"收藏",false,()->{});
   star.setOnClickListener(v->{
    if(store==null||!active()){a.toast("收藏暂不可用，请重新登录");return;}
    JSONArray updated=new JSONArray();
    for(int i=0;i<stars.length();i++){
     JSONObject other=stars.optJSONObject(i);if(other==null)continue;
     if(q.equals(str(other,"input"))&&str(turn,"source").equals(str(other,"source"))&&str(turn,"target").equals(str(other,"target"))&&str(turn,"task").equals(str(other,"task")))continue;
     updated.put(other);
    }
    if(!saved)updated.put(turn);
    try{a.api.vault.put(store,obj("items",updated));stars=updated;if(saved){if(list.getParent() instanceof LinearLayout parent)parent.removeView(list);}else star.setText("已收藏");a.toast(saved?"已移除":"已收藏到本机");}
    catch(Exception e){a.toast("收藏保存失败");}
   });a.weight(buttons,star);
  }
  return c;
 }
 void favorites(){
  if(stars.length()==0){a.toast("暂无收藏");return;}
  MainActivity.Form f=a.new Form();
  for(int i=stars.length()-1;i>=0;i--){
   JSONObject item=stars.optJSONObject(i);if(item==null)continue;
   LinearLayout row=a.col();f.content.addView(row);render(row,item,true);
  }
  AlertDialog d=new AlertDialog.Builder(a).setCustomTitle(f.title("本机收藏")).setView(f.scroll).setPositiveButton("关闭",null).show();a.styleSheet(d);
 }
 void usage(JSONObject turn){
  JSONObject u=turn.optJSONObject("usage");if(u==null){a.alert("本次用量","模型未返回用量，无法估算费用");return;}
  long tokens=0;double cost=0;int missing=0;
  for(JSONObject t:turns){JSONObject v=t.optJSONObject("usage");if(v==null){missing++;continue;}tokens+=v.optLong("total");cost+=v.optDouble("usd");}
  a.alert("Token · "+str(turn,"model"),String.format(Locale.US,"输入 %,d（缓存 %,d）\n输出 %,d\n本次 %,d · $%.8f\n\n保留记录累计 %,d · $%.8f\n按模型公开单价估算，未抵扣免费额度。",u.optLong("input"),u.optLong("cached"),u.optLong("output"),u.optLong("total"),u.optDouble("usd"),tokens,cost)+(missing>0?"\n有 "+missing+" 次未返回用量。":""));
 }
}
