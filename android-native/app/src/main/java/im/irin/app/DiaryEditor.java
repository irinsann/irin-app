package im.irin.app;

import android.app.*;
import android.content.pm.PackageManager;
import android.location.*;
import android.net.Uri;
import android.os.CancellationSignal;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import org.json.*;
import static im.irin.app.Api.*;

final class DiaryEditor {
 final MainActivity a;
 final Modules m;
 final JSONObject old;
 final MainActivity.Form form;
 final EditText day,body,place;
 final CheckBox pin;
 final LinearLayout attachments;
 final TextView status;
 final AlertDialog dialog;
 final ArrayList<Uri> local=new ArrayList<>();
 final ArrayList<JSONObject> kept=new ArrayList<>();
 final HashMap<Uri,String> uploaded=new HashMap<>();
 CancellationSignal cancel;
 String located="";
 Location fix;
 boolean saving;
 DiaryEditor(Modules modules,JSONObject entry){
  m=modules;a=m.a;old=entry;JSONObject j=old==null?new JSONObject():old;
  form=a.new Form();
  form.heightLimit=a.dp(a.getResources().getConfiguration().screenHeightDp*.55f);
  LinearLayout meta=a.row();form.content.addView(meta,-1,-2);
  LinearLayout date=a.col();a.weight(meta,date);
  day=form.field(date,"",old==null?DiaryTime.today():str(j,"entry_date"),false);
  day.setHint("日记日期");
  day.setPadding(a.dp(10),a.dp(6),a.dp(10),a.dp(6));
  pin=new CheckBox(a);pin.setText("置顶");pin.setTypeface(a.song);pin.setTextColor(a.ink);
  pin.setChecked(j.optInt("pinned")==1||j.optBoolean("pinned"));pin.setMinHeight(a.dp(Design.TOUCH));
  a.hgap(meta,Design.CONTROL_GAP);meta.addView(pin);
  body=form.field("",str(j,"content"),true);body.setHint("写下此刻…");body.setMinLines(3);
  body.setPadding(a.dp(10),a.dp(8),a.dp(10),a.dp(8));
  LinearLayout tools=a.row();form.content.addView(tools,-1,-2);a.gap(form.content,Design.GAP);
  a.weight(tools,a.button("语音",false,()->a.dictate(body)));a.hgap(tools,Design.CONTROL_GAP);
  a.weight(tools,a.button(a.paired()?"图片/视频":"媒体",false,this::pick));a.hgap(tools,Design.CONTROL_GAP);
  a.weight(tools,a.button("定位",false,this::locate));
  place=form.field("",str(j,"location"),false);place.setHint("地点（可选）");
  place.setPadding(a.dp(10),a.dp(6),a.dp(10),a.dp(6));
  status=a.text("",13,a.accent,false);status.setVisibility(View.GONE);form.content.addView(status);
  attachments=a.col();form.content.addView(attachments);
  JSONArray media=array(j,"media");for(int i=0;i<media.length();i++)if(media.optJSONObject(i)!=null)kept.add(media.optJSONObject(i));
  TextView title=a.text(old==null?"写日记":"编辑日记",18,a.ink,true);
  title.setPadding(a.dp(Design.EDGE),a.dp(14),a.dp(Design.EDGE),0);
  dialog=new AlertDialog.Builder(a).setCustomTitle(title).setView(form.scroll).setPositiveButton("保存",null).setNegativeButton("取消",null).create();
  dialog.setOnDismissListener(d->{for(Uri u:local)StillProvider.discard(a,u);if(cancel!=null)cancel.cancel();if(a.editor==this)a.editor=null;});
  dialog.getWindow().setWindowAnimations(R.style.IrinSheetMotion);dialog.getWindow().setGravity(Gravity.BOTTOM);dialog.show();a.styleSheet(dialog);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  dialog.getButton(-1).setOnClickListener(v->save());render();
 }
 void feedback(String msg){status.setVisibility(View.VISIBLE);status.setText(msg);}
 void pick(){if(saving)return;a.pick("irin/media",true,uris->{if(!dialog.isShowing())return;for(Uri u:uris)if("content".equals(u.getScheme())&&!local.contains(u))local.add(u);render();});}
 boolean isVideo(Uri u){return String.valueOf(a.getContentResolver().getType(u)).startsWith("video/");}
 void render(){
  attachments.removeAllViews();int n=0;
  Map<String,String> links=m.companions(new JSONArray(kept),false);
  for(JSONObject j:kept){
   String url=m.first(j,"url","public_url");if(links.containsValue(url))continue;
   String companion=links.get(url);
   ImageView iv=row(++n,()->{kept.remove(j);if(companion!=null)kept.removeIf(x->companion.equals(m.first(x,"url","public_url")));render();});
   if(m.video(j)){iv.setImageResource(android.R.drawable.ic_media_play);iv.setOnClickListener(v->m.playVideo(url));continue;}
   if(companion!=null)mark(iv);
   m.thumbnail(url,iv);iv.setOnClickListener(v->new PhotoViewer(a,Collections.singletonList(url),0,links));
  }
  Map<Uri,Uri> pairs=LivePhoto.pairs(local,m::fileName);
  for(Uri uri:local){
   if(pairs.containsValue(uri))continue;
   ImageView iv=row(++n,()->{local.remove(uri);StillProvider.discard(a,uri);local.remove(pairs.get(uri));render();});
   if(pairs.containsKey(uri))mark(iv);
   iv.setOnClickListener(v->{
    if(isVideo(uri)){Dialog preview=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);VideoView player=new VideoView(a);player.setMediaController(new MediaController(a));player.setVideoURI(uri);preview.setContentView(player);preview.setOnDismissListener(x->player.stopPlayback());preview.show();player.start();return;}
    ArrayList<Uri> photos=new ArrayList<>();for(Uri u:local)if(!isVideo(u))photos.add(u);PhotoViewer.draft(a,photos,photos.indexOf(uri),new ArrayList<>(local));
   });
   m.images.execute(()->{try{android.graphics.Bitmap b=StillProvider.owns(uri)?android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(a.getContentResolver(),uri),(decoder,info,src)->decoder.setTargetSampleSize(Math.max(1,info.getSize().getWidth()/200))):a.getContentResolver().loadThumbnail(uri,new android.util.Size(200,200),null);a.handler.post(()->{if(iv.isAttachedToWindow())iv.setImageBitmap(b);});}catch(Exception ignored){}});
  }
 }
 void mark(ImageView iv){
  TextView label=(TextView)((LinearLayout)iv.getParent()).getChildAt(2);
  label.setText(label.getText()+" · ◎ LIVE");
 }
 ImageView row(int number,Runnable remove){
  LinearLayout r=a.row();attachments.addView(r);a.gap(attachments,Design.CONTROL_GAP);ImageView iv=new ImageView(a);iv.setScaleType(ImageView.ScaleType.CENTER_CROP);iv.setBackground(a.bg(a.soft,Design.RADIUS,false));iv.setClipToOutline(true);r.addView(iv,a.dp(64),a.dp(64));a.hgap(r,Design.CONTROL_GAP);a.weight(r,a.text("附件 "+number,14,a.ink,false));r.addView(a.button("移除",false,()->{if(!saving)remove.run();}));return iv;
 }
 boolean granted(String key){return a.checkSelfPermission(key)==PackageManager.PERMISSION_GRANTED;}
 void locate(){
  if(saving||!dialog.isShowing())return;
  String coarse=android.Manifest.permission.ACCESS_COARSE_LOCATION,fine=android.Manifest.permission.ACCESS_FINE_LOCATION;
  if(!granted(coarse)&&!granted(fine)){a.requestPermissions(new String[]{coarse,fine},73);return;}
  if(cancel!=null)cancel.cancel();CancellationSignal signal=new CancellationSignal();cancel=signal;
  LocationManager manager=a.getSystemService(LocationManager.class);
  try{
   String provider=null;for(String p:new String[]{"fused","network","gps"})if(manager.isProviderEnabled(p)&&(!p.equals("gps")||granted(fine))){provider=p;break;}
   if(provider==null){feedback("请开启系统定位，或手动填写地点");return;}
   feedback("正在定位…");String before=m.value(place);
   a.handler.postDelayed(()->{if(!signal.isCanceled()){signal.cancel();feedback("定位超时，请重试或手动填写");}},18000);
   manager.getCurrentLocation(provider,signal,a.getMainExecutor(),location->{
    if(signal.isCanceled())return;
    if(location==null){signal.cancel();feedback("未获取位置，请重试或手动填写");return;}
    String coords=String.format(Locale.US,"%.5f, %.5f",location.getLatitude(),location.getLongitude());
    if(!Geocoder.isPresent()){apply(signal,location,before,coords);return;}
    new Geocoder(a,Locale.CHINA).getFromLocation(location.getLatitude(),location.getLongitude(),1,new Geocoder.GeocodeListener(){
     public void onGeocode(List<Address> results){String name=results.isEmpty()?null:results.get(0).getAddressLine(0);a.handler.post(()->apply(signal,location,before,name==null?coords:name));}
     public void onError(String reason){a.handler.post(()->apply(signal,location,before,coords));}
    });
   });
  }catch(RuntimeException e){signal.cancel();feedback("定位不可用，请手动填写地点");}
 }
 void apply(CancellationSignal signal,Location location,String before,String name){
  if(signal.isCanceled())return;signal.cancel();
  if(saving||!m.value(place).equals(before)){status.setVisibility(View.GONE);return;}
  fix=location;located=name.trim();place.setText(located);feedback("保存时包含坐标，修改地点可移除坐标");
 }
 void lock(boolean value){saving=value;dialog.setCancelable(!value);dialog.getButton(-1).setEnabled(!value);dialog.getButton(-2).setEnabled(!value);for(View v:new View[]{day,body,place,pin})v.setEnabled(!value);}
 void save(){
  if(saving)return;
  String date=m.value(day),text=body.getText().toString(),loc=m.value(place);
  try{java.time.LocalDate.parse(date);}catch(Exception e){day.setError("请使用 YYYY-MM-DD");return;}
  if(text.trim().isEmpty()&&kept.isEmpty()&&local.isEmpty()){body.setError("写点文字或添加图片");return;}
  if(text.length()>50000){body.setError("正文最多 50000 字");return;}
  if(cancel!=null)cancel.cancel();
  JSONArray ids=new JSONArray();for(JSONObject j:kept)ids.put(str(j,"md5"));
  JSONObject payload=obj("entry_date",date,"content",text,"location",loc,"media_md5s",ids,"pinned",pin.isChecked());
  if(fix!=null&&loc.equals(located))try{payload.put("latitude",fix.getLatitude());payload.put("longitude",fix.getLongitude());}catch(JSONException ignored){}
  lock(true);feedback("保存中…");
  a.run(()->{
   int count=0;for(Uri uri:local){
    String hint="正在上传原图  "+(++count)+" / "+local.size();a.handler.post(()->feedback(hint));
    String md5=uploaded.get(uri);
    if(md5==null){JSONObject media=item(m.upload(uri,"/diary/media/upload",true,50L*1024*1024),"media");md5=str(media,"md5");if(md5.isEmpty())throw new IOException("上传未返回媒体标识");uploaded.put(uri,md5);}
    ids.put(md5);
   }
   return old==null?a.api.post("/diary/entries",payload):a.api.patch("/diary/entries/"+m.id(old),payload);
  },result->{dialog.dismiss();a.toast("日记已保存");if(old==null){m.diaryTrash=false;m.diaryQ="";Arrays.fill(m.diaryFilters,"");}a.navigate("diary");},()->{lock(false);feedback("保存未完成，可重试");});
 }
}
