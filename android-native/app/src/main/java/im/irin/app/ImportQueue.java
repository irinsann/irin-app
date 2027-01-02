package im.irin.app;

import android.content.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import okhttp3.MediaType;
import org.json.JSONObject;

final class ImportQueue {
 final MainActivity a;
 final Set<File> excluded=new HashSet<>();
 List<Inbox.Item> lanFiles=Collections.emptyList();
 boolean classified;
 ImportQueue(MainActivity a){this.a=a;}

 void handle(Intent intent){
  if(intent==null)return;
  String action=intent.getAction();
  boolean view=Intent.ACTION_VIEW.equals(action),many=Intent.ACTION_SEND_MULTIPLE.equals(action);
  if(!view&&!many&&!Intent.ACTION_SEND.equals(action))return;
  a.setIntent(new Intent(a,MainActivity.class));
  LinkedHashSet<Uri> uris=new LinkedHashSet<>();
  try{
   if(intent.getData()!=null&&"content".equals(intent.getData().getScheme()))uris.add(intent.getData());
   if(many){
    List<Uri> list=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM,Uri.class);
    if(list!=null)uris.addAll(list);
   }else if(!view){
    Uri one=intent.getParcelableExtra(Intent.EXTRA_STREAM,Uri.class);if(one!=null)uris.add(one);
   }
   CharSequence text=view?null:intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
   ClipData clip=intent.getClipData();
   if(clip!=null)for(int j=0;j<clip.getItemCount();j++){
    ClipData.Item item=clip.getItemAt(j);
    if(item.getUri()!=null)uris.add(item.getUri());
    else if(!view&&text==null)text=item.getText();
   }
   uris.remove(null);
   stage(new ArrayList<>(uris),text==null?null:text.toString(),false);
  }catch(RuntimeException e){a.toast("无法打开分享内容，请从文件管理器重新选择");}
 }
 void stage(List<Uri> uris,String text){stage(uris,text,false);}
 private void stage(List<Uri> uris,String text,boolean append){
  if(a.staging||a.uploading){a.toast("请先完成当前导入或上传");return;}
  if(uris.isEmpty()&&(text==null||text.isEmpty())){a.toast("未收到可导入的文件");return;}
  if(uris.size()>50){a.alert("文件过多","每次最多导入 50 个文件，请分批选择。");return;}
  a.staging=true;
  if(!append){excluded.clear();for(Inbox.Item old:a.inbox.items())excluded.add(old.file);}
  show();
  a.run(()->{
   ArrayList<String> errors=new ArrayList<>();
   if(uris.isEmpty()){
    try{a.inbox.stageText(text,a::progress);}catch(Exception e){errors.add(MainActivity.message(e));}
   }else{
    int index=0;
    for(Uri uri:new LinkedHashSet<>(uris)){
     index++;
     try{a.inbox.stage(uri,a::progress);}catch(Exception e){errors.add("第 "+index+" 个文件 · "+MainActivity.message(e));}finally{StillProvider.discard(a,uri);}
    }
   }
   return errors;
  },errors->{
   a.staging=false;
   if("share".equals(a.current))show();
   if(!errors.isEmpty())a.alert("部分文件未导入",String.join("\n",errors));
  },()->{a.staging=false;if("share".equals(a.current))show();});
 }
 void sent(Inbox.Item item,LocalSend page){
  List<Inbox.Item> rest=new ArrayList<>(lanFiles);
  rest.remove(item);lanFiles=rest;
  page.presentation.setSelection(rest.isEmpty()?"发送完成 · 可继续选择文件":"待发送 "+rest.size()+" 个文件");
 }
 static boolean media(Inbox.Item i){return ImportMedia.eligible(i.size,i.media);}
 void show(){
  a.current="share";a.page("文件导入");lanFiles=Collections.emptyList();
  a.shell.setProgress(a.staging?"正在读取文件…":a.uploading?"正在上传…":"");
  if(!a.staging&&!a.uploading&&!classified&&!a.inbox.items().isEmpty()){
   classified=true;
   a.run(()->{a.inbox.classifyLegacy();return true;},ok->{if(a.current.equals("share")&&!a.staging&&!a.uploading)show();});
  }
 }
 void appendFiles(){a.pick("*/*",true,u->stage(u,null,true));}
 void removeCopies(List<Inbox.Item> chosen){
  a.confirm("移除所选的 "+chosen.size()+" 个本机副本？原文件不受影响。",()->{
   for(Inbox.Item i:chosen){a.inbox.remove(i);excluded.remove(i.file);}show();
  });
 }
 void sendDrive(List<Inbox.Item> chosen){
  a.chooseFolder(null,"云盘根目录",(parent,name)->a.confirm("上传所选 "+chosen.size()+" 个文件到 "+name+"？",()->upload(chosen,parent,false)));
 }
 void sendLan(List<Inbox.Item> chosen){
  long total=0;for(Inbox.Item i:chosen)total+=i.size;
  if(total>LanWire.MAX){a.toast("一次最多发送 32 GiB，请分批选择");return;}
  lanFiles=new ArrayList<>(chosen);a.navigate("localsend");
 }
 void sendMedia(List<Inbox.Item> pics){
  a.confirm("将 "+pics.size()+" 个媒体上传到托管？同名照片和 MOV / MP4 将关联为 Live 图，视频含声音。获得链接的人可查看。其他文件留在导入队列。",()->upload(pics,null,true));
 }
 void upload(List<Inbox.Item> batch,String parent,boolean pics){
  if(a.uploading||a.staging||!a.api.loggedIn())return;
  CloudUpload.enqueue(a,batch,parent,pics);
 }
}
