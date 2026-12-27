package im.irin.app;

import android.graphics.*;
import android.view.View;
import java.util.Locale;
import org.json.JSONObject;

final class FileBadge extends View {
 private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final String kind,ext;
 private final int tone;
 private final Path sheet=new Path(),tab=new Path(),symbol=new Path();
 private final boolean night;
 static String extension(JSONObject j){
  String name=Api.str(j,"name").toLowerCase(Locale.ROOT);
  int dot=name.lastIndexOf('.');
  return dot>0?name.substring(dot+1):"";
 }
 static boolean photo(JSONObject j){
  String mime=Api.str(j,"mime").toLowerCase(Locale.ROOT);
  return !"folder".equals(Api.str(j,"kind"))&&(mime.matches("image/(jpeg|png|gif|webp|bmp|heif|heic|avif)")||extension(j).matches("jpe?g|png|gif|webp|bmp|heic|heif|avif"));
 }
 FileBadge(MainActivity a,JSONObject j){
  super(a);night=a.dark;
  String e=extension(j),mime=Api.str(j,"mime").toLowerCase(Locale.ROOT);
  if("folder".equals(Api.str(j,"kind"))){kind="文件夹";tone=0xffd88b22;}
  else if(photo(j)||mime.startsWith("image/")){kind="图片";tone=0xff328475;}
  else if(mime.startsWith("video/")||e.matches("mov|mkv|mp4|avi|m4v|webm")){kind="视频";tone=0xff7656bc;}
  else if(mime.startsWith("audio/")||e.matches("mp3|wav|flac|ogg|m4a|aac")){kind="音频";tone=0xffc64d82;}
  else if(e.matches("zip|rar|tar|7z|gz|bz2|xz")||mime.contains("zip")){kind="压缩包";tone=0xffa66a2a;}
  else if(e.equals("pdf")||mime.equals("application/pdf")){kind="PDF";tone=0xffcf473e;}
  else if(e.matches("xlsx?|csv|ods")||mime.contains("sheet")){kind="表格";tone=0xff228150;}
  else if(e.matches("pptx?|key|odp")||mime.contains("presentation")){kind="演示";tone=0xffcb612f;}
  else if(e.matches("apk|aab")){kind="应用";tone=0xff388452;}
  else if(e.matches("docx?|rtf|odt|txt|md")||mime.startsWith("text/")){kind="文档";tone=0xff376fc1;}
  else{kind="文件";tone=0xff66788a;}
  ext=e.matches("[a-z0-9]{1,5}")?e.toUpperCase(Locale.ROOT):kind;
  setContentDescription(kind);
  sheet.moveTo(9,8);sheet.quadTo(9,3,14,3);sheet.lineTo(29,3);sheet.lineTo(40,14);sheet.lineTo(40,40);sheet.quadTo(40,45,35,45);sheet.lineTo(14,45);sheet.quadTo(9,45,9,40);sheet.close();
  tab.moveTo(29,3);tab.lineTo(29,11);tab.quadTo(29,14,32,14);tab.lineTo(40,14);tab.close();
  brush.setStrokeCap(Paint.Cap.ROUND);brush.setStrokeJoin(Paint.Join.ROUND);
  brush.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));brush.setTextAlign(Paint.Align.CENTER);
 }
 private void fill(int color){brush.setStyle(Paint.Style.FILL);brush.setColor(color);}
 private void pen(int color,float width){fill(color);brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(width);}
 @Override protected void onDraw(Canvas c){
  float k=Math.min(getWidth(),getHeight())/48f;c.save();c.translate((getWidth()-48*k)/2,(getHeight()-48*k)/2);c.scale(k,k);
  symbol.reset();
  if(kind.equals("文件夹")){
   fill(tone);c.drawRoundRect(2,7,20,24,5,5,brush);c.drawRoundRect(2,11,46,41,6,6,brush);
   fill(0xffffefc5);c.drawRoundRect(5,14,43,32,3,3,brush);
   fill(0xffffc34f);c.drawRoundRect(2,17,46,41,5,5,brush);
   pen(0xffffd988,1.5f);c.drawLine(7,18,41,18,brush);
  }else if(kind.equals("图片")||kind.equals("视频")||kind.equals("音频")){
   fill(tone);c.drawRoundRect(3,5,45,43,9,9,brush);fill(Color.WHITE);
   if(kind.equals("图片")){
    c.drawCircle(15,16,3.8f,brush);symbol.moveTo(7,34);symbol.lineTo(17,24);symbol.lineTo(23,30);symbol.lineTo(33,18);symbol.lineTo(41,28);symbol.lineTo(41,36);symbol.lineTo(7,36);symbol.close();c.drawPath(symbol,brush);
   }else if(kind.equals("视频")){
    symbol.moveTo(19,14);symbol.lineTo(34,24);symbol.lineTo(19,34);symbol.close();c.drawPath(symbol,brush);
   }else{
    c.drawOval(10,28,21,36,brush);c.drawOval(26,25,37,33,brush);
    pen(Color.WHITE,3);c.drawLine(19.5f,32,19.5f,15,brush);c.drawLine(35.5f,29,35.5f,12,brush);pen(Color.WHITE,5);c.drawLine(20,16,35,13,brush);
   }
  }else{
   fill((tone&0xffffff)|(night?0x77000000:0x24000000));c.drawPath(sheet,brush);
   fill(tone);c.drawPath(tab,brush);
   pen(night?0xffd4dedf:tone,2);
   if(kind.equals("压缩包")){for(int i=0;i<6;i++)c.drawLine(19+i%2*3,7+i*3,22+i%2*3,7+i*3,brush);}
   else{c.drawLine(15,17,27,17,brush);c.drawLine(15,22,32,22,brush);}
   fill(tone);c.drawRoundRect(4,26,41,42,4,4,brush);fill(Color.WHITE);brush.setTextSize(10.5f);if(brush.measureText(ext)>32)brush.setTextSize(10.5f*32/brush.measureText(ext));c.drawText(ext,22.5f,34-(brush.ascent()+brush.descent())/2,brush);
  }
  c.restore();
 }
}
