package im.irin.app;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.widget.*;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Random;

/** One small, transparent fibre tile shared by all sheets. */
final class Scenery extends Drawable {
 private static final Bitmap TILE=makeTile();
 private final Paint grain=new Paint(Paint.ANTI_ALIAS_FLAG),base=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final float radius;
 private final RectF area=new RectF();
 private static Bitmap makeTile(){
  Bitmap tile=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888);
  Random random=new Random(31);
  int[] pixels=new int[192*192];
  for(int n=0;n<pixels.length;n++){
   int alpha=random.nextInt(10);
   pixels[n]=(alpha<<24)|(random.nextBoolean()?0xffffff:0x321f12);
  }
  tile.setPixels(pixels,0,192,0,0,192,192);
  Canvas c=new Canvas(tile);
  Paint fibre=new Paint(Paint.ANTI_ALIAS_FLAG);
  fibre.setColor(0x115e4934);
  for(int i=0;i<100;i++){
   float x=random.nextInt(192),y=random.nextInt(192);
   c.drawLine(x,y,x+2+random.nextInt(8),y+random.nextInt(5)-2,fibre);
  }
  return tile;
 }
 Scenery(MainActivity a){this(a,a.dark?0xff57363C:0xff874449,Design.RADIUS);}
 Scenery(MainActivity a,int color,int corners){
  radius=a.dp(corners);
  base.setColor(color);
  grain.setShader(new BitmapShader(TILE,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT));
 }
 @Override protected void onBoundsChange(Rect bounds){area.set(bounds);}
 @Override public void draw(Canvas c){
  c.drawRoundRect(area,radius,radius,base);
  c.drawRoundRect(area,radius,radius,grain);
 }
 @Override public void setAlpha(int alpha){base.setAlpha(alpha);grain.setAlpha(alpha);invalidateSelf();}
 @Override public void setColorFilter(ColorFilter f){base.setColorFilter(f);grain.setColorFilter(f);invalidateSelf();}
 @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}

 static void dateCard(MainActivity a,LinearLayout host,LocalDate day,Runnable todayAction){
  LinearLayout box=a.row();
  a.tap(box,Color.TRANSPARENT,Design.RADIUS,false);
  box.setPadding(a.dp(4),a.dp(4),a.dp(4),a.dp(8));
  boolean now=day.equals(LocalDate.now(DiaryTime.ZONE));
  TextView number=a.text(String.format(Locale.ROOT,"%02d",day.getDayOfMonth()),38,Design.seal(a.dark),true);
  number.setFontFeatureSettings("tnum");box.addView(number);a.hgap(box,Design.CONTROL_GAP);
  LinearLayout copy=a.col();a.weight(box,copy);
  copy.addView(a.text("星期"+"一二三四五六日".charAt(day.getDayOfWeek().getValue()-1),16,a.ink,true));
  copy.addView(a.text(day.getYear()+" 年 "+day.getMonthValue()+" 月",13,a.muted,false));
  TextView mark=a.text(now?"今天":"回到今天",13,Design.seal(a.dark),true);
  mark.setPadding(a.dp(8),a.dp(5),a.dp(8),a.dp(5));
  var outline=a.bg(Color.TRANSPARENT,3,false);
  outline.setStroke(Math.max(1,a.dp(.8f)),Design.seal(a.dark));
  mark.setBackground(outline);box.addView(mark);
  box.setOnClickListener(v->todayAction.run());
  host.addView(box,-1,-2);
  android.view.View rule=new android.view.View(a);
  rule.setBackgroundColor(a.muted);host.addView(rule,-1,1);a.gap(host,Design.GAP);
 }
}
