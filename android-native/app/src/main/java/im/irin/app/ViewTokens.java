package im.irin.app;
final class ViewTokens {
 static final int EDGE=16, INSET=16, RADIUS=im.irin.app.ui.theme.ShapeTokens.MEDIUM, GAP=8, CONTROL_GAP=8, TIGHT=8, TOUCH=48;
 static final int TRACK=im.irin.app.ui.theme.ShapeTokens.TINY, PILL=im.irin.app.ui.theme.ShapeTokens.SHEET;
 static boolean paired(int widthDp,float scale){
  return widthDp-2*EDGE-CONTROL_GAP>=Math.round(264*Math.max(1f,scale));
 }
 static float size(int requested,int scale){
  int base=requested<=13?13:requested<=15?15:requested<=18?17:requested<=24?21:requested<=32?28:requested<=44?40:56;
  return base*(scale==1?1.09f:scale==2?1.18f:1f);
 }
}
