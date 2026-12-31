package im.irin.app;

import android.graphics.*;
import android.view.*;
import android.widget.*;

final class FocusDial extends FrameLayout {
 final MainActivity a;
 private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final RectF arc=new RectF();
 private float fraction=-1;
 FocusDial(MainActivity activity,TextView time,String label){
  super(activity);a=activity;setWillNotDraw(false);
  LinearLayout stack=a.col();stack.setGravity(Gravity.CENTER);
  stack.addView(a.text(label,14,a.muted,true));a.gap(stack,Design.TIGHT);
  time.setSingleLine(true);time.setFontFeatureSettings("tnum");
  time.setAutoSizeTextTypeUniformWithConfiguration(22,46,1,android.util.TypedValue.COMPLEX_UNIT_SP);
  stack.addView(time,-1,a.dp(60));
  addView(stack,new LayoutParams(-1,-2,Gravity.CENTER));
 }
 @Override protected void onMeasure(int ws,int hs){
  int w=MeasureSpec.getSize(ws),d=Math.min(a.dp(244),w);
  int margin=(w-(int)(d*.71f))/2;
  if(getPaddingLeft()!=margin)setPadding(margin,0,margin,0);
  super.onMeasure(ws,MeasureSpec.makeMeasureSpec(d,MeasureSpec.EXACTLY));
 }
 void progress(long left,long total){
  float next=Math.min(1f,Math.max(0f,(float)left/Math.max(1L,total)));
  if(next!=fraction){fraction=next;invalidate();}
 }
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);
  float x=getWidth()/2f,y=getHeight()/2f,r=y-a.dp(9);
  if(r<=0)return;
  arc.set(x-r,y-r,x+r,y+r);
  pen.setStyle(Paint.Style.STROKE);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeWidth(a.dp(7));
  pen.setColor(a.soft);c.drawOval(arc,pen);
  pen.setColor(a.accent);c.drawArc(arc,-90,360*fraction,false,pen);
  pen.setStrokeWidth(Math.max(1,a.dp(1.3f)));
  c.save();
  for(int i=0;i<60;i++){
   pen.setColor(i%5==0?a.accent:a.border);
   c.drawLine(x,y-r+a.dp(10),x,y-r+a.dp(i%5==0?16:12),pen);c.rotate(6,x,y);
  }
  c.restore();
 }
}
