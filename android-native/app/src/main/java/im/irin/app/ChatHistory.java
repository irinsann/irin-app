package im.irin.app;

import org.json.*;
import java.util.*;
import static im.irin.app.Api.*;

final class ChatHistory {
 static final int LIMIT=12;
 static JSONArray messages(List<JSONObject> turns,String input){
  int from=turns.size(),length=input.length();
  while(from>0&&turns.size()-from<LIMIT){
   JSONObject t=turns.get(from-1);
   length+=str(t,"input").length()+str(t,"text").length();
   if(length>42000)break;
   from--;
  }
  JSONArray messages=new JSONArray();
  for(int i=from;i<turns.size();i++){
   JSONObject t=turns.get(i);
   messages.put(obj("role","user","content",str(t,"input")));
   messages.put(obj("role","assistant","content",str(t,"text")));
  }
  return messages.put(obj("role","user","content",input));
 }
}
