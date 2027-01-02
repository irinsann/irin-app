package im.irin.app;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.provider.MediaStore;
import java.io.*;
import java.util.concurrent.*;
import okhttp3.*;
import org.json.*;
import im.irin.app.DriveDownloads.Job;

public final class CloudTransfer extends JobService {
 private static final String KEY="drive-queue-v1";
 private static final ExecutorService queue=Executors.newFixedThreadPool(2);
 private static final ConcurrentHashMap<Integer,JobParameters> active=new ConcurrentHashMap<>();
 private static String scope="";
 static synchronized void restore(Api api){
  if(!api.loggedIn()||api.scope().equals(scope))return;
  DriveDownloads.logout();
  scope=api.scope();
  JSONObject record=api.vault.get(KEY);
  if(record==null||!scope.equals(record.optString("scope")))return;
  JSONArray items=Api.array(record,"jobs");
  for(int n=0;n<items.length();n++){
   JSONObject data=items.optJSONObject(n);if(data==null)continue;
   Job j=new Job(data);j.number=data.optInt("number");j.scope=scope;
   j.etag=data.optString("etag");j.saved=uri(data,"saved");j.pending=uri(data,"pending");
   j.state=j.saved!=null?"已完成":api.context.getSystemService(JobScheduler.class).getPendingJob(j.number)!=null?"排队中":"已中断";
   j.bytes=j.saved==null?0:j.size;
   DriveDownloads.jobs.add(j);
  }
 }
 private static Uri uri(JSONObject data,String key){
  String value=data.optString(key);return value.startsWith("content://media/")?Uri.parse(value):null;
 }
 static synchronized void save(Api api){
  if(scope.isEmpty()||!scope.equals(api.scope()))return;
  JSONArray items=new JSONArray();
  for(Job j:DriveDownloads.jobs)if(scope.equals(j.scope))items.put(Api.obj("id",j.id,"name",j.name,"mime",j.mime,"size",j.size,
   "number",j.number,"etag",j.etag,"pending",j.pending,"saved",j.saved));
  try{api.vault.put(KEY,Api.obj("scope",scope,"jobs",items));}catch(Exception ignored){}
 }
 static synchronized void clear(MainActivity a){
  scope="";a.api.vault.delete(KEY);
  for(Job j:DriveDownloads.jobs)if(j.number!=0){a.getSystemService(JobScheduler.class).cancel(j.number);discard(a,j);}
 }
 static void discard(Context c,Job j){
  Uri pending=j.pending;j.pending=null;j.etag="";
  if(pending!=null)try{
   ContentResolver cr=c.getContentResolver();
   try(android.database.Cursor row=cr.query(pending,new String[]{"is_pending"},null,null,null)){
    if(row!=null&&row.moveToFirst()&&row.getInt(0)==1)cr.delete(pending,null,null);
   }
  }catch(Exception ignored){}
 }
 static void schedule(MainActivity a,Job j){
  if(j.number==0)j.number=ThreadLocalRandom.current().nextInt(100000000,1000000000);
  j.scope=a.api.scope();save(a.api);
  JobInfo info=new JobInfo.Builder(j.number,new ComponentName(a,CloudTransfer.class))
   .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setUserInitiated(true).build();
  if(a.getSystemService(JobScheduler.class).schedule(info)!=JobScheduler.RESULT_SUCCESS)throw new IllegalStateException();
 }
 @Override public boolean onStartJob(JobParameters params){
  Api api=new Api(this);restore(api);
  for(Job j:DriveDownloads.jobs)if(j.number==params.getJobId()&&!j.cancelled&&api.loggedIn()&&api.scope().equals(j.scope)){
   active.put(j.number,params);
   setNotification(params,j.number,notice(j),JOB_END_NOTIFICATION_POLICY_REMOVE);
   queue.execute(()->{
    synchronized(j){
     if(active.get(j.number)!=params)return;
     boolean retry=false;
     try{read(api,j,params);j.state="已完成";}
     catch(Exception e){
      retry=!j.cancelled&&e instanceof IOException&&j.retries++<3;
      j.state=j.cancelled?"已取消":retry?"排队中":"下载失败";
     }finally{
      j.call=null;
      if(j.cancelled)discard(this,j);
      save(api);
      if(active.remove(j.number,params)){
       jobFinished(params,retry);
       if(!retry)Signals.send(this,j.notification,Signals.notice(this,Signals.TRANSFER,j.state).setContentText(j.name).setAutoCancel(true));
      }
     }
    }
   });
   return true;
  }
  return false;
 }
 @Override public boolean onStopJob(JobParameters p){
  active.remove(p.getJobId(),p);
  for(Job j:DriveDownloads.jobs)if(j.number==p.getJobId()){
   Call call=j.call;if(call!=null)call.cancel();
   return !j.cancelled&&p.getStopReason()!=JobParameters.STOP_REASON_USER;
  }
  return false;
 }
 private Notification notice(Job j){
  return Signals.notice(this,Signals.TRANSFER,j.name).setOngoing(true).setOnlyAlertOnce(true)
   .setContentText(j.percent()+"% · "+j.speed.text()).setProgress(100,j.percent(),j.size<=0).build();
 }
 private void read(Api api,Job j,JobParameters params)throws Exception{
  ContentResolver cr=getContentResolver();j.state="下载中";
  long start=0;
  if(j.pending!=null&&!j.etag.isEmpty()){
   try(ParcelFileDescriptor file=cr.openFileDescriptor(j.pending,"r")){if(file!=null)start=file.getStatSize();}
   catch(IOException ignored){}
  }
  if(start<=0||start>=j.size){discard(this,j);start=0;}
  Request.Builder request=api.request("GET","/drive/nodes/"+Api.path(j.id)+"/download",null).newBuilder().header("Accept-Encoding","identity");
  if(start>0)request.header("Range","bytes="+start+"-");
  j.call=api.http.newCall(request.build());
  if(j.cancelled||active.get(j.number)!=params)throw new InterruptedIOException();
  try(Response res=j.call.execute()){
   if(res.body()==null)throw new IOException();
   if(start>0&&!TransferRange.valid(start,j.size,j.etag,res.code(),res.header("ETag"),res.header("Content-Range"))){
    discard(this,j);throw new IOException("文件版本已变化");
   }
   ContentValues data=new ContentValues();
   if(start==0){
    if(res.code()!=200)throw new IOException();
    data.put("is_pending",1);data.put("_display_name",j.name);data.put("mime_type",j.mime);
    data.put("relative_path",Environment.DIRECTORY_DOWNLOADS+"/Rinvo");
    j.pending=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,data);
    if(j.pending==null)throw new IOException();
    j.etag=res.header("ETag","");save(api);
   }
   j.bytes=start;
   try(InputStream in=res.body().byteStream();OutputStream out=cr.openOutputStream(j.pending,start==0?"wt":"wa")){
    if(out==null)throw new IOException();
    byte[] b=new byte[131072];long last=0;int n;
    while((n=in.read(b))!=-1){
     if(j.cancelled||active.get(j.number)!=params)throw new InterruptedIOException();
     out.write(b,0,n);j.bytes+=n;j.speed.sample(j.bytes);
     long now=SystemClock.elapsedRealtime();
     if(now-last>900){last=now;getSystemService(NotificationManager.class).notify(j.number,notice(j));}
    }
   }
   if(j.cancelled||active.get(j.number)!=params||j.size>=0&&j.bytes!=j.size)throw new IOException();
   try(ParcelFileDescriptor file=cr.openFileDescriptor(j.pending,"r")){
    if(file==null||file.getStatSize()!=j.bytes){discard(this,j);throw new IOException("下载长度异常");}
   }
   data.clear();data.put("is_pending",0);
   if(cr.update(j.pending,data,null,null)!=1)throw new IOException();
   j.saved=j.pending;j.pending=null;
  }
 }
}
