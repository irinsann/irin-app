package im.irin.app;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import androidx.core.graphics.ColorUtils;
import java.time.LocalDate;
import java.util.Locale;

/** Scales with its host. The left side is reserved for live, accessible text. */
final class Scenery extends Drawable {
 private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final Path hills=new Path();
 private final int base,light;
 private final boolean night;
 private final float radius;
 private LinearGradient sky;
 Scenery(MainActivity a){
  night=a.dark;
  int tone=Design.accent(false,a.prefs().getInt("tone",0));
  base=ColorUtils.blendARGB(tone,0xff121b22,night?.72f:.49f);
  light=ColorUtils.blendARGB(tone,night?0xff344258:0xffced6b3,night?.65f:.42f);
  radius=a.dp(26);
 }
 @Override protected void onBoundsChange(Rect r){
  sky=new LinearGradient(0,0,r.width(),r.height()*.48f,new int[]{base,ColorUtils.blendARGB(base,light,.28f),light},new float[]{0,.54f,1},Shader.TileMode.CLAMP);
 }
 @Override public void draw(Canvas c){
  Rect r=getBounds();float w=r.width(),h=r.height();
  if(w<=0||h<=0)return;
  c.save();c.translate(r.left,r.top);
  hills.reset();hills.addRoundRect(0,0,w,h,radius,radius,Path.Direction.CW);c.clipPath(hills);
  brush.setShader(sky);c.drawRect(0,0,w,h,brush);brush.setShader(null);
  float unit=Math.min(w*.065f,h*.17f),x=w*.82f,y=h*.32f;
  brush.setColor(0x18fff2ca);c.drawCircle(x,y,unit*1.52f,brush);
  brush.setColor(night?0xffe1e9e9:0xffffdfaa);c.drawCircle(x,y,unit,brush);
  if(night){
   brush.setColor(0xaaffffef);
   for(int i=1;i<13;i++)c.drawCircle(w*(.48f+(i*37%47)*.01f),h*(.08f+(i*17%32)*.01f),unit*(i%3==0?.045f:.026f),brush);
  }
  for(int n=0;n<3;n++){
   hills.reset();hills.moveTo(0,h);
   for(int i=0;i<=120;i++){
    float u=i/120f;
    double wave=.085*Math.sin(16*u+n*3)+.027*Math.sin(41*u+n)+.009*Math.sin(125*u);
    hills.lineTo(w*u,h*(float)(1.04+wave+(.16*n-.72)*u));
   }
   hills.lineTo(w,h);hills.close();
   brush.setColor(n==0?0x46e0ede0:n==1?0x8024363b:0xaf101d24);c.drawPath(hills,brush);
  }
  c.restore();
 }
 @Override public void setAlpha(int alpha){brush.setAlpha(alpha);}
 @Override public void setColorFilter(ColorFilter filter){brush.setColorFilter(filter);}
 @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}

 static void dateCard(MainActivity a,LinearLayout host,LocalDate day){
  LinearLayout box=a.col();box.setBackground(new Scenery(a));
  box.setPadding(a.dp(20),a.dp(17),a.dp(16),a.dp(18));
  LocalDate today=LocalDate.now(DiaryTime.ZONE);
  boolean now=day.equals(today);
  TextView month=a.text(day.getYear()+" 年  "+day.getMonthValue()+" 月",14,0xffedf5ed,false);
  box.addView(month);a.gap(box,4);
  LinearLayout row=a.row();box.addView(row);
  TextView number=a.text(String.format(Locale.ROOT,"%02d",day.getDayOfMonth()),44,Color.WHITE,true);
  number.setFontFeatureSettings("tnum");row.addView(number);a.hgap(row,12);
  LinearLayout copy=a.col();row.addView(copy);
  copy.addView(a.text("星期"+"一二三四五六日".charAt(day.getDayOfWeek().getValue()-1),16,Color.WHITE,true));
  a.gap(copy,4);
  copy.addView(a.text(now?"今天":"回到今天",13,0xffeef6ef,false));
  box.setOnClickListener(v->{a.selectedDay=LocalDate.now(DiaryTime.ZONE);a.navigate("home");});
  host.addView(box,-1,-2);a.gap(host,14);
 }
}
