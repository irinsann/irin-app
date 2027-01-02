package im.irin.app;

import android.app.Notification;
import android.content.Context;
import android.content.pm.ServiceInfo;
import androidx.work.*;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import okio.BufferedSink;
import org.json.*;
import java.util.*;
import java.io.*;

public final class CloudUpload extends Worker {
 private static final String KEY="drive-import-v1";
 private static final int NOTICE=74;
 public CloudUpload(Context c,WorkerParameters params){super(c,params);}
 static void cancel(MainActivity a){
  a.uploading=false;WorkManager.getInstance(a).cancelUniqueWork(KEY);a.api.vault.delete(KEY);
 }
 static void enqueue(MainActivity a,List<Inbox.Item> items,String parent,boolean pics){
  if(restore(a))return;
  JSONArray files=new JSONArray();
  for(Inbox.Item i:items)files.put(i.metadata.getName());
  OneTimeWorkRequest request=new OneTimeWorkRequest.Builder(CloudUpload.class)
   .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
   .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,java.util.concurrent.TimeUnit.SECONDS).build();
  try{
   a.api.vault.put(KEY,Api.obj("id",request.getId().toString(),"scope",a.api.scope(),"files",files,"parent",parent,"pics",pics));
   WorkManager.getInstance(a).enqueueUniqueWork(KEY,ExistingWorkPolicy.REPLACE,request);
   restore(a);
  }catch(Exception e){a.api.vault.delete(KEY);a.toast("无法加入上传队列");}
 }
 static boolean restore(MainActivity a){
  JSONObject task=a.api.vault.get(KEY);
  if(task==null||!a.api.loggedIn()||!a.api.scope().equals(task.optString("scope")))return false;
  if(a.uploading)return true;
  a.uploading=true;
  if("share".equals(a.current))a.imports.show();
  UUID id=UUID.fromString(task.optString("id"));
  WorkManager.getInstance(a).getWorkInfoByIdLiveData(id).observe(a,info->{
   JSONObject current=a.api.vault.get(KEY);
   if(current==null||!id.toString().equals(current.optString("id")))return;
   if(info!=null&&!info.getState().isFinished()){
    if("share".equals(a.current)&&a.uploading)a.shell.setProgress(Ui.t("正在上传…")+" "+info.getProgress().getInt("percent",0)+"%");
    return;
   }
   a.api.vault.delete(KEY);a.uploading=false;a.api.invalidate();
   boolean ok=info!=null&&info.getState()==WorkInfo.State.SUCCEEDED;
   if("share".equals(a.current)){
    if(ok&&a.inbox.items().isEmpty()){
     if(task.optBoolean("pics"))a.navigate("pics");
     else {a.modules.folder=task.optString("parent",null);a.modules.driveView="files";a.navigate("drive");}
    }else a.imports.show();
   }
   a.toast(ok?"上传完成":"未完成的文件已保留");
  });
  return true;
 }
 private Notification notice(String name,long n,long size){
  int pct=(int)Math.min(100,n*100/Math.max(1,size));
  return Signals.notice(getApplicationContext(),Signals.TRANSFER,name).setOnlyAlertOnce(true)
   .setOngoing(true).setProgress(100,pct,size<=0).setContentText(pct+"%").build();
 }
 private long last;
 @Override public Result doWork(){
  Context c=getApplicationContext();Api api=new Api(c);
  JSONObject task=api.vault.get(KEY);
  if(task==null||!getId().toString().equals(task.optString("id"))||!api.loggedIn()||!api.scope().equals(task.optString("scope")))return Result.failure();
  try{
   setForegroundAsync(new ForegroundInfo(NOTICE,notice(task.optBoolean("pics")?"托管上传":"云盘上传",0,0),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)).get();
   Inbox inbox=new Inbox(c);
   Set<String> selected=new HashSet<>();
   JSONArray files=Api.array(task,"files");
   for(int k=0;k<files.length();k++)selected.add(files.getString(k));
   List<Inbox.Item> batch=new ArrayList<>();
   for(Inbox.Item item:inbox.items())if(selected.contains(item.metadata.getName()))batch.add(item);
   boolean pics=task.optBoolean("pics");
   Map<Inbox.Item,Inbox.Item> pairs=pics?LivePhoto.pairs(batch,x->x.name):new HashMap<>();
   pairs.entrySet().removeIf(e->!e.getKey().media.startsWith("image/")||!e.getValue().media.startsWith("video/"));
   Set<Inbox.Item> movies=new HashSet<>(pairs.values());
   Map<Inbox.Item,String> saved=new HashMap<>();
   List<Inbox.Item> order=new ArrayList<>(batch);
   order.sort(Comparator.comparingInt(x->movies.contains(x)?0:1));
   for(Inbox.Item i:order){
    if(isStopped()||!api.loggedIn())return Result.failure();
     if(!i.file.isFile()||i.file.length()!=i.size)throw new IOException("本机副本不完整");
     if(pics){
      if(!ImportQueue.media(i))throw new IOException("不支持的媒体");
      MediaType type=MediaType.get(i.media);
      Inbox.Item movie=pairs.get(i);
      if(movie!=null&&!saved.containsKey(movie))throw new IOException("请重试上传配套视频");
      okhttp3.RequestBody body=body(i,type);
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
       inbox.remove(movie);
      }
      if(result.optString("url").isEmpty())throw new IOException("托管未返回链接");
     }else Inbox.upload(api,i,task.optString("parent",null),this::progress);
     if(!movies.contains(i))inbox.remove(i);
   }
   return Result.success();
  }catch(Api.Failure e){return e.status>=500&&getRunAttemptCount()<3?Result.retry():Result.failure();}
  catch(IOException e){return getRunAttemptCount()<3?Result.retry():Result.failure();}
  catch(Exception e){return Result.failure();}
 }
 private void progress(String name,long n,long total){
  if(isStopped())throw new java.util.concurrent.CancellationException();
  long now=android.os.SystemClock.elapsedRealtime();
  if(now-last>900){
   last=now;
   getApplicationContext().getSystemService(android.app.NotificationManager.class).notify(NOTICE,notice(name,n,total));
   setProgressAsync(new Data.Builder().putInt("percent",(int)Math.min(100,n*100/Math.max(1,total))).build());
  }
 }
 private RequestBody body(Inbox.Item item,MediaType type){
  return new RequestBody(){
   public long contentLength(){return item.size;}
   public MediaType contentType(){return type;}
   public void writeTo(BufferedSink sink)throws IOException{
    try(InputStream in=new FileInputStream(item.file)){
     byte[] buffer=new byte[65536];int n;long sent=0;
     while((n=in.read(buffer))!=-1){sink.write(buffer,0,n);sent+=n;progress(item.name,sent,item.size);}
    }
   }
  };
 }
}
