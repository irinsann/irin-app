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
  page.selection.setText(rest.isEmpty()?"发送完成 · 可继续选择文件":"待发送 "+rest.size()+" 个文件");
 }
 static boolean media(Inbox.Item i){return ImportMedia.eligible(i.size,i.media);}
 void show(){
  a.current="share";a.page("文件导入");a.swipe.setEnabled(false);lanFiles=Collections.emptyList();
  LinearLayout head=a.row();a.body.addView(head);a.weight(head,a.text("导入文件",24,a.ink,true));
  if(!a.staging&&!a.uploading)head.addView(a.button("添加文件",false,()->a.pick("*/*",true,u->stage(u,null,true))));
  a.gap(a.body,Design.GAP);
  a.status=a.text(a.staging?"正在读取文件…":a.uploading?"正在上传…":"",15,a.accent,true);
  a.body.addView(a.status);a.gap(a.body,Design.GAP);
  if(a.staging||a.uploading)return;
  List<Inbox.Item> items=a.inbox.items();
  if(items.isEmpty()){a.empty(a.body,"从文件管理器打开，或从其他应用分享至 Rinvo");return;}
  if(!classified){
   classified=true;
   a.run(()->{a.inbox.classifyLegacy();return true;},ok->{if(a.current.equals("share")&&!a.staging&&!a.uploading)show();});
  }
  LinearLayout destinations=a.col();a.body.addView(destinations);
  if(!a.api.loggedIn())a.action(a.body,"登录后继续",true,a::loginPage);
  LinearLayout tools=a.row();a.body.addView(tools);
  TextView select=a.button("全选",false,()->{}),remove=a.button("移除所选",false,()->{});
  a.weight(tools,select);a.hgap(tools,Design.CONTROL_GAP);a.weight(tools,remove);a.gap(a.body,Design.GAP);
  List<CheckBox> checks=new ArrayList<>();
  Runnable refresh=()->{
   List<Inbox.Item> chosen=new ArrayList<>(),pics=new ArrayList<>();long bytes=0;
   for(Inbox.Item i:items)if(!excluded.contains(i.file)){chosen.add(i);bytes+=i.size;if(media(i))pics.add(i);}
   a.status.setText("已选 "+chosen.size()+" / "+items.size()+" 个  ·  "+MainActivity.bytes(bytes));
   select.setText(chosen.size()==items.size()?"取消全选":"全选");
   remove.setEnabled(!chosen.isEmpty());remove.setAlpha(chosen.isEmpty()?.45f:1f);
   remove.setOnClickListener(v->a.confirm("移除所选的 "+chosen.size()+" 个本机副本？原文件不受影响。",()->{
    for(Inbox.Item i:chosen){a.inbox.remove(i);excluded.remove(i.file);}show();
   }));
   destinations.removeAllViews();
   if(!a.api.loggedIn()||chosen.isEmpty())return;
   LinearLayout box=a.card(destinations);
   a.line(box,"选择去向",16,true);
   a.action(box,"云盘 · "+chosen.size()+" 个文件",true,()->a.chooseFolder(null,"云盘根目录",(parent,name)->
    a.confirm("上传所选 "+chosen.size()+" 个文件到 "+name+"？",()->upload(chosen,parent,false))));
   a.action(box,"LocalSend · 发送给附近设备",false,()->{
    long total=0;for(Inbox.Item i:chosen)total+=i.size;
    if(total>LanWire.MAX){a.toast("一次最多发送 32 GiB，请分批选择");return;}
    lanFiles=new ArrayList<>(chosen);a.navigate("localsend");
   });
   if(!pics.isEmpty())a.action(box,"托管 · "+pics.size()+" 个图片或视频",false,()->
    a.confirm("将 "+pics.size()+" 个媒体上传到托管？同名照片和 MOV / MP4 将关联为 Live 图，视频含声音。获得链接的人可查看。其他文件留在导入队列。",()->upload(pics,null,true)));
   int skipped=chosen.size()-pics.size();
   if(skipped>0)a.line(box,skipped+" 个文件不适用于托管。仅支持可识别的图片和视频，单个不超过 50 MiB。",13,false);
  };
  for(Inbox.Item i:items){
   LinearLayout card=a.card(a.body),row=a.row(),copy=a.col();card.addView(row);
   CheckBox check=new CheckBox(a);checks.add(check);check.setChecked(!excluded.contains(i.file));
   check.setContentDescription(i.name);check.setButtonTintList(android.content.res.ColorStateList.valueOf(a.accent));
   row.addView(check);a.hgap(row,Design.CONTROL_GAP);a.weight(row,copy);
   a.line(copy,i.name,16,true);
   String kind=media(i)?(i.media.startsWith("image/")?"图片":"视频")+" · 可上传托管":i.size>ImportMedia.LIMIT?"超出托管限制":i.mime;
   a.line(copy,MainActivity.bytes(i.size)+" · "+kind,13,false);
   check.setOnCheckedChangeListener((btn,on)->{if(on)excluded.remove(i.file);else excluded.add(i.file);refresh.run();});
   card.setOnClickListener(v->check.toggle());
  }
  select.setOnClickListener(v->{
   boolean all=true;for(CheckBox c:checks)all&=c.isChecked();
   excluded.clear();if(all)for(Inbox.Item i:items)excluded.add(i.file);show();
  });
  refresh.run();
 }
 void upload(List<Inbox.Item> batch,String parent,boolean pics){
  if(a.uploading||a.staging||!a.api.loggedIn())return;
  Api api=a.api;JSONObject session=api.token;
  a.uploading=true;show();
  a.run(()->{
   List<String> failed=new ArrayList<>();
   Map<Inbox.Item,Inbox.Item> pairs=pics?LivePhoto.pairs(batch,x->x.name):new HashMap<>();
   pairs.entrySet().removeIf(e->!e.getKey().media.startsWith("image/")||!e.getValue().media.startsWith("video/"));
   Set<Inbox.Item> movies=new HashSet<>(pairs.values());
   Map<Inbox.Item,String> saved=new HashMap<>();
   List<Inbox.Item> order=new ArrayList<>(batch);
   order.sort(Comparator.comparingInt(x->movies.contains(x)?0:1));
   for(Inbox.Item i:order){
    if(session!=api.token||!api.loggedIn())throw new IOException("会话已更改，请重新登录后重试");
    Signals.Upload report=new Signals.Upload(a,i.name,i.size);boolean ok=false;
    try{
     if(!i.file.isFile()||i.file.length()!=i.size)throw new IOException("本机副本不完整");
     if(pics){
      if(!media(i))throw new IOException("不支持的媒体");
      MediaType type=MediaType.get(i.media);
      Inbox.Item movie=pairs.get(i);
      if(movie!=null&&!saved.containsKey(movie))throw new IOException("请重试上传配套视频");
      okhttp3.RequestBody body=report.body(i.file,type);
      if(movie!=null)body=new okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
        .addFormDataPart("files",i.name,body).addFormDataPart("live_movie",saved.get(movie)).build();
      JSONObject result=api.binary("POST","/pics/upload?filename="+Api.path(i.name),body);
      if(movies.contains(i)){
       String key=result.optString("md5");
       if(!key.matches("[0-9a-f]{32}")||result.optString("url").isEmpty())throw new IOException("未取得动态视频标识");
       saved.put(i,key);
      }
      if(movie!=null){
       JSONObject live=Api.item(result,"image").optJSONObject("live");
       if(live==null)throw new IOException("照片已保存，动态关联未完成");
       if(!live.optString("url").contains(saved.get(movie)))throw new IOException("照片已有其他动态内容，请分开上传");
       a.inbox.remove(movie);
      }
      if(result.optString("url").isEmpty())throw new IOException("托管未返回链接");
     }else Inbox.upload(api,i,parent,report);
     ok=true;if(!movies.contains(i))a.inbox.remove(i);
    }catch(Api.Failure e){if(e.status==401)throw e;failed.add(i.name+" · "+MainActivity.message(e));}
    catch(Exception e){failed.add(i.name+" · "+MainActivity.message(e));}
    finally{report.finish(ok);}
   }
   return failed;
  },failed->{
   a.uploading=false;
   if("share".equals(a.current)){
    if(a.inbox.items().isEmpty()){
     if(!pics){a.modules.folder=parent;a.modules.driveView="files";}
     a.navigate(pics?"pics":"drive");
    }else show();
   }
   if(!failed.isEmpty())a.alert("未完成的文件已保留",String.join("\n",failed));
   else a.toast("已上传 "+batch.size()+" 个文件");
  },()->{a.uploading=false;if("share".equals(a.current)&&a.api.loggedIn())show();});
 }
}
