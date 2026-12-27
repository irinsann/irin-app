package im.irin.app;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.rules.TemporaryFolder;
public class V3Test {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 @Test public void https(){
  assertEquals("https://example.org",Api.server("https://example.org/"));
  for(String u:new String[]{"http://example.org","https://u:p@example.org/","https://example.org/data","file:///data","https://example.org/?q=1","https://"})
   assertThrows(IllegalArgumentException.class,()->Api.server(u));
 }
 @Test public void cacheResize() throws Exception{
  OriginalCache c=new OriginalCache(temp.getRoot(),600000);
  c.read("a",o->o.write(new byte[240000])).close();
  c.read("b",o->o.write(new byte[240000])).close();
  c.resize(250000);assertEquals(240000,c.used());c.clear();assertEquals(0,c.used());
 }
 @Test public void releaseOrdering(){
  assertTrue(Updates.newer("3.0.2500","3.0.0"));
  assertTrue(Updates.newer("3.1.0","3.0.2500"));
  assertFalse(Updates.newer("3.0.0","3.0.2500"));
 }
}
