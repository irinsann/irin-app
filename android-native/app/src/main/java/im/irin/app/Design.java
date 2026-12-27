package im.irin.app;
final class Design {
 static final int RADIUS=18, GAP=8, TOUCH=48;
 static final int[][] COLORS={{0xff116753,0xff264f9f,0xff983f24,0xff654197},{0xff9fdfca,0xffb5ccff,0xffffbfaa,0xffd9c0ff}};
 static int accent(boolean dark,int tone){return COLORS[dark?1:0][tone];}
 static float size(int requested,int scale){
  int base=requested<14?13:requested<16?15:requested<18?16:requested<21?19:requested;
  return base*(scale==1?1.09f:scale==2?1.18f:1f);
 }
}
