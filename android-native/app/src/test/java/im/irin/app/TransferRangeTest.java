package im.irin.app;
import static org.junit.Assert.*;
import org.junit.Test;
public class TransferRangeTest {
 @Test public void resumeOnlySameVersionAndExactTail(){
  String tag="\"same\"", range="bytes 24-99/100";
  assertTrue(TransferRange.valid(24,100,tag,206,tag,range));
  assertFalse(TransferRange.valid(24,100,tag,200,tag,range));
  assertFalse(TransferRange.valid(24,100,tag,206,"\"new\"",range));
  assertFalse(TransferRange.valid(24,100,tag,206,tag,"bytes 23-99/100"));
  assertFalse(TransferRange.valid(24,100,"",206,"",range));
 }
}
