package im.irin.app;
final class Design {
 static final int EDGE=16, INSET=16, RADIUS=0, GAP=8, CONTROL_GAP=8, TIGHT=8, TOUCH=48;
 static boolean paired(int widthDp,float scale){
  return widthDp-2*EDGE-CONTROL_GAP>=Math.round(264*Math.max(1f,scale));
 }
 static int menuColumns(int availableDp,float fontScale){
  int minimum=Math.round(80*Math.max(1f,fontScale));
  return Math.max(2,Math.min(4,(availableDp+CONTROL_GAP)/(minimum+CONTROL_GAP)));
 }
 static float size(int requested,int scale){
  int base=requested<=13?13:requested<=15?15:requested<=18?17:requested<=24?21:requested<=32?28:requested<=44?40:56;
  return base*(scale==1?1.09f:scale==2?1.18f:1f);
 }
}
