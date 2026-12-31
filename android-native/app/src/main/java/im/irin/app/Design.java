package im.irin.app;
final class Design {
 // All dimensions are dp. Keep circular controls and progress tracks independent.
 static final int EDGE=16, INSET=12, RADIUS=12, GAP=12, CONTROL_GAP=8, TIGHT=4, TOUCH=48;
 static int menuColumns(int availableDp,float fontScale){
  int minimum=Math.round(80*Math.max(1f,fontScale));
  return Math.max(2,Math.min(4,(availableDp+CONTROL_GAP)/(minimum+CONTROL_GAP)));
 }
 static final int[][] COLORS={{0xff285e4d,0xff344f93,0xff954732,0xff674785},{0xffa4deca,0xffbccfff,0xffffbca6,0xffdac0fd}};
 static int seal(boolean dark){return dark?0xffffad96:0xffa33524;}
 static int accent(boolean dark,int tone){return COLORS[dark?1:0][tone];}
 static float size(int requested,int scale){
  int base=requested<14?13:requested<16?15:requested<18?16:requested<21?19:requested;
  return base*(scale==1?1.09f:scale==2?1.18f:1f);
 }
}
