package im.irin.app;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.text.SimpleDateFormat;

public final class MainActivity extends Activity {
 static final String[] KEYS={"diary","ledger","pomodoro","countdown","notes","drive","pics","subscriptions"};
 static final String[] TITLES={"日迹","记账本","番茄钟","倒数日","记事本","云盘","图床","订阅管理"};
 static final String[] MARKS={"▤","▱","◷","▦","▧","▰","▧","◫"};
 Api api;Inbox inbox;Modules modules;LinearLayout root,body,toolbar,dock;TextView status;
 final ExecutorService pool=Executors.newFixedThreadPool(3); final Handler handler=new Handler(Looper.getMainLooper());
 int paper,surface,ink,muted,border,accent,soft;boolean dark;String current="home";int epoch=0;boolean staging,uploading;
 private volatile long lastProgress; private java.util.function.Consumer<List<Uri>> picker;private java.util.function.Consumer<Uri> saver;
 interface Work<T>{T run()throws Exception;}
 interface Success<T>{void accept(T result)throws Exception;}
 @Override public void onCreate(Bundle b){super.onCreate(b);NativeRuntime.verify();api=new Api(this);inbox=new Inbox(this);modules=new Modules(this);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);build();handle(getIntent());if(!api.loggedIn())loginPage();else if(!inbox.items().isEmpty())sharePage();else navigate("home");}
 @Override public void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handle(i);}
 @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);build();if(staging||uploading)sharePage();else if(api.loggedIn())navigate(current);else loginPage();}
 @Override public void onBackPressed(){if("drive".equals(current)&&modules.driveBack())return;if(!"home".equals(current)&&api.loggedIn()){navigate("home");return;}super.onBackPressed();}
 void theme(){dark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;paper=Color.parseColor(dark?"#151B17":"#F5F4EF");surface=Color.parseColor(dark?"#202A23":"#FFFEFA");ink=Color.parseColor(dark?"#E8E8DE":"#26332A");muted=Color.parseColor(dark?"#A5B2A5":"#67766B");border=Color.parseColor(dark?"#39443B":"#DBDFD6");accent=Color.parseColor(dark?"#BBD0B4":"#365D48");soft=Color.parseColor(dark?"#314338":"#E6EDE2");}
 int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
 GradientDrawable bg(int color,int radius,boolean stroke){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius));if(stroke)b.setStroke(dp(1),border);return b;}
 void tap(View v,int c,int radius,boolean stroke){v.setBackground(new RippleDrawable(ColorStateList.valueOf(dark?0x33FFFFFF:0x22365D48),bg(c,radius,stroke),null));}
 LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
 LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
 TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));t.setIncludeFontPadding(true);return t;}
 void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
 void hgap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(dp(n),1));}
 void weight(LinearLayout row,View v){row.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
 TextView button(String title,boolean primary,Runnable click){TextView t=text(title,14,primary?(dark?paper:Color.WHITE):ink,true);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(46));t.setPadding(dp(13),dp(10),dp(13),dp(10));tap(t,primary?accent:surface,13,!primary);t.setOnClickListener(v->click.run());t.setFocusable(true);return t;}
 void action(LinearLayout l,String title,boolean primary,Runnable click){l.addView(button(title,primary,click),new LinearLayout.LayoutParams(-1,-2));gap(l,8);}
 void actions(LinearLayout l,String a,Runnable ra,String b,Runnable rb){LinearLayout r=row();weight(r,button(a,true,ra));hgap(r,8);weight(r,button(b,false,rb));l.addView(r);gap(l,9);}
 LinearLayout card(LinearLayout l){LinearLayout c=col();c.setPadding(dp(15),dp(12),dp(15),dp(12));tap(c,surface,17,true);l.addView(c,new LinearLayout.LayoutParams(-1,-2));gap(l,10);return c;}
 TextView heading(LinearLayout l,String s){TextView t=text(s,21,ink,true);l.addView(t);gap(l,8);return t;}
 void line(LinearLayout l,String s,int size,boolean strong){TextView t=text(s,size,strong?ink:muted,strong);l.addView(t);gap(l,5);}
 void listItem(LinearLayout l,String label,String detail,Runnable click){LinearLayout c=card(l);TextView t=text(label.isEmpty()?"未命名":label,16,ink,true);t.setMaxLines(3);c.addView(t);if(!detail.isEmpty()){TextView d=text(detail,13,muted,false);d.setMaxLines(3);c.addView(d);}c.setOnClickListener(v->click.run());c.setFocusable(true);}
 void empty(LinearLayout l,String s){TextView t=text(s,14,muted,false);t.setGravity(Gravity.CENTER);t.setPadding(dp(10),dp(28),dp(10),dp(28));l.addView(t);}
 void build(){theme();root=col();root.setBackgroundColor(paper);root.setPadding(dp(14),0,dp(14),0);toolbar=row();toolbar.setMinimumHeight(dp(60));root.addView(toolbar,new LinearLayout.LayoutParams(-1,-2));ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);body=col();body.setPadding(0,dp(12),0,dp(16));scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));dock=row();dock.setPadding(dp(6),dp(6),dp(6),dp(6));dock.setBackground(bg(surface,24,true));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,0,0,dp(8));root.addView(dock,lp);setContentView(root);root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(14)+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),dp(14)+i.getSystemWindowInsetRight(),Math.max(0,i.getSystemWindowInsetBottom()));return i;});getWindow().setStatusBarColor(paper);getWindow().setNavigationBarColor(paper);getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|(Build.VERSION.SDK_INT>=26?View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0));}
 void page(String title){epoch++;body.removeAllViews();toolbar.removeAllViews();ImageView logo=new ImageView(this);logo.setImageResource(im.irin.app.R.mipmap.ic_launcher);toolbar.addView(logo,new LinearLayout.LayoutParams(dp(37),dp(37)));hgap(toolbar,10);TextView t=text(title,24,ink,true);toolbar.addView(t,new LinearLayout.LayoutParams(0,-2,1));TextView refresh=button("刷新",false,()->navigate(current));if(api.loggedIn())toolbar.addView(refresh);nav();}
 void nav(){dock.removeAllViews();if(!api.loggedIn()){dock.setVisibility(View.GONE);return;}dock.setVisibility(View.VISIBLE);String[] k={"diary","ledger","home","drive","more"},labels={"日迹","记账","⌂","云盘","更多"},icons={"▤","▱","⌂","▰","•••"};for(int i=0;i<k.length;i++){final String dest=k[i];LinearLayout b=col();b.setGravity(Gravity.CENTER);b.setPadding(dp(3),dp(4),dp(3),dp(5));boolean active=current.equals(dest)||dest.equals("more")&&!Arrays.asList(k).contains(current);tap(b,active?soft:surface,18,false);TextView mark=text(icons[i],dest.equals("home")?28:20,active?accent:muted,true);mark.setGravity(Gravity.CENTER);b.addView(mark);if(!dest.equals("home")){TextView label=text(labels[i],11,active?ink:muted,active);label.setGravity(Gravity.CENTER);b.addView(label);}b.setContentDescription(dest.equals("home")?"首页":labels[i]);b.setOnClickListener(v->{if(dest.equals("more"))more();else navigate(dest);});dock.addView(b,new LinearLayout.LayoutParams(0,dp(52),1));}}
 void more(){ArrayList<String> labels=new ArrayList<>(Arrays.asList(TITLES));labels.add("退出登录");new AlertDialog.Builder(this).setTitle("应用").setItems(labels.toArray(new String[0]),(d,n)->{if(n==KEYS.length)confirm("退出登录？",()->run(()->{api.logout();return true;},x->loginPage()));else navigate(KEYS[n]);}).show();}
 void navigate(String key){if(!api.loggedIn()){loginPage();return;}if("share".equals(key)){sharePage();return;}current=key;int index=Arrays.asList(KEYS).indexOf(key);page(index<0?"Apps":TITLES[index]);if(index<0){home();return;}modules.show(key);}
 void home(){for(int i=0;i<KEYS.length;i+=2){LinearLayout r=row();for(int j=i;j<Math.min(i+2,KEYS.length);j++){final String key=KEYS[j];LinearLayout tile=col();tile.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);tile.setPadding(dp(18),dp(16),dp(18),dp(16));tap(tile,surface,19,true);TextView icon=text(MARKS[j],26,accent,true);tile.addView(icon);gap(tile,9);tile.addView(text(TITLES[j],19,ink,true));tile.setMinimumHeight(dp(116));tile.setOnClickListener(v->navigate(key));tile.setFocusable(true);weight(r,tile);if(j==i)hgap(r,10);}body.addView(r);gap(body,10);}if(!inbox.items().isEmpty())action(body,"继续上传 "+inbox.items().size()+" 个文件",true,this::sharePage);}
 private java.util.concurrent.atomic.AtomicBoolean deviceCancel;
 private AlertDialog deviceDialog;
 private boolean loginStarting;
 void openBrowser(String url){Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse(url));startActivity(i);}
 void loginPage(){current="home";page("Irin");LinearLayout c=card(body);gap(c,15);heading(c,"登录工作台");line(c,"使用现有 Cloudflare Access 账号授权。",15,false);gap(c,12);action(c,"验证码登录",true,this::deviceLogin);action(c,"使用浏览器登录",false,()->{if(loginStarting||deviceDialog!=null)return;loginStarting=true;run(api::authorize,url->{loginStarting=false;openBrowser(url);toast("完成浏览器授权后将返回 Irin");},()->loginStarting=false);});if(!inbox.items().isEmpty())line(c,"待上传文件已保留在本机，登录后可选择云盘目录。",13,false);}
 void deviceLogin(){
  if(loginStarting||deviceDialog!=null)return;loginStarting=true;
  run(api::beginDevice,d->{
   loginStarting=false;java.util.concurrent.atomic.AtomicBoolean cancel=new java.util.concurrent.atomic.AtomicBoolean(false);deviceCancel=cancel;
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("在浏览器中授权").setMessage("请确认浏览器显示的验证码与下方一致：\n\n"+d.userCode+"\n\n授权成功后返回 Irin。").setPositiveButton("打开授权网页",null).setNegativeButton("取消",(x,n)->cancel.set(true)).create();
   deviceDialog=dialog;dialog.setOnCancelListener(x->cancel.set(true));dialog.setOnDismissListener(x->{cancel.set(true);if(deviceDialog==dialog){deviceDialog=null;deviceCancel=null;}});dialog.show();
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{openBrowser(d.verification);}catch(Exception e){alert("无法打开浏览器",message(e));}});
   pool.execute(()->{try{
    boolean ok=api.pollDevice(d,cancel);
    handler.post(()->{if(isDestroyed()||cancel.get()||deviceDialog!=dialog)return;dialog.dismiss();if(ok){toast("登录成功");if(!inbox.items().isEmpty())sharePage();else navigate("home");}});
   }catch(Exception e){handler.post(()->{if(isDestroyed()||cancel.get()||deviceDialog!=dialog)return;dialog.dismiss();alert("登录未完成",message(e));});}});
  },()->loginStarting=false);
 }
 @Override protected void onDestroy(){if(deviceCancel!=null)deviceCancel.set(true);pool.shutdownNow();super.onDestroy();}
 void handle(Intent intent){if(intent==null)return;String action=intent.getAction();Uri u=intent.getData();if(Intent.ACTION_VIEW.equals(action)&&u!=null&&u.toString().startsWith(Api.CALLBACK+"?")){if(deviceDialog!=null)deviceDialog.dismiss();setIntent(new Intent(this,MainActivity.class));run(()->{api.finish(u);return api.get("/session");},d->{toast("登录成功");if(!inbox.items().isEmpty())sharePage();else navigate("home");});return;}
  if(Intent.ACTION_SEND.equals(action)||Intent.ACTION_SEND_MULTIPLE.equals(action)){ArrayList<Uri> all=new ArrayList<>();if(Intent.ACTION_SEND_MULTIPLE.equals(action)){ArrayList<Uri> many=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(many!=null)all.addAll(many);}else{Uri one=intent.getParcelableExtra(Intent.EXTRA_STREAM);if(one!=null)all.add(one);}ClipData clip=intent.getClipData();if(clip!=null)for(int j=0;j<clip.getItemCount();j++){Uri uri=clip.getItemAt(j).getUri();if(uri!=null&&!all.contains(uri))all.add(uri);}String t=intent.getStringExtra(Intent.EXTRA_TEXT);setIntent(new Intent(this,MainActivity.class));stage(all,t);}
 }
 void stage(List<Uri> uris,String txt){if(staging||uploading){toast("请先完成当前上传");return;}if(uris.isEmpty()&&(txt==null||txt.isEmpty())){toast("未收到可上传文件");return;}staging=true;sharePage();run(()->{ArrayList<String> errors=new ArrayList<>();if(uris.isEmpty()){try{inbox.stageText(txt,this::progress);}catch(Exception e){errors.add(message(e));}}else for(Uri u:uris){try{inbox.stage(u,this::progress);}catch(Exception e){errors.add(message(e));}}return errors;},errors->{staging=false;sharePage();if(!errors.isEmpty())alert("部分文件未读取",String.join("\n",errors));},()->{staging=false;sharePage();});}
 void progress(String label,long n,long total){long now=SystemClock.elapsedRealtime();if(n!=total&&now-lastProgress<150)return;lastProgress=now;final int pct=total>0?(int)Math.min(100,n*100.0/total):0;handler.post(()->{if(status!=null&&status.isAttachedToWindow())status.setText(label+"  "+(total>0?pct+"%":bytes(n)));});}
 void sharePage(){current="share";page("上传到云盘");status=text(staging?"正在读取文件…":uploading?"正在上传…":"选择保存位置",15,accent,true);body.addView(status);gap(body,12);List<Inbox.Item> items=inbox.items();if(items.isEmpty()&&!staging){empty(body,"暂无待上传文件");action(body,"选择文件",true,()->pick("*/*",true,u->stage(u,null)));return;}for(Inbox.Item i:items){LinearLayout c=card(body);line(c,i.name,15,true);line(c,bytes(i.size),13,false);if(!staging&&!uploading)action(c,"从队列移除",false,()->confirm("移除本机待上传文件？",()->{inbox.remove(i);sharePage();}));}if(staging||uploading)return;if(!api.loggedIn()){action(body,"登录后继续",true,this::loginPage);return;}action(body,"选择云盘文件夹",true,()->chooseFolder(null,"云盘根目录",this::confirmUpload));action(body,"上传到根目录",false,()->confirmUpload(null,"云盘根目录"));action(body,"继续添加文件",false,()->pick("*/*",true,u->stage(u,null)));}
 void chooseFolder(String parent,String name,java.util.function.BiConsumer<String,String> selected){run(()->api.get("/drive/list?sort=name"+(parent==null?"":"&parent="+Api.path(parent))),d->{ArrayList<String> labels=new ArrayList<>(),ids=new ArrayList<>();labels.add("保存到 "+name);ids.add(parent);JSONArray items=Api.array(d,"items");for(int i=0;i<items.length();i++){JSONObject n=items.optJSONObject(i);if(n!=null&&"folder".equals(Api.str(n,"kind"))){labels.add("文件夹 · "+Api.str(n,"name"));ids.add(Api.str(n,"id"));}}new AlertDialog.Builder(this).setTitle("选择保存位置").setItems(labels.toArray(new String[0]),(dialog,n)->{if(n==0)selected.accept(parent,name);else chooseFolder(ids.get(n),labels.get(n).substring(6),selected);}).setNegativeButton("取消",null).show();});}
 void confirmUpload(String parent,String name){confirm("将 "+inbox.items().size()+" 个文件上传到 "+name+"？",()->doUpload(parent));}
 void doUpload(String parent){if(uploading)return;uploading=true;sharePage();List<Inbox.Item> items=inbox.items();run(()->{int done=0;for(Inbox.Item i:items){Inbox.upload(api,i,parent,this::progress);inbox.remove(i);done++;}return done;},count->{uploading=false;toast("已上传 "+count+" 个文件");modules.folder=parent;modules.driveView="files";navigate("drive");},()->{uploading=false;sharePage();});}
 void pick(String mime,boolean multi,java.util.function.Consumer<List<Uri>> on){picker=on;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType(mime);i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multi);startActivityForResult(i,41);}
 void saveFile(String name,String mime,String apiPath){saver=u->run(()->{try(OutputStream out=getContentResolver().openOutputStream(u,"w")){if(out==null)throw new IOException("无法写入文件");api.download(apiPath,out);}return true;},x->toast("已保存文件"));Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(mime);i.putExtra(Intent.EXTRA_TITLE,Inbox.safeName(name));startActivityForResult(i,42);}
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null)return;if(request==41&&picker!=null){ArrayList<Uri> list=new ArrayList<>();if(data.getData()!=null)list.add(data.getData());if(data.getClipData()!=null)for(int j=0;j<data.getClipData().getItemCount();j++){Uri u=data.getClipData().getItemAt(j).getUri();if(!list.contains(u))list.add(u);}java.util.function.Consumer<List<Uri>> c=picker;picker=null;c.accept(list);}if(request==42&&saver!=null&&data.getData()!=null){java.util.function.Consumer<Uri> c=saver;saver=null;c.accept(data.getData());}}
 <T>void run(Work<T> w,Success<T> s){run(w,s,()->{});}
 <T>void run(Work<T> w,Success<T> s,Runnable failed){pool.execute(()->{try{T v=w.run();handler.post(()->{if(isFinishing()||isDestroyed())return;try{s.accept(v);}catch(Exception e){failed.run();alert("操作失败",message(e));}});}catch(Exception e){handler.post(()->{if(isFinishing()||isDestroyed())return;failed.run();if(e instanceof Api.Failure&&((Api.Failure)e).status==401){api.clear();alert("需要重新登录","会话已过期，请重新登录");loginPage();}else alert("操作失败",message(e));});}});}
 <T>void load(Work<T> w,Success<T> s){int gen=epoch;TextView loading=text("正在加载…",14,muted,false);body.addView(loading);pool.execute(()->{try{T value=w.run();handler.post(()->{if(isDestroyed()||gen!=epoch)return;body.removeView(loading);try{s.accept(value);}catch(Exception e){alert("显示失败",message(e));}});}catch(Exception e){handler.post(()->{if(isDestroyed()||gen!=epoch)return;body.removeView(loading);if(e instanceof Api.Failure&&((Api.Failure)e).status==401){api.clear();loginPage();}else{line(body,message(e),14,false);action(body,"重试",false,()->navigate(current));}});}});}
 static String message(Exception e){String m=e.getMessage();return m==null||m.isEmpty()?"暂时无法完成，请重试":m.length()>220?m.substring(0,220):m;}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
 void alert(String title,String s){new AlertDialog.Builder(this).setTitle(title).setMessage(s).setPositiveButton("好",null).show();}
 void confirm(String msg,Runnable r){new AlertDialog.Builder(this).setTitle(msg).setNegativeButton("取消",null).setPositiveButton("确认",(d,n)->r.run()).show();}
 void copy(String s){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Irin",s));toast("已复制");}
 void shareText(String s){Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");i.putExtra(Intent.EXTRA_TEXT,s);startActivity(Intent.createChooser(i,"分享"));}
 static String today(){return new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date());}
 static String bytes(long n){if(n<1024)return n+" B";if(n<1024*1024)return String.format(Locale.US,"%.1f KB",n/1024.0);if(n<1024L*1024*1024)return String.format(Locale.US,"%.1f MB",n/(1024.0*1024));return String.format(Locale.US,"%.2f GB",n/(1024.0*1024*1024));}
 static String date(long n){return n<=0?"":new SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US).format(new Date(n));}
 class Form{
  final LinearLayout content=col();final ScrollView scroll=new ScrollView(MainActivity.this);
  Form(){scroll.setBackgroundColor(paper);content.setPadding(dp(20),dp(6),dp(20),dp(8));scroll.addView(content);}
  EditText field(String label,String value,boolean multi){line(content,label,13,true);EditText e=new EditText(MainActivity.this);e.setText(value);e.setTextSize(15);e.setTextColor(ink);e.setHintTextColor(muted);e.setPadding(dp(12),dp(12),dp(12),dp(12));e.setBackground(bg(surface,12,true));e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|(multi?android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE:0));if(multi){e.setMinLines(4);e.setGravity(Gravity.TOP);}else e.setSingleLine(true);content.addView(e,new LinearLayout.LayoutParams(-1,-2));gap(content,12);return e;}
  Spinner select(String label,String[] choices,int index){line(content,label,13,true);Spinner s=new Spinner(MainActivity.this);ArrayAdapter<String> adapter=new ArrayAdapter<>(MainActivity.this,android.R.layout.simple_spinner_dropdown_item,choices);s.setAdapter(adapter);s.setSelection(Math.max(0,Math.min(index,choices.length-1)));s.setMinimumHeight(dp(48));content.addView(s);gap(content,8);return s;}
  CheckBox check(String label,boolean v){CheckBox c=new CheckBox(MainActivity.this);c.setText(label);c.setTextColor(ink);c.setChecked(v);content.addView(c);gap(content,6);return c;}
  void show(String title,String positive,Work<JSONObject> payload,java.util.function.Consumer<JSONObject> on){AlertDialog d=new AlertDialog.Builder(MainActivity.this).setTitle(title).setView(scroll).setNegativeButton("取消",null).setPositiveButton(positive,null).create();d.setOnShowListener(x->{d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{JSONObject b=payload.run();d.dismiss();on.accept(b);}catch(Exception e){toast(message(e));}});});d.show();}
 }
}
