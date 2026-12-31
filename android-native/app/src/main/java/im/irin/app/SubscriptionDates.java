package im.irin.app;

import java.time.LocalDate;

/** Mirrors subscriptions/lib/dates.js. The last usable day is inclusive. */
final class SubscriptionDates {
 static String expiry(String start,String period){
  LocalDate first=LocalDate.parse(start);
  if("day".equals(period))return first.toString();
  if("week".equals(period))return first.plusDays(6).toString();
  int months=switch(period){
   case "month"->1;
   case "quarter"->3;
   case "half_year"->6;
   case "year"->12;
   default->0;
  };
  if(months==0)return "";
  LocalDate boundary=first.plusMonths(months);
  return (boundary.getDayOfMonth()<first.getDayOfMonth()?boundary:boundary.minusDays(1)).toString();
 }
}
