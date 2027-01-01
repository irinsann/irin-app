package im.irin.app;

import java.util.*;

final class MediaSelection {
 static <T> List<T> expand(List<T> chosen,Map<T,T> pairs,Set<T> stills){
  List<T> result=new ArrayList<>();
  for(T item:chosen){
   result.add(item);
   if(!stills.contains(item)&&pairs.containsKey(item))result.add(pairs.get(item));
  }
  return result;
 }
}
