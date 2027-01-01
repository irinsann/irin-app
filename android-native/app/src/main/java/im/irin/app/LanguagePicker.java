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
  LinearLayout box=a.col();int edge=a.dp(ViewTokens.EDGE);box.setPadding(edge,edge,edge,edge);
  a.heading(box,source?"源语言":"目标语言");
  MainActivity.Form form=a.new Form();EditText input=form.field("","",false);form.content.removeView(input);
  input.setHint("搜索语言、代码或输入其他语种");box.addView(input,-1,-2);
  Dialog d=new Dialog(a);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
  ListView list=new ListView(a);list.setDivider(null);
  ArrayList<String> rows=new ArrayList<>(names);
  BaseAdapter adapter=new BaseAdapter(){
   public int getCount(){return rows.size();}
   public String getItem(int i){return rows.get(i);}
   public long getItemId(int i){return i;}
   public View getView(int i,View old,ViewGroup parent){
    TextView t=a.text(getItem(i),16,a.ink,false);t.setGravity(Gravity.CENTER_VERTICAL);
    t.setMinHeight(a.dp(ViewTokens.TOUCH));t.setPadding(a.dp(8),0,a.dp(8),0);return t;
   }
  };
  list.setAdapter(adapter);list.setOnItemClickListener((v,row,i,id)->{choose.accept(rows.get(i));d.dismiss();});
  box.addView(list,new LinearLayout.LayoutParams(-1,0,1));
  TextView custom=a.button("使用输入的语言",false,()->{
   String name=input.getText().toString().trim();
   if(name.length()>64||!name.matches("[\\p{L}][\\p{L}\\p{M}\\p{N} ()（）'’·._-]*")||!source&&AUTO.equals(name)){
    input.setError("请填写语言名称或语言代码");return;
   }
   choose.accept(name);d.dismiss();
  });
  custom.setVisibility(View.GONE);box.addView(custom,-1,-2);
  input.addTextChangedListener(new android.text.TextWatcher(){
   public void beforeTextChanged(CharSequence t,int i,int count,int after){}
   public void onTextChanged(CharSequence t,int i,int before,int count){}
   public void afterTextChanged(android.text.Editable t){
    String q=t.toString().trim().toLowerCase(Locale.ROOT);
    rows.clear();
    for(String name:names)if((name+" "+search.getOrDefault(name,"")).toLowerCase(Locale.ROOT).contains(q))rows.add(name);
    adapter.notifyDataSetChanged();list.setSelection(0);custom.setVisibility(q.isEmpty()?View.GONE:View.VISIBLE);
   }
  });
  d.setContentView(box);d.show();a.styleSheet(d);
  d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  d.getWindow().setLayout(Math.min(a.dp(560),a.getResources().getDisplayMetrics().widthPixels-a.dp(16)),(int)(a.getResources().getDisplayMetrics().heightPixels*.75));
 }
}
