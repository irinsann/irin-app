package im.irin.app;

import android.view.*;
import android.widget.TextView;
import java.util.Collection;
import java.util.function.Consumer;

final class TagRow extends ViewGroup {
 private final int gap;
 TagRow(MainActivity a,Collection<String> tags,Consumer<String> click){
  super(a);gap=a.dp(Design.CONTROL_GAP);
  for(String tag:tags){
   TextView chip=a.text("#"+tag,13,a.accent,true);
   chip.setPadding(a.dp(11),a.dp(5),a.dp(11),a.dp(5));chip.setGravity(Gravity.CENTER);
   chip.setMinHeight(a.dp(Design.TOUCH));chip.setSingleLine(true);chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
   a.tap(chip,a.soft,Design.RADIUS,false);chip.setOnClickListener(v->click.accept(tag));
   chip.setContentDescription("筛选标签 "+tag);addView(chip,new LayoutParams(-2,-2));
  }
 }
 @Override protected void onMeasure(int ws,int hs){
  int w=MeasureSpec.getSize(ws),x=0,y=0,line=0;
  for(int i=0;i<getChildCount();i++){
   View v=getChildAt(i);v.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.AT_MOST),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
   if(x>0&&x+v.getMeasuredWidth()>w){x=0;y+=line+gap;line=0;}
   x+=v.getMeasuredWidth()+gap;line=Math.max(line,v.getMeasuredHeight());
  }
  setMeasuredDimension(w,resolveSize(y+line,hs));
 }
 @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
  int x=0,y=0,line=0;
  for(int i=0;i<getChildCount();i++){
   View v=getChildAt(i);int w=v.getMeasuredWidth(),h=v.getMeasuredHeight();
   if(x>0&&x+w>right-left){x=0;y+=line+gap;line=0;}
   v.layout(x,y,x+w,y+h);x+=w+gap;line=Math.max(line,h);
  }
 }
}
