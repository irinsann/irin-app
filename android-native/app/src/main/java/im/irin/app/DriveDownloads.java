package im.irin.app;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;
import java.io.*;
import okhttp3.Call;
import okhttp3.Response;
import org.json.JSONObject;

public final class DriveDownloads extends Service {
 static final CopyOnWriteArrayList<Job> jobs=new CopyOnWriteArrayList<>();
 static final String CHANNEL="drive-download";
 final ExecutorService queue=Executors.newSingleThreadExecutor();
 static final class Job {
  final Signals.Speed speed=new Signals.Speed();
  String updateUrl,version,digest;File apk;
  java.lang.ref.WeakReference<MainActivity> owner;
  final int notification=Signals.ids.incrementAndGet();
  final String id,name,mime;final long size;
  volatile long bytes;volatile String state="排队中";
  volatile Call call;volatile Uri saved;volatile boolean cancelled,removing;
  Job(JSONObject j){id=Api.str(j,"id");name=Inbox.safeName(Api.str(j,"name"));String type=Api.str(j,"mime");mime=type.isEmpty()?"application/octet-stream":type;size=j.optLong("size",-1);}
  void cancel(){cancelled=true;Call c=call;if(c!=null)c.cancel();}
  int percent(){return (int)Math.min(100,bytes*100/Math.max(1,size));}
  boolean active(){return state.equals("排队中")||state.equals("下载中");}
 }
 static void upgrade(MainActivity a,String url,long size,String version,String name,String digest){
  Job j=new Job(Api.obj("id","update-"+version,"name",name,"size",size));
  j.digest=digest;j.updateUrl=url;j.version=version;j.owner=new java.lang.ref.WeakReference<>(a);
  start(a,j);panel(a);
 }
 static void start(MainActivity a,Job job){
  for(Job other:jobs)if(other.active()&&other.id.equals(job.id)){a.toast("已在下载队列中");return;}
  job.cancelled=false;job.bytes=0;job.state="排队中";jobs.remove(job);jobs.add(0,job);
  try{a.startForegroundService(new Intent(a,DriveDownloads.class).putExtra("node",job.id));a.toast("已加入下载中心");}
  catch(RuntimeException e){job.state="启动失败";a.toast("暂时无法开始下载");}
 }
 static void logout(){for(Job j:jobs)if(j.active())j.cancel();jobs.clear();}
 static void panel(MainActivity a){
  a.page("下载中心");a.line(a.body,"下载 / Irin",14,false);
  if(jobs.isEmpty()){a.empty(a.body,"暂无下载");return;}
  int epoch=a.epoch;
  for(Job j:jobs){
   LinearLayout card=a.card(a.body);a.line(card,j.name,16,true);
   TextView state=a.text("",13,a.muted,false);card.addView(state);
   ProgressBar progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
   progress.setMax(1000);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(a.accent));card.addView(progress,-1,a.dp(14));
   TextView action=a.button("",false,()->{
    if(j.removing)return;
    if(j.active())j.cancel();
    else if(j.apk!=null)a.updates.install(j.apk);
    else if(j.saved!=null){
     try{a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(j.saved,j.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
     catch(RuntimeException e){a.toast("找不到能打开此文件的应用");}
    }else{start(a,j);panel(a);}
   });
   a.gap(card,6);
   LinearLayout buttons=a.row();card.addView(buttons,-1,-2);
   a.weight(buttons,action);a.hgap(buttons,8);
   TextView remove=a.button("删除",false,()->askRemove(a,j));
   remove.setTextColor(a.dark?0xffffafa5:0xffa83731);a.weight(buttons,remove);
   new Runnable(){public void run(){
    if(epoch!=a.epoch||a.isDestroyed())return;
    boolean active=j.active();remove.setVisibility(active?View.GONE:View.VISIBLE);state.setText(j.state+"   "+MainActivity.bytes(j.bytes)+(active&&j.size>0?" / "+MainActivity.bytes(j.size):"")+(active?"  ·  "+j.percent()+"%  ·  "+j.speed.text():""));
    progress.setProgress((int)Math.min(1000,j.bytes*1000/Math.max(1,j.size)));progress.setVisibility(active?View.VISIBLE:View.GONE);
    action.setText(active?"取消":j.apk!=null?"安装更新":j.saved!=null?"打开文件":"重新下载");
    if(active)a.handler.postDelayed(this,350);
   }}.run();
  }
 }
 static void askRemove(MainActivity a,Job j){
  if(j.active()||j.removing||!jobs.contains(j))return;
  if(j.updateUrl!=null){
   a.confirm("移除更新记录及本地安装包？",()->{if(!j.active()){if(j.apk!=null)j.apk.delete();jobs.remove(j);panel(a);}});return;
  }
  boolean local=j.saved!=null;
  String cloud="将云盘源文件移至回收站";
  String[] choices=local?new String[]{"同时删除本机已下载文件",cloud}:new String[]{cloud};
  boolean[] checked=new boolean[choices.length];
  new AlertDialog.Builder(a).setTitle("删除下载记录？\n"+j.name)
   .setMultiChoiceItems(choices,checked,(d,i,on)->checked[i]=on)
   .setNegativeButton("取消",null).setPositiveButton("删除",(d,i)->{
    boolean trash=checked[choices.length-1],disk=local&&checked[0];
    Runnable proceed=()->remove(a,j,disk,trash);
    if(trash)a.confirm("确认将云盘中的「"+j.name+"」移至回收站？"+(disk?"本机文件也将删除。":""),proceed);
    else proceed.run();
   }).show();
 }
 static void remove(MainActivity a,Job j,boolean disk,boolean trash){
  if(j.active()||j.removing||!jobs.contains(j))return;
  int epoch=a.epoch;
  j.removing=true;
  a.run(()->{
   if(disk&&j.saved!=null){
    if(a.getContentResolver().delete(j.saved,null,null)==0){
     try(android.database.Cursor c=a.getContentResolver().query(j.saved,new String[]{"_id"},null,null,null)){
      if(c==null||c.moveToFirst())throw new IOException("本机文件删除失败，已保留记录");
     }
    }
    j.saved=null;j.state="本机文件已删除";
   }
   if(trash&&jobs.contains(j))a.api.delete("/drive/nodes/"+Uri.encode(j.id),null);
   return true;
  },ok->{jobs.remove(j);if(epoch==a.epoch)panel(a);a.toast(trash?"源文件已移至回收站":"已删除下载记录");},
  ()->{j.removing=false;if(epoch==a.epoch)panel(a);});
 }
 @Override public IBinder onBind(Intent intent){return null;}
 @Override public void onCreate(){
  super.onCreate();getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"云盘下载",NotificationManager.IMPORTANCE_LOW));
 }
 Notification message(Job job){
  Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ir_5).setContentTitle("Irin 云盘").setOngoing(true).setOnlyAlertOnce(true);
  if(job!=null)b.setContentTitle(job.name).setContentText(job.percent()+"%  ·  "+job.speed.text()).setProgress(100,(int)Math.min(100,job.bytes*100/Math.max(1,job.size)),job.size<=0);
  return b.build();
 }
 @Override public int onStartCommand(Intent intent,int flags,int startId){
  startForeground(61,message(null));String node=intent==null?null:intent.getStringExtra("node");
  Job selected=null;for(Job j:jobs)if(j.id.equals(node)&&j.state.equals("排队中")){selected=j;break;}
  final Job job=selected;
  queue.execute(()->{try{if(job!=null)download(job);}finally{stopSelfResult(startId);}});
  return START_NOT_STICKY;
 }
 void download(Job job){
  ContentResolver cr=getContentResolver();Uri pending=null;
  try{
   if(job.cancelled)throw new InterruptedIOException();
   job.state="下载中";Api api=new Api(this);
   if(job.updateUrl!=null){downloadApk(job);return;}
   job.call=api.http.newCall(api.request("GET","/drive/nodes/"+Api.path(job.id)+"/download",null));
   if(job.cancelled)throw new InterruptedIOException();
   try(Response res=job.call.execute()){
    if(res.code()!=200||res.body()==null)throw new IOException("下载失败");
    ContentValues data=new ContentValues();
    data.put(MediaStore.MediaColumns.DISPLAY_NAME,job.name);
    data.put(MediaStore.MediaColumns.MIME_TYPE,job.mime);
    data.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Irin");
    data.put(MediaStore.MediaColumns.IS_PENDING,1);
    pending=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,data);
    if(pending==null)throw new IOException();
    try(InputStream in=res.body().byteStream();OutputStream out=cr.openOutputStream(pending,"w")){
     if(out==null)throw new IOException();byte[] buffer=new byte[131072];long last=0;int n;
     while((n=in.read(buffer))!=-1){
      if(job.cancelled)throw new InterruptedIOException();out.write(buffer,0,n);job.bytes+=n;job.speed.sample(job.bytes);
      long now=SystemClock.elapsedRealtime();if(now-last>900){last=now;getSystemService(NotificationManager.class).notify(61,message(job));}
     }
    }
    if(job.cancelled||job.size>=0&&job.bytes!=job.size)throw new IOException();
    data.clear();data.put(MediaStore.MediaColumns.IS_PENDING,0);if(cr.update(pending,data,null,null)!=1)throw new IOException();
    job.saved=pending;pending=null;job.state="已完成";
   }
  }catch(Exception e){job.state=job.cancelled?"已取消":"下载失败";}
  finally{Signals.send(this,job.notification,Signals.notice(this,Signals.TRANSFER,job.state).setContentText(job.name).setAutoCancel(true));job.call=null;if(pending!=null)try{cr.delete(pending,null,null);}catch(Exception ignored){}}
 }
 private Response mirror(Job job)throws IOException{
  String root="https://rawgit.irin.im/";
  String path=job.updateUrl.substring((root+"https://github.com/").length());
  okhttp3.OkHttpClient client=new okhttp3.OkHttpClient.Builder().followSslRedirects(false).readTimeout(45,TimeUnit.SECONDS).build();
  IOException last=new IOException("未能从更新镜像下载 APK");
  for(String url:new String[]{job.updateUrl,root+path,root+"github.com/"+path}){
   if(job.cancelled)throw new InterruptedIOException();
   job.call=client.newCall(new okhttp3.Request.Builder().url(url).header("Accept-Encoding","identity").build());
   Response r=null;
   try{
    r=job.call.execute();
    if(r.code()==200&&r.body()!=null&&(r.body().contentLength()<0||r.body().contentLength()==job.size)){
     byte[] head=r.peekBody(4).bytes();
     if(head.length==4&&head[0]=='P'&&head[1]=='K'&&head[2]==3&&head[3]==4)return r;
    }
   }catch(IOException e){last=e;}
   if(r!=null)r.close();
  }
  throw last;
 }
 void downloadApk(Job job)throws Exception{
  File dir=new File(getCacheDir(),"updates");dir.mkdirs();
  File file=File.createTempFile("irin-",".apk",dir);
  try{
   java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");
   try(Response res=mirror(job)){
    try(InputStream in=res.body().byteStream();FileOutputStream out=new FileOutputStream(file)){
     long last=0;byte[] buf=new byte[131072];int n;
     while((n=in.read(buf))!=-1){
      if(job.cancelled||job.bytes+n>job.size)throw new IOException();
      hash.update(buf,0,n);out.write(buf,0,n);job.bytes+=n;job.speed.sample(job.bytes);
      long now=SystemClock.elapsedRealtime();if(now-last>750){last=now;getSystemService(NotificationManager.class).notify(61,message(job));}
     }
    }
   }
   if(job.bytes!=job.size||job.cancelled)throw new IOException();
   if(!LanWire.hex(hash.digest()).equalsIgnoreCase(job.digest))throw new IOException("安装包摘要不匹配");
   Updates.verify(this,file,job.version);
   if(job.cancelled)throw new InterruptedIOException();
   job.apk=file;job.state="已验证";
   MainActivity a=job.owner.get();
   if(a!=null)a.handler.post(()->{if(!a.isDestroyed()&&!a.isFinishing()&&a.hasWindowFocus()&&jobs.contains(job))a.confirm("更新已验证，立即安装？",()->a.updates.install(file));});
  }finally{if(job.apk==null)file.delete();}
 }
 @Override public void onTimeout(int startId,int fgsType){for(Job j:jobs)if(j.active())j.cancel();stopSelf();}
 @Override public void onDestroy(){queue.shutdown();super.onDestroy();}
}
