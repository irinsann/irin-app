package im.irin.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import org.json.*;
import static im.irin.app.Api.*;

final class NoteEditor {
 final MainActivity a;
 final Modules m;
 final Dialog dialog;
 final LinearLayout page,tools;
 final EditText title,content,tags;
 final CheckBox pin;
 final TextView mode,save,photo;
 final WebView preview;
 final HorizontalScrollView bar;
 final String noteId,creation;
 JSONObject note;
 boolean busy,reading;
 int revision;
 NoteEditor(Modules modules,JSONObject old,boolean read){
  m=modules;a=m.a;note=old;noteId=old==null?m.uid():str(old,"id");creation=m.uid();
  JSONObject j=old==null?new JSONObject():old;
  dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
  dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
  dialog.getWindow().setDecorFitsSystemWindows(false);
  page=a.col();page.setBackgroundColor(a.paper);
  page.setOnApplyWindowInsetsListener((v,in)->{Insets b=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());v.setPadding(a.dp(12)+b.left,a.dp(8)+b.top,a.dp(12)+b.right,a.dp(6)+b.bottom);return in;});
  LinearLayout header=a.row();page.addView(header);a.weight(header,a.button("关闭",false,this::exit));a.hgap(header,6);
  mode=a.button("预览",false,()->toggle(!reading));a.weight(header,mode);a.hgap(header,6);
  save=a.button("保存",true,this::saveNote);a.weight(header,save);a.gap(page,8);
  title=field("标题",str(j,"title"),21,false);page.addView(title,-1,-2);
  LinearLayout meta=a.row();page.addView(meta);tags=field("标签，用逗号分隔",m.join(array(j,"tags")).replace(" · ",","),14,false);a.weight(meta,tags);
  pin=new CheckBox(a);pin.setText("置顶");pin.setTypeface(a.song);pin.setTextColor(a.ink);pin.setChecked(j.optInt("is_pinned")==1);meta.addView(pin);
  content=field("开始写 Markdown…",str(j,"content"),17,true);content.setGravity(Gravity.TOP|Gravity.START);content.setBackground(a.bg(a.surface,18,false));
  content.setLineSpacing(a.dp(5),1.08f);page.addView(content,new LinearLayout.LayoutParams(-1,0,1));
  preview=new WebView(a);configure();page.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
  bar=new HorizontalScrollView(a);bar.setHorizontalScrollBarEnabled(false);tools=a.row();bar.addView(tools);page.addView(bar,-1,-2);
  photo=a.button("图片",false,this::picture);tools.addView(photo);
  insert("标题","## ","");insert("粗体","**","**");insert("斜体","*","*");insert("引用","> ","");insert("列表","- ","");insert("任务","- [ ] ","");insert("链接","[","](https://)");insert("删除线","~~","~~");insert("代码","\n```\n","\n```\n");insert("表格","\n| 列一 | 列二 |\n| --- | --- |\n|  |  |\n","");
  dialog.setContentView(page);dialog.setCancelable(false);
  dialog.setOnKeyListener((d,key,event)->{if(key!=KeyEvent.KEYCODE_BACK)return false;if(event.getAction()==KeyEvent.ACTION_UP)exit();return true;});
  dialog.setOnDismissListener(d->{revision++;preview.stopLoading();page.removeView(preview);preview.destroy();if(a.notebook==this)a.notebook=null;});
  dialog.show();if(m.notesTrash&&read){mode.setVisibility(View.GONE);save.setVisibility(View.GONE);}toggle(read);Motion.reveal(page,a.dp(46),.56f);
 }
 EditText field(String hint,String text,int size,boolean multiline){
  EditText e=new EditText(a);e.setSingleLine(!multiline);e.setHorizontallyScrolling(!multiline);e.setHint(hint);e.setText(text);e.setTextSize(size);e.setTextColor(a.ink);e.setHintTextColor(a.muted);e.setTypeface(a.song);e.setBackground(null);
  e.setHorizontalScrollBarEnabled(false);e.setVerticalScrollBarEnabled(false);e.setPadding(a.dp(12),a.dp(9),a.dp(12),a.dp(9));return e;
 }
 void insert(String name,String before,String after){
  a.hgap(tools,6);tools.addView(a.button(name,false,()->{
   if(busy)return;int x=Math.max(0,content.getSelectionStart()),y=Math.max(x,content.getSelectionEnd());
   String value=content.getText().subSequence(x,y).toString();content.getText().replace(x,y,before+value+after);content.setSelection(x+before.length()+value.length());content.requestFocus();
  }));
 }
 void configure(){
  preview.setVerticalScrollBarEnabled(false);preview.setHorizontalScrollBarEnabled(false);preview.setBackgroundColor(a.paper);
  WebSettings prefs=preview.getSettings();prefs.setJavaScriptEnabled(false);prefs.setAllowContentAccess(false);prefs.setAllowFileAccess(false);prefs.setCacheMode(WebSettings.LOAD_NO_CACHE);
  preview.setWebViewClient(new WebViewClient(){
   @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest req){
    Uri u=req.getUrl();
    if("https".equals(u.getScheme())&&"notes.invalid".equals(u.getHost())&&u.getFragment()!=null)return false;
    if(req.hasGesture()&&"https".equals(u.getScheme()))a.confirm("打开外部链接？\n"+u,()->a.openBrowser(u.toString()));
    return true;
   }
   @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest req){
    String url=req.getUrl().toString();
    try{
     if(url.equals("https://notes.invalid/song.ttf"))return new WebResourceResponse("font/ttf",null,a.getResources().openRawResource(R.font.irin_song));
     if("assets.irin.im".equals(req.getUrl().getHost())){
      m.URIcheck(url);String mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(url).toLowerCase(Locale.ROOT));
      if(mime!=null&&mime.startsWith("image/")&&!mime.contains("svg"))return new WebResourceResponse(mime,null,m.original(url));
     }
    }catch(Exception ignored){}
    return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
   }
  });
 }
 void toggle(boolean read){
  reading=read;mode.setText(read?"编辑":"预览");int state=read?View.GONE:View.VISIBLE;
  content.setVisibility(state);bar.setVisibility(state);tags.setVisibility(state);pin.setVisibility(state);title.setEnabled(!read);preview.setVisibility(read?View.VISIBLE:View.GONE);
  int gen=++revision;if(!read){Motion.reveal(content,a.dp(22),.7f);return;}
  a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(page.getWindowToken(),0);
  String source=content.getText().toString();
  String css="@font-face{font-family:song;src:url('/song.ttf')}body{font:17px/1.82 song,serif;overflow-wrap:anywhere;padding:0 6px 48px;color:"+(a.dark?"#e8eee8":"#152d26")+"}a{color:"+(a.dark?"#a8dcc9":"#116753")+"}img{max-width:100%;height:auto;border-radius:18px}pre,code{font-family:song,serif;background:#80948925;border-radius:6px}pre{padding:14px;overflow:auto}blockquote{margin:12px 0;padding-left:14px;border-left:3px solid #649788}table{border-collapse:collapse;display:block;overflow:auto}th,td{border:1px solid #87998f;padding:6px 10px}h1,h2,h3{line-height:1.35}";
  a.run(()->Markdown.render(source),html->{if(revision==gen&&dialog.isShowing())preview.loadDataWithBaseURL("https://notes.invalid/","<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width, initial-scale=1'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline';font-src https://notes.invalid;img-src https://assets.irin.im\"><style>"+css+"</style>"+html,"text/html","UTF-8",null);});
 }
 JSONObject payload(){
  return obj("id",noteId,"mutation_id",note==null?creation:m.uid(),"base_version",note==null?1:note.optInt("version"),"title",m.value(title),"content",content.getText().toString(),"tags",m.tags(m.value(tags)),"is_pinned",pin.isChecked()?1:0);
 }
 void lock(boolean value){
  busy=value;for(View v:new View[]{title,content,pin,tags,mode,save,photo})v.setEnabled(!value);
  if(reading)title.setEnabled(false);save.setText(busy?"处理中":"保存");
 }
 void picture(){
  if(busy)return;
  Runnable select=()->a.pick("image/*",false,uris->{
   if(uris.isEmpty()||!dialog.isShowing())return;
   Uri uri=uris.get(0);int pos=Math.max(0,content.getSelectionStart());
   JSONObject b=payload();lock(true);
   Runnable upload=()->a.run(()->m.upload(uri,"/notes/notes/"+path(noteId)+"/images",false,20L*1024*1024),r->{
    lock(false);String url=str(item(r,"image"),"url");m.URIcheck(url);
    String md="\n![图片]("+url+")\n";content.getText().insert(pos,md);content.setSelection(pos+md.length());content.requestFocus();
   },()->lock(false));
   if(note==null)a.run(()->a.api.post("/notes/notes",b),r->{note=item(r,"note");upload.run();},()->lock(false));else upload.run();
  });
  if(note==null)a.confirm("插入图片会先保存这篇新笔记，再上传原图。继续吗？",select);else select.run();
 }
 void saveNote(){
  if(busy)return;JSONObject b=payload();lock(true);
  a.run(()->note==null?a.api.post("/notes/notes",b):a.api.patch("/notes/notes/"+path(noteId),b),r->{dialog.dismiss();m.noteDetail(item(r,"note"));},()->lock(false));
 }
 void exit(){
  if(busy)return;
  JSONObject j=note==null?new JSONObject():note;
  if(content.getText().toString().equals(str(j,"content"))&&m.value(title).equals(str(j,"title"))&&pin.isChecked()==(j.optInt("is_pinned")==1)&&m.tags(m.value(tags)).toString().equals(array(j,"tags").toString()))dialog.dismiss();
  else a.confirm("放弃未保存的修改？已上传的附件会保留。",dialog::dismiss);
 }
}
