package im.irin.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class DesignTest {
 @Test public void compactLayoutKeepsTouchTargets(){
  assertTrue(Design.TOUCH>=48);
  assertTrue(Design.GAP<Design.INSET && Design.INSET<=Design.EDGE);
  assertTrue(Design.TIGHT<=Design.CONTROL_GAP && Design.CONTROL_GAP<=Design.GAP);
 }
 @Test public void settingsAdaptToSpace(){
  assertTrue(Design.paired(360,1f));
  assertFalse(Design.paired(280,1f));
  assertFalse(Design.paired(360,1.4f));
  assertTrue(Design.paired(600,1.4f));
 }
 @Test public void menuFitsCompactScreensAndLargeText(){
  assertEquals(4,Design.menuColumns(392,1f));
  assertEquals(3,Design.menuColumns(312,1f));
  assertEquals(2,Design.menuColumns(272,1.3f));
  for(int width=240;width<=800;width+=8){
   int prev=4;
   for(float scale:new float[]{1f,1.09f,1.18f,1.5f,2f}){
    int cols=Design.menuColumns(width,scale);
    assertTrue(cols>=2&&cols<=prev);
    assertTrue((width-(cols-1)*Design.CONTROL_GAP)/cols>=Design.TOUCH);
    prev=cols;
   }
  }
 }
}
