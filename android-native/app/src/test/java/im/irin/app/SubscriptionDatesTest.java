package im.irin.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class SubscriptionDatesTest {
 @Test public void quarterAcrossNewYear(){
  assertEquals("2027-03-30",SubscriptionDates.expiry("2026-12-31","quarter"));
 }
 @Test public void clampedMonthsAndLeapYears(){
  assertEquals("2024-02-29",SubscriptionDates.expiry("2024-01-31","month"));
  assertEquals("2026-04-30",SubscriptionDates.expiry("2026-01-31","quarter"));
  assertEquals("2025-02-28",SubscriptionDates.expiry("2024-02-29","year"));
  assertEquals("2026-12-31",SubscriptionDates.expiry("2026-07-01","half_year"));
 }
 @Test public void inclusiveDaysAndLifetime(){
  assertEquals("2026-12-31",SubscriptionDates.expiry("2026-12-31","day"));
  assertEquals("2027-01-06",SubscriptionDates.expiry("2026-12-31","week"));
  assertEquals("",SubscriptionDates.expiry("2026-12-31","lifetime"));
 }
}
