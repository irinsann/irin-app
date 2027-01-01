package im.irin.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class UiStateTest {
 @Test public void dockDoesNotCoverReadingOrKeyboard(){
  assertFalse(UiState.showDock(40,20,true,false));
  assertTrue(UiState.showDock(20,40,true,false));
  assertTrue(UiState.showDock(100,80,false,false));
  assertTrue(UiState.showDock(0,0,true,false));
  assertFalse(UiState.showDock(0,0,false,true));
 }
 @Test public void revealOnlyAsMuchOfReplyAsNeeded(){
  assertEquals(0,UiState.replyOffset(200,100,600,80));
  assertEquals(80,UiState.replyOffset(400,200,600,80));
  assertEquals(400,UiState.replyOffset(400,1400,600,80));
  assertEquals(400,UiState.replyOffset(400,1400,60,80));
 }
 @Test public void delayedResponseCannotReplaceNewSession(){
  Object api=new Object(),old=new String("same"),current=new String("same");
  assertTrue(UiState.current(api,old,api,old));
  assertFalse(UiState.current(api,old,api,current));
  assertFalse(UiState.current(api,old,new Object(),old));
  assertFalse(UiState.current(api,old,api,null));
 }
 @Test public void shorterListStopsTryingToScroll(){
  UiState.Restore restore=new UiState.Restore();
  assertTrue(restore.waitForMore(800,320,false));
  for(int n=0;n<10;n++)restore.waitForMore(800,320,false);
  assertFalse(restore.waitForMore(800,320,false));
 }
 @Test public void renderingAndPagingKeepTargetUntilReached(){
  UiState.Restore restore=new UiState.Restore();
  for(int n=0;n<20;n++)assertTrue(restore.waitForMore(800,320,true));
  assertTrue(restore.waitForMore(800,640,false));
  assertFalse(restore.waitForMore(800,800,false));
 }
 @Test public void cursorMustAdvance(){
  assertFalse(UiState.nextOffset(60,0));
  assertFalse(UiState.nextOffset(60,60));
  assertTrue(UiState.nextOffset(60,120));
 }
 @Test public void invalidSelectionFallsBackToFirstOption(){
  assertEquals(0,UiState.index(-1,3));
  assertEquals(0,UiState.index(3,3));
  assertEquals(2,UiState.index(2,3));
 }
}
