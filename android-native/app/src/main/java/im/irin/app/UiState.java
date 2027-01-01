package im.irin.app;

/** Identity and progress checks for asynchronous UI work. */
final class UiState {
 static boolean current(Object owner,Object session,Object liveOwner,Object liveSession){
  return owner==liveOwner&&session==liveSession;
 }
 static boolean nextOffset(int offset,int next){return next>offset;}
 static int index(int value,int size){return value>=0&&value<size?value:0;}
 static boolean showDock(int y,int previous,boolean more,boolean typing){
  return !typing && (y<=0 || !more || y<previous);
 }
 static int replyOffset(int top,int height,int viewport,int clearance){
  int usable=Math.max(1,viewport-clearance);
  return Math.max(0,top+Math.min(height,usable)-usable);
 }
 static final class Restore {
  private int last=-1,stalled;
  boolean waitForMore(int wanted,int actual,boolean loading){
   if(actual>=wanted)return false;
   if(loading||actual!=last)stalled=0;else stalled++;
   last=actual;
   return stalled<4;
  }
 }
}
