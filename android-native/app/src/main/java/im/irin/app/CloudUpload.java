package im.irin.app;

import android.app.Notification;
import android.content.Context;
import android.content.pm.ServiceInfo;
import androidx.work.*;
import org.json.*;
import java.util.*;
import java.io.*;

public final class CloudUpload extends Worker {
 private static final String KEY="drive-import-v1";
 private static final int NOTICE=74;
 public CloudUpload(Context c,WorkerParameters params){super(c,params);}
 static void cancel(MainActivity a){
  WorkManager.getInstance(a).cancelUniqueWork(KEY);a.api.vault.delete(KEY);
 }
 static void enqueue(MainActivity a,List<Inbox.Item> items,String parent){
  if(restore(a))return;
  JSONArray files=new JSONArray();
  for(Inbox.Item i:items)files.put(i.metadata.getName());
  OneTimeWorkRequest request=new OneTimeWorkRequest.Builder(CloudUpload.class)
   .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
   .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,java.util.concurrent.TimeUnit.SECONDS).build();
  try{
   a.api.vault.put(KEY,Api.obj("id",request.getId().toString(),"scope",a.api.scope(),"files",files,"parent",parent));
   WorkManager.getInstance(a).enqueueUniqueWork(KEY,ExistingWorkPolicy.KEEP,request);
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
   if(info!=null&&!info.getState().isFinished())return;
   JSONObject current=a.api.vault.get(KEY);
   if(current==null||!id.toString().equals(current.optString("id")))return;
   a.api.vault.delete(KEY);a.uploading=false;a.api.invalidate();
   boolean ok=info!=null&&info.getState()==WorkInfo.State.SUCCEEDED;
   if("share".equals(a.current)){
    if(ok&&a.inbox.items().isEmpty()){
     a.modules.folder=task.optString("parent",null);a.modules.driveView="files";a.navigate("drive");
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
   setForegroundAsync(new ForegroundInfo(NOTICE,notice("云盘上传",0,0),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)).get();
   Inbox inbox=new Inbox(c);
   Set<String> selected=new HashSet<>();
   JSONArray files=Api.array(task,"files");
   for(int k=0;k<files.length();k++)selected.add(files.getString(k));
   for(Inbox.Item i:inbox.items()){
    if(!selected.contains(i.metadata.getName()))continue;
    if(isStopped()||!api.loggedIn())return Result.failure();
    Inbox.upload(api,i,task.optString("parent",null),(name,n,total)->{
     if(isStopped())throw new java.util.concurrent.CancellationException();
     long now=android.os.SystemClock.elapsedRealtime();
     if(now-last>900){last=now;c.getSystemService(android.app.NotificationManager.class).notify(NOTICE,notice(name,n,total));}
    });
    inbox.remove(i);
   }
   return Result.success();
  }catch(Api.Failure e){return e.status>=500&&getRunAttemptCount()<3?Result.retry():Result.failure();}
  catch(IOException e){return getRunAttemptCount()<3?Result.retry():Result.failure();}
  catch(Exception e){return Result.failure();}
 }
}
