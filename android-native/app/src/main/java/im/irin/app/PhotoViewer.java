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
 private final TextView label;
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
 private volatile Call call;
 private boolean busy,dirty,closing,multi,fromTop;
 private final List<android.net.Uri> local;
 private final LinearLayout scene;
 private final Runnable redraw=this::decode;
 PhotoViewer(MainActivity a,List<String> items,int start){
  this(a,items,start,null);
 }
 static void draft(MainActivity a,List<android.net.Uri> selected,int start){
  new PhotoViewer(a,Collections.nCopies(selected.size(),""),start,new ArrayList<>(selected));
 }
 private PhotoViewer(MainActivity a,List<String> items,int start,List<android.net.Uri> picked){
  super(a);host=a;urls=items;local=picked;
  setClickable(true);setContentDescription("图片，轻触关闭，双击缩放");
  dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
  LinearLayout root=a.col();scene=root;root.setBackgroundColor(Color.BLACK);
  root.setOnApplyWindowInsetsListener((v,in)->{var bars=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return in;});
  LinearLayout top=a.row();label=a.text("",14,Color.WHITE,false);label.setGravity(Gravity.CENTER);
  top.addView(control("关闭",this::closePhoto));a.weight(top,label);top.addView(control("适宽",this::fitWidth));
  root.addView(top,-1,-2);root.addView(this,new LinearLayout.LayoutParams(-1,0,1));
  if(items.size()>1){LinearLayout nav=a.row();a.weight(nav,control("上一张",()->show(index-1)));a.weight(nav,control("下一张",()->show(index+1)));root.addView(nav,-1,-2);}
  gestures=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
   public boolean onDown(MotionEvent e){fromTop=y>=-1;return true;}
   public boolean onDoubleTap(MotionEvent e){if(scale>fit*1.1f)fitWidth();else zoom(2.5f,e.getX(),e.getY());return true;}
   public boolean onScroll(MotionEvent down,MotionEvent now,float dx,float dy){if(!pinchActive()&&decoder!=null){x-=dx;y-=dy;move();}return true;}
   public boolean onFling(MotionEvent d,MotionEvent e,float vx,float vy){
    if(d==null||multi||closing)return true;
    if(fromTop&&scale<=fit*1.01f&&vy>Math.max(800,Math.abs(vx)*1.5f)&&e.getY()-d.getY()>a.dp(68)){closePhoto();return true;}
    if(items.size()>1&&scale<=fit*1.01f&&Math.abs(vx)>Math.max(650,Math.abs(vy)*2)&&Math.abs(e.getX()-d.getX())>a.dp(50))show(index+(vx<0?1:-1));return true;
   }
   public boolean onSingleTapConfirmed(MotionEvent e){if(!multi&&dialog.isShowing())performClick();return true;}
  });
  pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
   public boolean onScale(ScaleGestureDetector d){zoom(d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}
  });
  dialog.setContentView(root);dialog.setOnDismissListener(d->{clear();worker.shutdown();});
  dialog.show();label.setOnClickListener(v->{if(decoder==null&&!busy)show(index);});
  show(start);
 }
 @Override public boolean performClick(){super.performClick();closePhoto();return true;}
 void closePhoto(){
  if(closing||!dialog.isShowing())return;closing=true;
  if(!android.animation.ValueAnimator.areAnimatorsEnabled()){dialog.dismiss();return;}
  scene.animate().alpha(0).setInterpolator(Motion.EXIT).setDuration(Motion.LEAVE).withEndAction(dialog::dismiss).start();
  animate().scaleX(.96f).scaleY(.96f).translationY(host.dp(8)).setInterpolator(Motion.EXIT).setDuration(Motion.LEAVE).start();
 }
 boolean pinchActive(){return pinch.isInProgress();}
 TextView control(String s,Runnable action){TextView t=host.text(s,15,Color.WHITE,true);t.setGravity(Gravity.CENTER);t.setMinWidth(host.dp(76));t.setMinHeight(host.dp(48));t.setOnClickListener(v->action.run());return t;}
 void clear(){
  generation++;removeCallbacks(redraw);Call c=call;if(c!=null)c.cancel();
  BitmapRegionDecoder old=decoder;decoder=null;if(old!=null)worker.execute(old::recycle);
  region=base=null;busy=dirty=false;invalidate();
 }
 void show(int i){
  if(closing||worker.isShutdown()||i<0||i>=urls.size())return;
  int previous=index;clear();index=i;
  if(android.animation.ValueAnimator.areAnimatorsEnabled()){
   animate().cancel();setAlpha(.5f);setTranslationX(host.dp(24)*Integer.compare(i,previous));setScaleX(.98f);setScaleY(.98f);
   animate().alpha(1).translationX(0).scaleX(1).scaleY(1).setInterpolator(Motion.EASE).setDuration(Motion.ARRIVE).start();
  }
  Bitmap cached=local==null?host.modules.thumbs.get(urls.get(i)):null;if(cached!=null){base=cached;width=cached.getWidth();height=cached.getHeight();invalidate();}
  int g=generation;String url=urls.get(i);busy=true;
  label.setText("正在读取原图…");
  worker.execute(()->{
   File tmp=null;BitmapRegionDecoder dec=null;
   try{
    if(g!=generation)return;
    Call req=local==null?host.modules.imageCall(url):null;call=req;if(g!=generation){if(req!=null)req.cancel();return;}
    tmp=File.createTempFile("photo-",".tmp",host.getCacheDir());
    try(Response res=req==null?null:req.execute()){
     if(res!=null&&(!res.isSuccessful()||res.body()==null))throw new IOException();
     try(InputStream in=res==null?host.getContentResolver().openInputStream(local.get(i)):res.body().byteStream();OutputStream out=new FileOutputStream(tmp)){
      byte[] buf=new byte[65536];int n;long total=0;
      while((n=in.read(buf))!=-1){if(g!=generation)return;if((total+=n)>100L*1024*1024)throw new IOException();out.write(buf,0,n);}
     }
    }
    dec=BitmapRegionDecoder.newInstance(tmp.getPath());if(dec==null)throw new IOException();
    BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=1;
    int w=dec.getWidth(),h=dec.getHeight();while(Math.max(w,h)/opts.inSampleSize>2048)opts.inSampleSize*=2;
    Bitmap small=dec.decodeRegion(new Rect(0,0,w,h),opts);
    BitmapRegionDecoder ready=dec;dec=null;
    host.handler.post(()->{if(g!=generation){ready.recycle();return;}decoder=ready;busy=false;base=small;width=w;height=h;label.setText((index+1)+" / "+urls.size()+"    "+w+" × "+h);fitWidth();});
   }catch(Exception e){host.handler.post(()->{if(g==generation){busy=false;label.setText("读取失败，点此重试");}});}
   finally{if(tmp!=null)tmp.delete();if(dec!=null)dec.recycle();}
  });
 }
 @Override protected void onSizeChanged(int w,int h,int ow,int oh){fitWidth();}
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
 @Override protected void onDraw(Canvas c){
  if(decoder==null){
   if(base!=null){float k=Math.min(getWidth()/(float)width,getHeight()/(float)height);float dx=(getWidth()-k*width)/2,dy=(getHeight()-k*height)/2;c.drawBitmap(base,null,new RectF(dx,dy,dx+k*width,dy+k*height),paint);}
   return;
  }c.save();c.translate(x,y);c.scale(scale,scale);
  if(base!=null)c.drawBitmap(base,null,new RectF(0,0,width,height),paint);
  if(region!=null)c.drawBitmap(region,null,painted,paint);c.restore();
 }
 @Override public boolean onTouchEvent(MotionEvent e){if(closing)return true;if(e.getActionMasked()==MotionEvent.ACTION_DOWN)multi=false;if(e.getPointerCount()>1)multi=true;pinch.onTouchEvent(e);gestures.onTouchEvent(e);return true;}
}
