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
 final EditorialDialog dialog;
 final Notebook screen=new Notebook();
 record Command(String name,Runnable action){}
 final List<Command> commands=new ArrayList<>();
 final EditText title,content,tags;
 final CheckBox pin;

 final BrowserPane preview;

 final String noteId,creation;
 JSONObject note;
 boolean busy,reading;
 int revision;
 NoteEditor(Modules modules,JSONObject old,boolean read){
  m=modules;a=m.a;note=old;noteId=old==null?m.uid():str(old,"id");creation=m.uid();
  JSONObject j=old==null?new JSONObject():old;
  dialog=new EditorialDialog(a);
  title=field(Ui.t("标题"),str(j,"title"),21,false);
  title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
  tags=field("标签，用逗号分隔",m.join(array(j,"tags")).replace(" · ",","),15,false);
  pin=new CheckBox(a);pin.setText(Ui.t("置顶"));pin.setTextColor(a.ink);pin.setChecked(j.optInt("is_pinned")==1);
  pin.setMinHeight(a.dp(ViewTokens.TOUCH));
  content=field(Ui.t("开始写 Markdown…"),str(j,"content"),17,true);
  content.setGravity(Gravity.TOP|Gravity.START);content.setBackgroundColor(a.paper);
  content.setLineSpacing(0,1.55f);
  preview=new BrowserPane(a,false);
  insert(Ui.t("标题"),"## ","");insert(Ui.t("粗体"),"**","**");insert(Ui.t("斜体"),"*","*");insert(Ui.t("引用"),"> ","");insert(Ui.t("列表"),"- ","");insert(Ui.t("任务"),"- [ ] ","");insert(Ui.t("链接"),"[","](https://)");insert(Ui.t("删除线"),"~~","~~");insert(Ui.t("代码"),"\n```\n","\n```\n");insert(Ui.t("表格"),"\n| 列一 | 列二 |\n| --- | --- |\n|  |  |\n","");
  dialog.notebook(this);
  dialog.setOnExit(this::exit);
  dialog.setOnDismissListener(d->{revision++;preview.destroy();if(a.notebook==this)a.notebook=null;});
  dialog.show();toggle(read);
 }
 void photos(){
  ArrayList<String> pictures=notePictures();
  if(!pictures.isEmpty())new PhotoViewer(a,pictures,0);
 }
 EditText field(String hint,String text,int size,boolean multiline){
  EditText e=new EditText(a);e.setSingleLine(!multiline);e.setHorizontallyScrolling(!multiline);e.setHint(hint);e.setText(text);e.setTextSize(ViewTokens.size(size,a.prefs().getInt("scale",0)));e.setTextColor(a.ink);e.setHintTextColor(a.muted);e.setTypeface(a.song);e.setBackground(null);
  e.setHorizontalScrollBarEnabled(false);e.setVerticalScrollBarEnabled(false);e.setPadding(a.dp(12),a.dp(9),a.dp(12),a.dp(9));return e;
 }
 void insert(String name,String before,String after){
  commands.add(new Command(name,()->{
   if(busy)return;int x=Math.max(0,content.getSelectionStart()),y=Math.max(x,content.getSelectionEnd());
   String value=content.getText().subSequence(x,y).toString();content.getText().replace(x,y,before+value+after);content.setSelection(x+before.length()+value.length());content.requestFocus();
  }));
 }
 ArrayList<String> notePictures(){
  LinkedHashSet<String> urls=new LinkedHashSet<>();
  java.util.regex.Matcher images=java.util.regex.Pattern.compile("!\\[[^\\]\\n]*\\]\\((https://[^\\s)]+)").matcher(content.getText());
  while(images.find())try{m.URIcheck(images.group(1));urls.add(images.group(1));}catch(Exception ignored){}
  return new ArrayList<>(urls);
 }
 void toggle(boolean read){
  screen.setAlbum(read&&!notePictures().isEmpty());screen.setReading(read);
  reading=read;title.setEnabled(!read);int gen=++revision;
  if(!read)return;
  a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(title.getWindowToken(),0);
  String source=content.getText().toString();
  String css=String.format(Locale.ROOT,"body{background:#%06x;color:#%06x;font:17px/1.55 sans-serif;overflow-wrap:anywhere}a{color:#%06x}img{max-width:100%%;height:auto}pre,code{font-family:monospace}pre{padding:16px;overflow:auto}blockquote{margin:16px 0;padding-left:16px;border-left:2px solid currentColor}table{border-collapse:collapse;display:block;overflow:auto}th,td{border:1px solid currentColor;padding:8px}h1,h2,h3{font-family:serif;line-height:1.15}",a.paper&0xffffff,a.ink&0xffffff,a.accent&0xffffff);
  a.run(()->Markdown.render(source),html->{if(revision==gen&&dialog.isShowing())preview.html("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width, initial-scale=1'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline';font-src https://notes.invalid;img-src https://assets.irin.im\"><style>"+(a.prefs().getInt("font",0)==1?css.replace("sans-serif","serif"):css)+"</style>"+html);});
 }
 JSONObject payload(){
  return obj("id",noteId,"mutation_id",note==null?creation:m.uid(),"base_version",note==null?1:note.optInt("version"),"title",m.value(title),"content",content.getText().toString(),"tags",m.tags(m.value(tags)),"is_pinned",pin.isChecked()?1:0);
 }
 void lock(boolean value){
  busy=value;screen.setBusy(value);dialog.setEnabled(!value);
  for(View view:new View[]{title,content,pin,tags})view.setEnabled(!value);
  if(reading)title.setEnabled(false);
 }
 void picture(){
  if(busy)return;
  Runnable select=()->m.pickPhoto(uri->{
   if(!dialog.isShowing())return;
   int pos=Math.max(0,content.getSelectionStart());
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
  a.run(()->note==null?a.api.post("/notes/notes",b):a.api.patch("/notes/notes/"+path(noteId),b),r->{dialog.dismiss();a.confirmed();m.noteDetail(item(r,"note"));},()->lock(false));
 }
 void exit(){
  if(busy)return;
  JSONObject j=note==null?new JSONObject():note;
  if(content.getText().toString().equals(str(j,"content"))&&m.value(title).equals(str(j,"title"))&&pin.isChecked()==(j.optInt("is_pinned")==1)&&m.tags(m.value(tags)).toString().equals(array(j,"tags").toString()))dialog.dismiss();
  else a.confirm(Ui.t("放弃未保存的修改？已上传的附件会保留。"),dialog::dismiss);
 }
}
