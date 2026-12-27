package im.irin.app;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class DiaryTime {
 static final ZoneOffset ZONE=ZoneOffset.ofHours(8);
 private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT);
 static String heading(String date){
  try{
   LocalDate d=LocalDate.parse(date);
   return (d.getYear()==LocalDate.now(ZONE).getYear()?"":d.getYear()+"年")+d.getMonthValue()+"月"+d.getDayOfMonth()+"日  星期"+"一二三四五六日".charAt(d.getDayOfWeek().getValue()-1);
  }catch(DateTimeException e){return date;}
 }
 static String today(){return LocalDate.now(ZONE).toString();}
 static String display(String entryDate,String created){
  if(created==null||created.trim().isEmpty())return entryDate;
  String raw=created.trim().replace(' ','T');
  try{
   Instant when;
   if(raw.matches("[0-9]{10}"))when=Instant.ofEpochSecond(Long.parseLong(raw));
   else if(raw.matches("[0-9]{13}"))when=Instant.ofEpochMilli(Long.parseLong(raw));
   else{
    try{when=OffsetDateTime.parse(raw).toInstant();}
    catch(DateTimeException e){when=LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC);}
   }
   OffsetDateTime local=when.atOffset(ZONE);
   String day=entryDate==null||entryDate.isEmpty()?local.toLocalDate().toString():entryDate;
   return day+"  "+CLOCK.format(local);
  }catch(DateTimeException e){return entryDate;}
 }
}
