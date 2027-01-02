package im.irin.app;

import android.Manifest;
import android.app.Dialog;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.nio.*;
import java.util.Arrays;
import okhttp3.*;
import org.json.JSONObject;

final class VoiceInput {
 static final int PERMISSION=174, RATE=16000, LIMIT=RATE*60;
 final MainActivity a;
 final EditText target;
 final String before;
 final int start,end;
 final Dialog dialog;
 final LinearLayout panel;
 final TextView status;
 volatile boolean cancelled,finish;
 volatile Call call;
 boolean recording;
 long began;
 final Runnable timer=new Runnable(){
  public void run(){
   if(!recording||cancelled)return;
   long seconds=(SystemClock.elapsedRealtime()-began)/1000;
   status.setText(Ui.t("正在聆听")+"  ·  "+seconds+" / 60 "+Ui.t("秒"));
   if(seconds>=60)complete();else a.handler.postDelayed(this,250);
  }
 };
 VoiceInput(MainActivity activity,EditText field){
  a=activity;target=field;
  before=field==null?"":field.getText().toString();
  int left=field==null?-1:field.getSelectionStart(),right=field==null?-1:field.getSelectionEnd();
  start=Math.min(left,right)<0?before.length():Math.min(left,right);
  end=Math.max(start,Math.max(left,right));
  dialog=new Dialog(a);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  ScrollView scroll=new ScrollView(a);panel=a.col();scroll.addView(panel);
  int pad=a.dp(ViewTokens.EDGE);panel.setPadding(pad,pad,pad,pad);
  status=a.text("",17,a.ink,true);
  dialog.setContentView(scroll);
  dialog.setOnDismissListener(d->cancel());
 }
 void open(){
  dialog.show();a.styleSheet(dialog);
  dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  if(a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)begin();
  else{
   panel.addView(status);status.setText(Ui.t("语音输入需要麦克风权限"));
   a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},PERMISSION);
  }
 }
 void cancel(){
  cancelled=true;recording=false;a.handler.removeCallbacks(timer);
  Call c=call;if(c!=null)c.cancel();
  if(dialog.isShowing())dialog.dismiss();
  if(a.voice==this)a.voice=null;
 }
 void begin(){
  if(cancelled||!dialog.isShowing())return;
  panel.removeAllViews();panel.addView(status);status.setText(Ui.t("正在开启麦克风…"));
  a.gap(panel,ViewTokens.GAP);
  a.line(panel,Ui.t("结束后交由 Cloudflare 识别，满 60 秒自动发送。取消可丢弃录音。"),14,false);
  a.actions(panel,Ui.t("结束并识别"),this::complete,Ui.t("取消"),this::cancel);
  recording=true;
  a.pool.execute(this::capture);
 }
 void complete(){
  if(!recording)return;
  finish=true;recording=false;waiting();
 }
 void waiting(){
  panel.removeAllViews();panel.addView(status);status.setText(Ui.t("正在识别…"));
  a.gap(panel,ViewTokens.GAP);a.action(panel,Ui.t("取消"),false,this::cancel);
 }
 void update(Runnable fn){a.handler.post(()->{if(!cancelled&&dialog.isShowing()&&!a.isDestroyed())fn.run();});}
 void capture(){
  try{
   int channel=AudioFormat.CHANNEL_IN_MONO,format=AudioFormat.ENCODING_PCM_16BIT;
   int size=AudioRecord.getMinBufferSize(RATE,channel,format);
   if(size<=0)throw new Exception("设备不支持此录音格式");
   short[] pcm=new short[LIMIT];int count=0;
   AudioRecord mic=new AudioRecord(MediaRecorder.AudioSource.MIC,RATE,channel,format,Math.max(size,8192));
   try{
    if(cancelled)return;
    mic.startRecording();
    if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new Exception("无法启动麦克风");
    long now=SystemClock.elapsedRealtime();
    update(()->{began=now;timer.run();});
    while(!cancelled&&!finish&&count<LIMIT&&SystemClock.elapsedRealtime()-now<60000){
     int n=mic.read(pcm,count,Math.min(1600,LIMIT-count),AudioRecord.READ_NON_BLOCKING);
     if(n<0)throw new Exception("录音中断，请重录");
     count+=n;if(n==0)Thread.sleep(15);
    }
   }finally{mic.release();}
   if(cancelled)return;
   if(count<7200)throw new Exception("录音过短，请重录");
   update(this::complete);
   byte[] audio=wav(pcm,count);Arrays.fill(pcm,(short)0);
   Request req=a.api.request("POST","/voice",RequestBody.create(audio,MediaType.parse("audio/wav")));
   call=a.api.http.newCall(req);
   if(cancelled)return;
   try(Response res=call.execute()){
    if(res.isRedirect()||res.code()==401)throw new Exception("登录已过期，请重新登录");
    if(res.body()==null)throw new Exception("识别服务没有返回结果");
    JSONObject data=new JSONObject(res.body().string());
    String text=data.optString("text","").trim();
    if(!res.isSuccessful()||text.isEmpty())throw new Exception(data.optString("error","没有听清，请重录"));
    update(()->result(text));
   }
  }catch(SecurityException denied){update(()->error("麦克风权限已关闭，请允许录音后重试"));
  }catch(Exception e){update(()->error(MainActivity.message(e)));}
 }
 static byte[] wav(short[] samples,int n){
  ByteBuffer b=ByteBuffer.allocate(44+n*2).order(ByteOrder.LITTLE_ENDIAN);
  b.putInt(0x46464952).putInt(36+n*2).putInt(0x45564157).putInt(0x20746d66);
  b.putInt(16).putShort((short)1).putShort((short)1).putInt(RATE).putInt(RATE*2);
  b.putShort((short)2).putShort((short)16).putInt(0x61746164).putInt(n*2);
  b.asShortBuffer().put(samples,0,n);return b.array();
 }
 void error(String msg){
  recording=false;panel.removeAllViews();panel.addView(status);status.setText(msg);a.gap(panel,ViewTokens.GAP);
  a.actions(panel,Ui.t("重试"),()->{cancel();a.dictate(target);},Ui.t("关闭"),this::cancel);
 }
 void result(String text){
  recording=false;panel.removeAllViews();a.heading(panel,"识别结果");
  EditText out=new EditText(a);out.setTextColor(a.ink);out.setTypeface(a.song);
  out.setBackground(a.bg(a.surface,ViewTokens.RADIUS,true));out.setPadding(a.dp(ViewTokens.INSET),a.dp(6),a.dp(ViewTokens.INSET),a.dp(6));out.setLineSpacing(a.dp(4),1.12f);out.setMinLines(3);out.setMaxLines(7);out.setText(text);out.setSelection(text.length());
  panel.addView(out,-1,-2);a.gap(panel,ViewTokens.GAP);
  if(target!=null)a.action(panel,Ui.t("插入文字"),true,()->{
   if(!target.isAttachedToWindow()||!before.equals(target.getText().toString())){
    a.toast("原输入框已变化，请复制文字");return;
   }
   String value=out.getText().toString();if(value.trim().isEmpty())return;
   target.getText().replace(start,end,value);target.requestFocus();cancel();
  });
  if(target==null&&a.api.loggedIn())a.action(panel,Ui.t("智能记录"),true,()->{
   String words=out.getText().toString().trim();if(words.isEmpty())return;
   cancel();new QuickEntry(a).open(words);
  });
  a.actions(panel,Ui.t("复制"),()->a.copy(out.getText().toString()),Ui.t("完成"),this::cancel);
 }
}
