package im.irin.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class DesignTest {
 @Test public void compactLayoutKeepsTouchTargets(){
  assertTrue(ViewTokens.TOUCH>=48);
  assertTrue(ViewTokens.GAP<ViewTokens.INSET && ViewTokens.INSET<=ViewTokens.EDGE);
  assertTrue(ViewTokens.TIGHT<=ViewTokens.CONTROL_GAP && ViewTokens.CONTROL_GAP<=ViewTokens.GAP);
 }
 @Test public void settingsAdaptToSpace(){
  assertTrue(ViewTokens.paired(360,1f));
  assertFalse(ViewTokens.paired(280,1f));
  assertFalse(ViewTokens.paired(360,1.4f));
  assertTrue(ViewTokens.paired(600,1.4f));
 }
}
