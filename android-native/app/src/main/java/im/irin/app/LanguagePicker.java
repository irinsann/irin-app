package im.irin.app;

import android.app.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

final class LanguagePicker {
 static final String AUTO="自动检测";
 static void open(MainActivity a,boolean source,Consumer<String> choose){
  LinkedHashSet<String> names=new LinkedHashSet<>();
  if(source)names.add(AUTO);
  Collections.addAll(names,"简体中文","英语","繁体中文","日语","韩语","法语","德语","西班牙语","俄语","葡萄牙语","意大利语","粤语","阿拉伯语","泰语","越南语");
  Map<String,String> search=new LinkedHashMap<>();
  for(String code:Locale.getISOLanguages()){
   Locale l=Locale.forLanguageTag(code);
   String name=l.getDisplayLanguage(Locale.SIMPLIFIED_CHINESE);
   names.add(name);search.put(name,code+" "+l.getDisplayLanguage(Locale.ENGLISH)+" "+l.getDisplayLanguage(l));
  }
  search.put("简体中文","zh zh-cn chinese");search.put("繁体中文","zh-tw chinese");
  new EditorialDialog(a).language(names,search,source,choose);
 }
}
