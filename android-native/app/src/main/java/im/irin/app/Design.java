package im.irin.app;
final class Design {
 // All dimensions are dp. Keep circular controls and progress tracks independent.
 static final int EDGE=16, INSET=12, RADIUS=12, GAP=8, CONTROL_GAP=8, TIGHT=4, TOUCH=48;
 static boolean paired(int widthDp,float scale){
  return widthDp-2*EDGE-CONTROL_GAP>=Math.round(264*Math.max(1f,scale));
 }
 static int menuColumns(int availableDp,float fontScale){
  int minimum=Math.round(80*Math.max(1f,fontScale));
  return Math.max(2,Math.min(4,(availableDp+CONTROL_GAP)/(minimum+CONTROL_GAP)));
 }
 static final int[][] COLORS={{0xff9c5052,0xff344f93,0xff954732,0xff674785},{0xffecc2bf,0xffbccfff,0xffffbca6,0xffdac0fd}};
 static int seal(boolean dark){return dark?0xfff4b1ad:0xff903f45;}
 static int accent(boolean dark,int tone){return COLORS[dark?1:0][tone];}
 static float size(int requested,int scale){
  int base=requested<14?13:requested<16?15:requested<18?16:requested<21?19:requested;
  return base*(scale==1?1.09f:scale==2?1.18f:1f);
 }
}
