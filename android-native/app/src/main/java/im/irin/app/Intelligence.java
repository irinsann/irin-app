package im.irin.app;
import java.util.*;
import org.json.*;
import static im.irin.app.Api.str;
final class Intelligence {
 static void usage(MainActivity a,List<JSONObject> turns,JSONObject turn){
  JSONObject u=turn.optJSONObject("usage");if(u==null){a.alert("本次用量","模型未返回用量，无法估算费用");return;}
  long tokens=0;double cost=0;int missing=0;
  for(JSONObject t:turns){JSONObject v=t.optJSONObject("usage");if(v==null){missing++;continue;}tokens+=v.optLong("total");cost+=v.optDouble("usd");}
  a.alert("Token · "+str(turn,"model"),String.format(Locale.US,"输入 %,d（缓存 %,d）\n输出 %,d\n本次 %,d · $%.8f\n\n保留记录累计 %,d · $%.8f\n按模型公开单价估算，未抵扣免费额度。",u.optLong("input"),u.optLong("cached"),u.optLong("output"),u.optLong("total"),u.optDouble("usd"),tokens,cost)+(missing>0?"\n有 "+missing+" 次未返回用量。":""));
 }
}
