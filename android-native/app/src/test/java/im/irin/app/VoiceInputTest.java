package im.irin.app;
import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.*;
public class VoiceInputTest {
 @Test public void wavContainsOnlyRecordedSamples(){
  byte[] data=VoiceInput.wav(new short[]{-1200,3200,10},2);
  ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
  assertEquals(48,data.length);assertEquals(40,b.getInt(4));
  assertEquals(16000,b.getInt(24));assertEquals(4,b.getInt(40));
  assertEquals(-1200,b.getShort(44));assertEquals(3200,b.getShort(46));
 }
}
