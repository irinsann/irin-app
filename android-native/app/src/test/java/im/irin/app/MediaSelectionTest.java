package im.irin.app;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class MediaSelectionTest {
 @Test public void mixedLiveAndStaticKeepOrder(){
  var chosen=List.of("a.heic","b.jpg","ordinary.mp4","embedded.jpg");
  var pairs=Map.of("a.heic","a.mov","b.jpg","b.mp4");
  assertEquals(List.of("a.heic","a.mov","b.jpg","ordinary.mp4","embedded.jpg"),
   MediaSelection.expand(chosen,pairs,Set.of("b.jpg","embedded.jpg")));
  assertEquals(chosen,MediaSelection.expand(chosen,pairs,Set.of("a.heic","b.jpg")));
  assertEquals(6,MediaSelection.expand(chosen,pairs,Set.of()).size());
 }
}
