package im.irin.app;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
public class DiaryTimeTest {
 @Test public void rollover(){assertEquals("2026-12-28  00:01",DiaryTime.display("","2026-12-27T16:01:53.112Z"));}
 @Test public void preserveBackdate(){assertEquals("2025-02-01  23:09",DiaryTime.display("2025-02-01","2026-12-27T15:09:10Z"));}
 @Test public void offset(){assertEquals("2026-01-03  14:55",DiaryTime.display("","2026-01-03T14:55:42+08:00"));}
 @Test public void noFakeMidnight(){assertEquals("2021-10-13",DiaryTime.display("2021-10-13",""));}
 @Test public void sqlite(){assertEquals("2026-01-01  08:02",DiaryTime.display("","2026-01-01 00:02:01"));}
}
