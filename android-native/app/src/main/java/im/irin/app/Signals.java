package im.irin.app;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import android.widget.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.io.*;
import okhttp3.*;
import okio.BufferedSink;

public final class Signals extends BroadcastReceiver {
 static final String TRANSFER="transfers", CLOCK="pomodoro", END="pomodoro-end";
 static final AtomicInteger ids=new AtomicInteger(1000);
 static void setup(MainActivity a){
  NotificationManager nm=a.getSystemService(NotificationManager.class);
  for(String channel:new String[]{TRANSFER,CLOCK,END})nm.createNotificationChannel(new NotificationChannel(channel,channel.equals(TRANSFER)?"文件传输":channel.equals(CLOCK)?Ui.t("番茄钟"):"计时结束",channel.equals(END)?NotificationManager.IMPORTANCE_HIGH:NotificationManager.IMPORTANCE_LOW));
  if(!nm.areNotificationsEnabled()&&!a.prefs().getBoolean("asked",false)){
   a.prefs().edit().putBoolean("asked",true).apply();
   a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},91);
  }
 }
 static Notification.Builder notice(Context c,String channel,String title){
  PendingIntent open=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  return new Notification.Builder(c,channel).setSmallIcon(channel.equals(TRANSFER)?R.drawable.ir_15:R.drawable.ir_2).setContentTitle(title).setContentIntent(open);
 }
 static void send(Context c,int id,Notification.Builder n){
  NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm.areNotificationsEnabled())nm.notify(id,n.build());
 }
 static PendingIntent alarm(Context c){return PendingIntent.getBroadcast(c,72,new Intent(c,Signals.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);}
 static void timer(MainActivity a,Modules m){
  AlarmManager am=a.getSystemService(AlarmManager.class);am.cancel(alarm(a));
  a.getSystemService(NotificationManager.class).cancel(71);
  String id=Api.str(m.timer,"id");
  a.prefs().edit().remove("until").apply();
  if(id.isEmpty())return;
  String label="focus".equals(Api.str(m.timer,"type"))?Ui.t("专注"):"休息";
  long seconds=m.remaining(),end=System.currentTimeMillis()+seconds*1000;
  boolean paused=m.timer.optBoolean("paused");
  Notification.Builder n=notice(a,CLOCK,label+(paused?" · 已暂停":"进行中")).setOngoing(true).setOnlyAlertOnce(true);
  if(paused)n.setContentText(String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60));
  else{
   n.setUsesChronometer(true).setChronometerCountDown(true).setWhen(end).setShowWhen(true);
   a.prefs().edit().putLong("until",end).putString("phase",label).apply();
   if(am.canScheduleExactAlarms())am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,end,alarm(a));
   else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,end,alarm(a));
  }
  send(a,71,n);
 }
 static void finished(Context c){
  SharedPreferences p=c.getSharedPreferences("irin",0);
  long end=p.getLong("until",0);if(end==0||end>System.currentTimeMillis()+1000)return;
  p.edit().remove("until").apply();c.getSystemService(NotificationManager.class).cancel(71);
  send(c,72,notice(c,END,p.getString("phase","计时")+Ui.t("结束")).setAutoCancel(true));
 }
 public void onReceive(Context c,Intent intent){finished(c);}
 static final class Speed{
  long start=SystemClock.elapsedRealtime(),last;volatile long rate;
  void sample(long bytes){long now=SystemClock.elapsedRealtime(),dt=now-start;if(dt>=400){rate=Math.max(0,bytes-last)*1000/dt;last=bytes;start=now;}}
  String text(){return MainActivity.bytes(rate)+"/s";}
 }
 static final class Upload implements Inbox.Progress{
  final MainActivity a;final String name;final long size;final int id=ids.incrementAndGet();
  final Speed speed=new Speed();long last,notified;AlertDialog dialog;ProgressBar bar;TextView value;
  Upload(MainActivity host,String file,long length){
   a=host;name=file;size=length;
   a.handler.post(()->{
    if(a.isDestroyed()||a.isFinishing())return;
    LinearLayout box=a.col();box.setPadding(a.dp(20),a.dp(16),a.dp(20),a.dp(16));
    value=a.text("准备上传",14,a.ink,false);bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
    box.addView(value);box.addView(bar,-1,a.dp(20));
    dialog=a.roundedAlert().setTitle(name).setView(box).setNegativeButton("收起",null).create();dialog.show();a.styleSheet(dialog);
   });
   update(file,0,length);
  }
  public void update(String label,long count,long total){
   long now=SystemClock.elapsedRealtime();if(now-last<150&&count<total)return;last=now;speed.sample(count);
   int pct=(int)Math.min(100,count*100/Math.max(1,total));
   String msg=pct+"%   "+MainActivity.bytes(count)+" / "+MainActivity.bytes(total)+"  ·  "+speed.text();
   a.handler.post(()->{if(value!=null){value.setText(msg);bar.setProgress(pct);}});
   if(now-notified>=800||count==total){notified=now;send(a,id,notice(a,TRANSFER,name).setOnlyAlertOnce(true).setOngoing(true).setContentText(msg).setProgress(100,pct,false));}
  }
  void finish(boolean ok){
   String state=ok?"上传完成":"上传失败";
   a.handler.post(()->{if(dialog!=null&&dialog.isShowing()&&!a.isDestroyed())dialog.dismiss();if(!a.isDestroyed())a.toast(state+" · "+name);});
   send(a,id,notice(a,TRANSFER,state).setContentText(name).setAutoCancel(true));
  }
  RequestBody body(File f,MediaType type){return new RequestBody(){
   public long contentLength(){return size;}
   public MediaType contentType(){return type;}
   public void writeTo(BufferedSink sink)throws IOException{
    try(InputStream in=new FileInputStream(f)){byte[] buf=new byte[65536];int n;long sent=0;
     while((n=in.read(buf))!=-1){sink.write(buf,0,n);sent+=n;update(name,sent,size);}
    }
   }
  };}
 }
}
