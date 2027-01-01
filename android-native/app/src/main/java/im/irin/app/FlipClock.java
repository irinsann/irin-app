package im.irin.app;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.Locale;

final class FlipClock extends View {
 final MainActivity a;
 final Dialog dialog;
 final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 final Camera camera=new Camera();
 final Matrix transform=new Matrix();
 final RectF rect=new RectF();
 final int[][] colors={{0xff090a0b,0xff212326,0xfff1eee8},{0xffe6dfce,0xfffaf4e5,0xff2b302a},{0xff10211e,0xff203a34,0xffbee5c2},{0xff160f0c,0xff30211c,0xffffb06b}};
 int theme;
 boolean seconds,date,hour24,keep,animate;
 String before="",value="",caption="",ampm="";
 long changed;
 final Runnable tick=new Runnable(){
  public void run(){
   if(!isAttachedToWindow())return;
   LocalDateTime t=LocalDateTime.now();int h=t.getHour();
   String next=String.format(Locale.ROOT,"%02d%02d",hour24?h:1+(h+11)%12,t.getMinute())+(seconds?String.format(Locale.ROOT,"%02d",t.getSecond()):"");
   if(!next.equals(value)){
    before=value.length()==next.length()?value:next;value=next;
    changed=android.os.SystemClock.uptimeMillis();
    caption=t.getYear()+" 年 "+t.getMonthValue()+" 月 "+t.getDayOfMonth()+" 日     星期"+"一二三四五六日".charAt(t.getDayOfWeek().getValue()-1);
    ampm=hour24?"":h<12?"AM":"PM";
    setContentDescription((hour24?"":ampm+" ")+value.substring(0,2)+":"+value.substring(2,4)+(seconds?":"+value.substring(4):"")+"，轻触设置");
    invalidate();
   }
   long unit=seconds?1000:60000;postDelayed(this,unit-System.currentTimeMillis()%unit+5);
  }
 };
 FlipClock(MainActivity activity){
  super(activity);a=activity;dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
  dialog.setContentView(this);
  Window w=dialog.getWindow();w.setDecorFitsSystemWindows(false);
  w.getAttributes().layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
  setOnClickListener(v->settings());p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.create(Typeface.SANS_SERIF,700,false));
  load();dialog.show();immersive();a.toast("轻触时钟可自定义，返回退出");
 }
 void immersive(){
  WindowInsetsController c=dialog.getWindow().getInsetsController();
  if(c!=null){c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);c.hide(WindowInsets.Type.systemBars());}
 }
 void load(){
  var v=a.prefs();theme=UiState.index(v.getInt("flipTheme",0),colors.length);seconds=v.getBoolean("flipSeconds",false);hour24=v.getBoolean("flip24",true);
  date=v.getBoolean("flipDate",true);keep=v.getBoolean("flipKeep",true);animate=v.getBoolean("flipAnimate",true);
  setKeepScreenOn(keep);value="";removeCallbacks(tick);if(isAttachedToWindow())tick.run();invalidate();
 }
 void settings(){
  MainActivity.Form f=a.new Form();
  Spinner style=f.select("配色",new String[]{"夜幕","暖纸","松绿","琥珀"},theme);
  CheckBox sec=f.check("显示秒钟",seconds),hours=f.check("24 小时制",hour24),day=f.check("显示日期",date),motion=f.check("翻页动画",animate),awake=f.check("保持屏幕常亮",keep);
  AlertDialog d=new AlertDialog.Builder(a).setCustomTitle(f.title("翻页时钟")).setView(f.scroll).setNegativeButton("退出时钟",(x,i)->dialog.dismiss()).setPositiveButton("应用",(x,i)->{
   a.prefs().edit().putInt("flipTheme",style.getSelectedItemPosition()).putBoolean("flipSeconds",sec.isChecked()).putBoolean("flip24",hours.isChecked()).putBoolean("flipDate",day.isChecked()).putBoolean("flipAnimate",motion.isChecked()).putBoolean("flipKeep",awake.isChecked()).apply();load();
  }).show();a.styleSheet(d);d.setOnDismissListener(x->{if(dialog.isShowing())immersive();});
 }
 @Override protected void onAttachedToWindow(){super.onAttachedToWindow();tick.run();}
 @Override protected void onDetachedFromWindow(){removeCallbacks(tick);super.onDetachedFromWindow();}
 @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(focused&&a!=null){removeCallbacks(tick);tick.run();immersive();}}
 void flap(Canvas c,String s,float w,float h,boolean top,float angle){
  c.save();
  if(angle!=0){
   camera.save();camera.setLocation(0,0,-Math.max(8,h/34));camera.rotateX(angle);camera.getMatrix(transform);camera.restore();c.concat(transform);
  }
  c.clipRect(-w/2,top?-h/2:0,w/2,top?0:h/2);rect.set(-w/2,-h/2,w/2,h/2);
  p.setColor(colors[theme][1]);c.drawRoundRect(rect,w*.11f,w*.11f,p);
  p.setColor(colors[theme][2]);p.setTextSize(h*.86f);c.drawText(s,0,h*.31f,p);
  p.setColor(Color.argb((top?15:0)+(int)(Math.abs(angle)*1.45f),0,0,0));c.drawRoundRect(rect,w*.11f,w*.11f,p);
  c.restore();
 }
 void digit(Canvas c,int i,float w,float h,float t){
  String old=before.substring(i,i+1),now=value.substring(i,i+1);
  boolean move=t<1&&!old.equals(now);
  flap(c,now,w,h,true,0);flap(c,move?old:now,w,h,false,0);
  if(move){
   if(t<.5f)flap(c,old,w,h,true,-180*t*t*2);
   else flap(c,now,w,h,false,180*(1-t)*(1-t)*2);
  }
  float seam=Math.max(1,h*.006f);p.setColor(colors[theme][0]);c.drawRect(-w/2,-seam,w/2,seam,p);
 }
 @Override protected void onDraw(Canvas c){
  c.drawColor(colors[theme][0]);int n=value.length();if(n<4)return;
  boolean vertical=getHeight()>getWidth()*1.14f;
  float units=vertical?2.06f:n*1.06f-.06f+(n/2-1)*.24f;
  float w=Math.min(getWidth()*.93f/units,getHeight()*.91f/((vertical?n/2:1)*1.62f+(date?.42f:0)+(hour24?0:.28f)));
  float h=w*1.55f;
  float t=animate&&android.animation.ValueAnimator.areAnimatorsEnabled()?Math.min(1,(android.os.SystemClock.uptimeMillis()-changed)/420f):1;
  float center=getHeight()/2f+(hour24?0:w*.14f)-(date?w*.2f:0),block=(vertical?n/2:1)*1.62f*w;
  for(int i=0;i<n;i++){
   float x=getWidth()/2f+w*(vertical?((i%2)-.5f)*1.06f:i*1.06f+(i/2)*.24f+.5f-units/2);
   float y=center+(vertical?(i/2-(n/2-1)*.5f)*1.62f*w:0);
   c.save();c.translate(x,y);digit(c,i,w,h,t);c.restore();
   if(!vertical&&i%2==1&&i<n-1){
    p.setColor(colors[theme][2]);float dotX=x+w*.65f;
    c.drawCircle(dotX,y-w*.18f,w*.055f,p);c.drawCircle(dotX,y+w*.18f,w*.055f,p);
   }
  }
  p.setColor(colors[theme][2]);p.setAlpha(190);p.setTextSize(Math.min(w*(vertical?.125f:.18f),a.dp(28)));
  if(date&&p.measureText(caption)>getWidth()*.9f)p.setTextSize(p.getTextSize()*getWidth()*.9f/p.measureText(caption));
  if(date)c.drawText(caption,getWidth()/2f,center+block/2+w*.23f,p);
  if(!hour24)c.drawText(ampm,getWidth()/2f,center-block/2-w*.08f,p);
  if(t<1&&!before.equals(value))postInvalidateOnAnimation();
 }
}
