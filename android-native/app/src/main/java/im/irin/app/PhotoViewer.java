package im.irin.app;

import android.app.Dialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.*;

final class PhotoViewer extends View {
 private final MainActivity host;
 private final Dialog dialog;
 private final List<String> urls;

 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final GestureDetector gestures;
 private final ScaleGestureDetector pinch;
 private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
 private final RectF painted=new RectF();
 private BitmapRegionDecoder decoder;
 private Bitmap region,base;
 private float scale,fit,x,y;
 private int index,width,height;
 private volatile int generation;

 private boolean busy,dirty,closing,multi,fromTop;
 private final List<android.net.Uri> local;
 private final LinearLayout scene;
 private final Runnable redraw=this::decode;
 private final Map<String,String> links;
 private final List<android.net.Uri> draftFiles;
 private final boolean allowLive;
 private final TextView live;
 private Runnable play;
 private final FrameLayout stage;
 private TextureView motion;
 private android.media.MediaPlayer player;
 private FileInputStream video;
 private boolean requested;
 private long videoStart,videoLength;
 PhotoViewer(MainActivity a,List<String> items,int start){
  this(a,items,start,Collections.emptyMap(),false);
 }
 PhotoViewer(MainActivity a,List<String> items,int start,Map<String,String> links){
  this(a,items,start,links,true);
 }
 PhotoViewer(MainActivity a,List<String> items,int start,Map<String,String> links,boolean enabled){
  this(a,items,start,null,links,Collections.emptyList(),enabled);
 }
 static void draft(MainActivity a,List<android.net.Uri> selected,int start,List<android.net.Uri> all){
  draft(a,selected,start,all,true);
 }
 static void draft(MainActivity a,List<android.net.Uri> selected,int start,List<android.net.Uri> all,boolean enabled){
  new PhotoViewer(a,Collections.nCopies(selected.size(),""),start,new ArrayList<>(selected),Collections.emptyMap(),all,enabled);
 }
 private PhotoViewer(MainActivity a,List<String> items,int start,List<android.net.Uri> picked,Map<String,String> pairs,List<android.net.Uri> all,boolean enabled){
  super(a);allowLive=enabled;links=pairs;draftFiles=all;
  host=a;urls=items;local=picked;
  setClickable(true);setContentDescription("图片，轻触关闭，双击缩放");
  dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
  LinearLayout root=a.col();scene=root;root.setBackgroundColor(Color.BLACK);
  stage=new FrameLayout(a);root.addView(stage,-1,-1);stage.addView(this,-1,-1);
  live=control("◎ LIVE  ▶",()->{if(play!=null)play.run();});
  live.setBackground(a.bg(0xbb000000,ViewTokens.PILL,false));live.setContentDescription("播放动态照片");
  live.setPadding(a.dp(16),0,a.dp(16),0);
  FrameLayout.LayoutParams lpLive=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
  lpLive.topMargin=a.dp(48);stage.addView(live,lpLive);live.setVisibility(GONE);
  setVerticalScrollBarEnabled(false);setHorizontalScrollBarEnabled(false);
  gestures=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
   public void onLongPress(MotionEvent e){if(play!=null&&live.isEnabled()&&!multi)play.run();}
   public boolean onDown(MotionEvent e){fromTop=decoder==null||y>=-1;return true;}
   public boolean onDoubleTap(MotionEvent e){if(scale>fit*1.1f)fitWidth();else zoom(2.5f,e.getX(),e.getY());return true;}
   public boolean onScroll(MotionEvent down,MotionEvent now,float dx,float dy){
    if(down==null||multi||pinchActive())return true;
    stopMotion();
    float tx=now.getX()-down.getX(),ty=now.getY()-down.getY();
    if(axis==0){
     boolean normal=decoder==null||scale<=fit*1.01f;
     axis=normal&&Math.abs(tx)>Math.abs(ty)&&items.size()>1?1:
          normal&&fromTop&&ty>Math.abs(tx)?2:3;
    }
    if(axis==1){
     int next=index+(tx<0?1:-1);
     offset=next<0||next>=urls.size()?tx*.23f:tx;invalidate();
    }else if(axis==2){offset=Math.max(0,ty);invalidate();}
    else if(decoder!=null){x-=dx;y-=dy;move();}
    return true;
   }
   public boolean onFling(MotionEvent d,MotionEvent e,float vx,float vy){speed=axis==1?vx:vy;return true;}
   public boolean onSingleTapConfirmed(MotionEvent e){if(!multi&&dialog.isShowing())performClick();return true;}
  });
  pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
   public boolean onScale(ScaleGestureDetector d){zoom(d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}
  });
  dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
  dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
  dialog.setContentView(root);dialog.setOnDismissListener(d->{clear();worker.shutdown();});
  dialog.show();Window window=dialog.getWindow();window.setDecorFitsSystemWindows(false);
  WindowManager.LayoutParams lp=window.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;window.setAttributes(lp);
  WindowInsetsController controller=window.getInsetsController();if(controller!=null){controller.hide(WindowInsets.Type.systemBars());controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);}

  show(start);
 }
 @Override public boolean performClick(){super.performClick();if(decoder==null&&!busy)show(index);else closePhoto();return true;}
 void closePhoto(){
  if(closing||!dialog.isShowing())return;closing=true;
  if(!android.animation.ValueAnimator.areAnimatorsEnabled()){dialog.dismiss();return;}
  scene.animate().alpha(0).setInterpolator(new android.view.animation.LinearInterpolator()).setDuration(im.irin.app.ui.theme.MotionTokens.short1).withEndAction(dialog::dismiss).start();
 }
 boolean pinchActive(){return pinch.isInProgress();}
 TextView control(String s,Runnable action){TextView t=host.text(s,15,Color.WHITE,true);t.setGravity(Gravity.CENTER);t.setMinWidth(host.dp(76));t.setMinHeight(host.dp(48));t.setOnClickListener(v->action.run());return t;}
 boolean current(int g){return g==generation&&!closing&&dialog.isShowing()&&!host.isDestroyed();}
 void buffering(int g){
  host.handler.post(()->{
   if(!current(g))return;
   live.setVisibility(VISIBLE);live.setEnabled(true);live.setText("◎ LIVE  缓存中");
   play=()->{requested=!requested;live.setText(requested?"◎ LIVE  等待播放":"◎ LIVE  缓存中");};
  });
 }
 void videoReady(int g,FileInputStream stream,LivePhoto.Clip range)throws IOException{
  long length=range==null?stream.getChannel().size():range.length();
  if(length<=0)throw new IOException("视频为空");
  host.handler.post(()->{
   if(!current(g)){try{stream.close();}catch(IOException ignored){}return;}
   video=stream;videoStart=range==null?0:range.start();videoLength=length;
   play=()->{if(player==null)startMotion(g);else stopMotion();};
   live.setVisibility(VISIBLE);live.setEnabled(true);live.setText("◎ LIVE  ▶");
   if(requested)startMotion(g);
  });
 }
 void cacheMovie(int g,String url,LivePhoto.Clip range){
  if(g!=generation)return;
  buffering(g);
  FileInputStream stream=null;
  try{
   stream=host.modules.original(url);
   videoReady(g,stream,range);
  }catch(Exception e){
   if(stream!=null)try{stream.close();}catch(IOException ignored){}
   host.handler.post(()->{
    if(!current(g))return;
    requested=false;live.setText("◎ LIVE  重试");
    play=()->{requested=true;play=null;host.modules.images.execute(()->cacheMovie(g,url,range));};
   });
  }
 }
 void placeMotion(){
  if(motion==null||scale<=0||width<=0||height<=0)return;
  FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.max(1,Math.round(width*scale)),Math.max(1,Math.round(height*scale)));
  lp.leftMargin=Math.round(x);lp.topMargin=Math.round(y);motion.setLayoutParams(lp);
 }
 void startMotion(int g){
  requested=false;
  if(!current(g)||video==null||player!=null)return;
  if(decoder==null||scale<=0){requested=true;return;}
  fitWidth();
  TextureView layer=new TextureView(host);motion=layer;
  layer.setAlpha(0f);layer.setOpaque(false);layer.setClickable(false);
  stage.addView(layer,1);placeMotion();
  android.media.MediaPlayer p=new android.media.MediaPlayer();player=p;
  live.setText("◎ LIVE  ■");
  p.setOnPreparedListener(mp->{if(current(g)&&player==mp)mp.start();});
  p.setOnInfoListener((mp,what,extra)->{
   if(player==mp&&what==android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)layer.animate().alpha(1f).setDuration(100).start();
   return false;
  });
  p.setOnCompletionListener(mp->{if(player==mp)stopMotion();});
  p.setOnErrorListener((mp,what,extra)->{if(player==mp){stopMotion();host.toast("无法播放动态视频，仍可查看照片");}return true;});
  layer.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
   public void onSurfaceTextureAvailable(SurfaceTexture texture,int w,int h){
    if(!current(g)||player!=p)return;
    Surface surface=new Surface(texture);
    try{
     p.setSurface(surface);p.setDataSource(video.getFD(),videoStart,videoLength);p.prepareAsync();
    }catch(Exception e){stopMotion();host.toast("动态视频读取失败");}
    finally{surface.release();}
   }
   public void onSurfaceTextureUpdated(SurfaceTexture t){}
   public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
   public boolean onSurfaceTextureDestroyed(SurfaceTexture t){host.handler.post(()->{if(player==p)stopMotion();});return true;}
  });
 }
 void stopMotion(){
  requested=false;
  if(player==null)return;
  android.media.MediaPlayer old=player;player=null;old.release();
  TextureView layer=motion;motion=null;layer.setSurfaceTextureListener(null);layer.animate().cancel();stage.removeView(layer);
  live.setText("◎ LIVE  ▶");
 }
 @Override public void onWindowFocusChanged(boolean focus){
  super.onWindowFocusChanged(focus);if(!focus)stopMotion();
 }
 void discover(int g,int i,String url){
  if(g!=generation)return;
  String paired=links.get(url);
  if(paired!=null){cacheMovie(g,paired,null);return;}
  if(local!=null){
   android.net.Uri movie=LivePhoto.pairs(draftFiles,host.modules::fileName).get(local.get(i));
   if(movie!=null){extract(g,i,movie,null);return;}
  }
  try{
   LivePhoto.Clip range;
   if(local!=null){
    File temp=File.createTempFile("motion-still-",".bin",host.getCacheDir());
    try{
     try(InputStream in=host.getContentResolver().openInputStream(local.get(i));OutputStream out=new FileOutputStream(temp)){
      if(in==null)return;LivePhoto.copy(in,out,ImportMedia.LIMIT);
     }
     try(FileInputStream source=new FileInputStream(temp)){range=LivePhoto.scan(source.getChannel());}
    }finally{temp.delete();}
   }else{
    try(FileInputStream source=host.modules.original(url)){range=LivePhoto.scan(source.getChannel());}
   }
   if(range!=null){if(local==null)cacheMovie(g,url,range);else extract(g,i,null,range);return;}
   // Notes and inventory links may only contain the CDN URL, without gallery metadata.
   if(g!=generation||local!=null||!url.matches("https://[^/]+/[0-9a-f]{32}[.](jpg|heic|avif|webp)"))return;
   host.modules.URIcheck(url);
   String hash=url.substring(url.lastIndexOf('/')+1).split("[.]")[0];
   org.json.JSONArray items=Api.array(host.api.get("/pics/images?limit=1&q="+hash),"items");
   org.json.JSONObject image=items.optJSONObject(0);
   if(image==null||!url.equals(image.optString("url")))return;
   org.json.JSONObject metadata=image.optJSONObject("live");
   if(metadata!=null&&!metadata.optString("url").isEmpty()){
    String movie=metadata.optString("url");cacheMovie(g,movie,null);
   }
  }catch(Exception ignored){/* A still remains usable offline or with unsupported metadata. */}
 }
 void extract(int g,int i,android.net.Uri movie,LivePhoto.Clip clip){
  if(g!=generation)return;
  buffering(g);
   File temp=null;
   try{
    temp=File.createTempFile("motion-video-",".mp4",host.getCacheDir());
    try(InputStream in=local==null?host.modules.original(urls.get(i)):
      host.getContentResolver().openInputStream(movie==null?local.get(i):movie);
      OutputStream out=new FileOutputStream(temp)){
     if(in==null)throw new IOException();
     if(clip==null)LivePhoto.copy(in,out,ImportMedia.LIMIT);
     else{
      long skip=clip.start(),left=clip.length();
      while(skip>0){long n=in.skip(skip);if(n==0){if(in.read()<0)throw new EOFException();n=1;}skip-=n;}
      byte[] buf=new byte[65536];
      while(left>0){
       if(g!=generation)throw new InterruptedIOException();
       int n=in.read(buf,0,(int)Math.min(left,buf.length));if(n<0)throw new EOFException();
       out.write(buf,0,n);left-=n;
      }
     }
    }
    FileInputStream ready=new FileInputStream(temp);
    try{videoReady(g,ready,null);}catch(Exception e){ready.close();throw e;}
   }catch(Exception error){
    host.handler.post(()->{if(current(g)){requested=false;live.setText("◎ LIVE  重试");
     play=()->{requested=true;play=null;host.modules.images.execute(()->extract(g,i,movie,clip));};
    }});
   }finally{if(temp!=null)temp.delete();}
 }
 void clear(){
  stopMotion();if(video!=null){try{video.close();}catch(IOException ignored){}video=null;}
  play=null;live.setVisibility(GONE);
  generation++;removeCallbacks(redraw);
  BitmapRegionDecoder old=decoder;decoder=null;if(old!=null)worker.execute(old::recycle);
  region=base=null;busy=dirty=false;invalidate();
 }
 void show(int i){
  if(closing||worker.isShutdown()||i<0||i>=urls.size())return;
  clear();index=i;
  scale=fit=x=y=0;
  Bitmap cached=preview(i);if(cached!=null){base=cached;width=cached.getWidth();height=cached.getHeight();invalidate();}
  int g=generation;String url=urls.get(i);busy=true;
  if(allowLive)host.modules.images.execute(()->discover(g,i,url));
  warm(i-1);warm(i+1);
  worker.execute(()->{
   BitmapRegionDecoder dec=null;
   try{
    if(g!=generation)return;
    if(local==null){
     try(FileInputStream source=host.modules.original(url)){
      if(g!=generation)return;
      try(android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.dup(source.getFD())){dec=BitmapRegionDecoder.newInstance(fd);}
     }
    }else{
     try(InputStream in=host.getContentResolver().openInputStream(local.get(i))){
      if(in==null)throw new IOException();
      dec=BitmapRegionDecoder.newInstance(in);
     }
    }
    if(dec==null)throw new IOException();
    BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=1;
    int w=dec.getWidth(),h=dec.getHeight();while(Math.max(w,h)/opts.inSampleSize>2048)opts.inSampleSize*=2;
    Bitmap small=dec.decodeRegion(new Rect(0,0,w,h),opts);
    BitmapRegionDecoder ready=dec;dec=null;
    host.handler.post(()->{if(g!=generation){ready.recycle();return;}decoder=ready;busy=false;base=small;width=w;height=h;fitWidth();if(requested&&video!=null)startMotion(g);});
   }catch(Exception e){host.handler.post(()->{if(g==generation){busy=false;host.toast("读取失败，轻触重试");}});}
   finally{if(dec!=null)dec.recycle();}
  });
 }
 @Override protected void onSizeChanged(int w,int h,int ow,int oh){stopMotion();fitWidth();}
 void fitWidth(){
  if(decoder==null||getWidth()==0||getHeight()==0)return;
  fit=(float)getWidth()/width;scale=fit;x=y=0;move();
 }
 void zoom(float factor,float fx,float fy){
  if(decoder==null||scale<=0)return;float old=scale;scale=Math.max(Math.min(fit,(float)getHeight()/height),Math.min(Math.max(4,fit*4),old*factor));
  x=fx-(fx-x)*scale/old;y=fy-(fy-y)*scale/old;move();
 }
 float clamp(float p,float gap){return gap>=0?gap/2:Math.min(0,Math.max(gap,p));}
 void move(){
  x=clamp(x,getWidth()-width*scale);y=clamp(y,getHeight()-height*scale);
  invalidate();dirty=true;if(!busy){removeCallbacks(redraw);postOnAnimation(redraw);}
 }
 void decode(){
  if(decoder==null||busy||scale<=0)return;
  Rect r=new Rect(Math.max(0,(int)(-x/scale)),Math.max(0,(int)(-y/scale)),Math.min(width,(int)Math.ceil((getWidth()-x)/scale)),Math.min(height,(int)Math.ceil((getHeight()-y)/scale)));
  if(r.isEmpty())return;
  BitmapFactory.Options opts=new BitmapFactory.Options();int sample=1;
  while(sample*2*scale<=1||(long)(r.width()/sample)*(r.height()/sample)>4000000L||Math.max(r.width(),r.height())/sample>4096)sample*=2;
  opts.inSampleSize=sample;int g=generation;BitmapRegionDecoder source=decoder;busy=true;dirty=false;
  worker.execute(()->{Bitmap b=null;try{b=source.decodeRegion(r,opts);}catch(RuntimeException ignored){}
   Bitmap ready=b;host.handler.post(()->{if(g!=generation)return;busy=false;if(ready!=null){region=ready;painted.set(r);invalidate();}if(dirty)postOnAnimation(redraw);});
  });
 }
 private float offset,speed;
 private int axis;
 private boolean settling;
 private final android.util.LruCache<Integer,Bitmap> neighbors=new android.util.LruCache<>(3);
 private Bitmap preview(int i){
  Bitmap b=neighbors.get(i);
  return b!=null?b:local==null?host.modules.thumbs.get(urls.get(i)):null;
 }
 private void warm(int i){
  if(i<0||i>=urls.size()||neighbors.get(i)!=null)return;
  host.modules.images.execute(()->{
   try(InputStream in=local==null?host.modules.original(urls.get(i)):host.getContentResolver().openInputStream(local.get(i))){
    if(in==null||worker.isShutdown())return;
    android.graphics.ImageDecoder.Source src=local==null?null:android.graphics.ImageDecoder.createSource(host.getContentResolver(),local.get(i));
    Bitmap b;
    if(src!=null)b=ImageDecoder.decodeBitmap(src,(d,info,source)->d.setTargetSampleSize(Math.max(1,(Math.max(info.getSize().getWidth(),info.getSize().getHeight())+1199)/1200)));
    else{
     BitmapRegionDecoder r=BitmapRegionDecoder.newInstance(in);
     try{BitmapFactory.Options opt=new BitmapFactory.Options();opt.inSampleSize=1;
      while(Math.max(r.getWidth(),r.getHeight())/opt.inSampleSize>1600)opt.inSampleSize*=2;
      b=r.decodeRegion(new Rect(0,0,r.getWidth(),r.getHeight()),opt);
     }finally{r.recycle();}
    }
    if(b!=null)host.handler.post(()->{if(!worker.isShutdown()){neighbors.put(i,b);invalidate();}});
   }catch(Exception ignored){}
  });
 }
 @Override protected void onDraw(Canvas c){
  if(axis==2){
   float f=Math.min(1,offset/Math.max(1,getHeight()*.6f));scene.setBackgroundColor(Color.argb((int)(255*(1-f)),0,0,0));
   c.save();c.translate(0,offset);c.scale(1-.24f*f,1-.24f*f,getWidth()/2f,getHeight()/2f);drawPhoto(c);c.restore();return;
  }
  c.save();c.translate(offset,0);drawPhoto(c);c.restore();
  if(axis==1&&offset!=0){
   int next=index+(offset<0?1:-1);
   if(next<0||next>=urls.size())return;
   Bitmap b=preview(next);if(b==null)return;
   float k=getWidth()/(float)b.getWidth(),left=offset+(next-index)*getWidth(),top=Math.max(0,(getHeight()-k*b.getHeight())/2);
   c.drawBitmap(b,null,new RectF(left,top,left+getWidth(),top+k*b.getHeight()),paint);
  }
 }
 private void drawPhoto(Canvas c){
  if(decoder==null){
   if(base!=null){float k=getWidth()/(float)width;float dx=0,dy=Math.max(0,(getHeight()-k*height)/2);c.drawBitmap(base,null,new RectF(dx,dy,dx+k*width,dy+k*height),paint);}
   return;
  }c.save();c.translate(x,y);c.scale(scale,scale);
  if(base!=null)c.drawBitmap(base,null,new RectF(0,0,width,height),paint);
  if(region!=null)c.drawBitmap(region,null,painted,paint);c.restore();
 }
 private void resetDrag(){axis=0;offset=speed=0;scene.setBackgroundColor(Color.BLACK);invalidate();}
 private void settle(boolean up){
  if(axis!=1&&axis!=2){resetDrag();return;}
  int next=index+(offset<0?1:-1);
  boolean fast=offset*speed>0&&Math.abs(speed)>host.dp(650)&&Math.abs(offset)>host.dp(16);
  boolean change=up&&axis==1&&next>=0&&next<urls.size()&&(Math.abs(offset)>getWidth()*.22f||fast);
  boolean exit=up&&axis==2&&(offset>getHeight()*.16f||fast);
  float target=change?Math.signum(offset)*getWidth():exit?getHeight():0;
  settling=true;
  android.animation.ValueAnimator anim=android.animation.ValueAnimator.ofFloat(offset,target);
  anim.setDuration(im.irin.app.ui.theme.MotionTokens.short3);anim.setInterpolator(new android.view.animation.LinearInterpolator());
  anim.addUpdateListener(v->{offset=(float)v.getAnimatedValue();invalidate();});
  anim.addListener(new android.animation.AnimatorListenerAdapter(){public void onAnimationEnd(android.animation.Animator an){
   settling=false;if(exit){dialog.dismiss();return;}resetDrag();if(change)show(next);
  }});anim.start();
 }
 @Override public boolean onTouchEvent(MotionEvent e){
  if(closing||settling)return true;
  int action=e.getActionMasked();
  if(action==MotionEvent.ACTION_DOWN){multi=false;resetDrag();}
  if(e.getPointerCount()>1){stopMotion();multi=true;resetDrag();}
  pinch.onTouchEvent(e);gestures.onTouchEvent(e);
  if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)settle(!multi&&action==MotionEvent.ACTION_UP);
  return true;
 }
}
