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
 static final int[] icons={R.drawable.ir_0,R.drawable.ir_1,R.drawable.ir_2,R.drawable.ir_3,R.drawable.ir_4,R.drawable.ir_5,R.drawable.ir_6,R.drawable.ir_7,R.drawable.ir_8,R.drawable.ir_9,R.drawable.ir_10,R.drawable.ir_11,R.drawable.ir_12,R.drawable.ir_13};
 Api api;Inbox inbox;Modules modules;LinearLayout root,body,toolbar,dock;TextView status;
 final ExecutorService pool=Executors.newFixedThreadPool(3); final Handler handler=new Handler(Looper.getMainLooper());
 int paper,surface,ink,muted,border,accent,soft;boolean dark;String current="home";volatile int epoch=0;boolean staging,uploading;
 private volatile long lastProgress; private java.util.function.Consumer<List<Uri>> picker;private java.util.function.Consumer<Uri> saver;
 interface Work<T>{T run()throws Exception;}
 interface Success<T>{void accept(T result)throws Exception;}
 @Override public void onCreate(Bundle b){super.onCreate(b);NativeRuntime.verify();api=new Api(this);inbox=new Inbox(this);modules=new Modules(this);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);build();handle(getIntent());if(!api.loggedIn())loginPage();else if(!inbox.items().isEmpty())sharePage();else navigate("home");}
 @Override public void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handle(i);}
 @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);build();if(staging||uploading)sharePage();else if(api.loggedIn())navigate(current);else loginPage();}
 @Override public void onBackPressed(){if(detail){navigate(current);return;}if("drive".equals(current)&&modules.driveBack())return;if(!"home".equals(current)&&api.loggedIn()){navigate("home");return;}super.onBackPressed();}
 Typeface song;
 NoteEditor notebook;
 static final int RADIUS=18;
 void theme(){song=getResources().getFont(R.font.irin_song);dark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;paper=Color.parseColor(dark?"#101916":"#F2F5F4");surface=Color.parseColor(dark?"#1B2824":"#FFFFFF");ink=Color.parseColor(dark?"#E8E8DE":"#132D26");muted=Color.parseColor(dark?"#BFCEC7":"#485F56");border=Color.parseColor(dark?"#39443B":"#DBDFD6");accent=Color.parseColor(dark?"#BBD0B4":"#116753");soft=Color.parseColor(dark?"#314338":"#E1EFEB");}
 int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
 GradientDrawable bg(int color,int radius,boolean stroke){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius<=6?radius:radius>=28?40:RADIUS));if(stroke)b.setStroke(dp(1),border);return b;}
 void enter(View v){Motion.reveal(v,dp(9),.76f);}
 void tap(View v,int c,int radius,boolean stroke){
  android.animation.StateListAnimator states=new android.animation.StateListAnimator();
  for(boolean down:new boolean[]{true,false}){
   float k=down?.98f:1f;
   var anim=android.animation.ObjectAnimator.ofPropertyValuesHolder(v,android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X,k),android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y,k));
   anim.setInterpolator(down?Motion.EXIT:Motion.EASE);anim.setDuration(down?80:210);states.addState(down?new int[]{android.R.attr.state_pressed}:new int[0],anim);
  }
  v.setStateListAnimator(states);v.setBackground(new RippleDrawable(ColorStateList.valueOf(dark?0x33FFFFFF:0x22365D48),bg(c,radius,stroke),null));}
 LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
 LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setBaselineAligned(false);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
 TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size==12?13:size);t.setTextColor(color);t.setTypeface(Typeface.create(song,bold?680:485,false));t.setLineSpacing(dp(2),1.04f);t.setIncludeFontPadding(false);return t;}
 void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
 void hgap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(dp(n),1));}
 void weight(LinearLayout row,View v){row.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
 TextView button(String title,boolean primary,Runnable click){TextView t=text(title,14,primary?(dark?paper:Color.WHITE):ink,true);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(48));t.setPadding(dp(7),dp(5),dp(7),dp(5));tap(t,primary?accent:surface,15,false);t.setTextColor(primary?(dark?paper:Color.WHITE):accent);t.setOnClickListener(v->click.run());t.setFocusable(true);return t;}
 void action(LinearLayout l,String title,boolean primary,Runnable click){l.addView(button(title,primary,click),new LinearLayout.LayoutParams(-1,-2));gap(l,8);}
 void actions(LinearLayout l,String a,Runnable ra,String b,Runnable rb){LinearLayout r=row();weight(r,button(a,l!=body||l.getChildCount()==0,ra));hgap(r,8);weight(r,button(b,false,rb));l.addView(r);gap(l,9);}
 LinearLayout card(LinearLayout l){LinearLayout c=col();c.setPadding(dp(14),dp(12),dp(14),dp(12));tap(c,surface,20,false);c.setElevation(0);l.addView(c,new LinearLayout.LayoutParams(-1,-2));gap(l,10);return c;}
 TextView heading(LinearLayout l,String s){TextView t=text(s,21,ink,true);l.addView(t);gap(l,8);return t;}
 void line(LinearLayout l,String s,int size,boolean strong){if(s==null||s.trim().isEmpty())return;TextView t=text(s,size,strong?ink:muted,strong);l.addView(t);gap(l,5);}
 boolean detail;
 int section(){return Math.max(0,Arrays.asList(KEYS).indexOf(current));}
 ImageView glyph(int id,int color,int size){
  ImageView v=new ImageView(this);v.setImageResource(icons[id]);v.setColorFilter(color);
  v.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));return v;
 }
 ImageView tool(int id,String name,Runnable task){
  ImageView v=glyph(id,ink,46);v.setPadding(dp(11),dp(11),dp(11),dp(11));tap(v,Color.TRANSPARENT,23,false);
  v.setContentDescription(name);v.setOnClickListener(x->task.run());return v;
 }
 void listItem(LinearLayout l,String label,String detailText,Runnable click){
  LinearLayout c=card(l),r=row(),copy=col();c.addView(r);
  ImageView icon=glyph(section(),accent,40);icon.setPadding(dp(9),dp(9),dp(9),dp(9));icon.setBackground(bg(soft,14,false));
  r.addView(icon);hgap(r,12);weight(r,copy);
  TextView title=text(label.isEmpty()?"未命名":label,16,ink,true);title.setMaxLines(3);title.setEllipsize(android.text.TextUtils.TruncateAt.END);copy.addView(title);
  if(!detailText.trim().isEmpty()){gap(copy,4);TextView desc=text(detailText,13,muted,false);desc.setMaxLines(3);desc.setEllipsize(android.text.TextUtils.TruncateAt.END);copy.addView(desc);}
  hgap(r,6);r.addView(glyph(10,muted,17));c.setOnClickListener(v->click.run());c.setFocusable(true);
 }
 void empty(LinearLayout l,String s){TextView t=text(s,14,muted,false);t.setGravity(Gravity.CENTER);t.setPadding(dp(10),dp(28),dp(10),dp(28));l.addView(t);}
 androidx.swiperefreshlayout.widget.SwipeRefreshLayout swipe;
 int requests;
 LinearLayout previous;
 boolean pullFailed;
 void pull(){
  if(!api.loggedIn()){swipe.setRefreshing(false);loginPage();return;}
  if(previous!=null||detail||"home".equals(current)||"share".equals(current)){swipe.setRefreshing(false);return;}
  if(feed!=null){feed.reload();return;}
  api.invalidate();epoch++;requests=0;pullFailed=false;
  previous=body;body=col();body.setPadding(0,dp(12),0,previous.getPaddingBottom());
  modules.show(current);
  if(requests==0)finishPull();
 }
 void finishPull(){
  if(previous!=null){
   if(pullFailed){body=previous;toast("刷新失败，已保留原内容");}
   else{pages.removeAllViews();pages.addView(body);pages.scrollTo(0,0);Motion.reveal(body,0,.84f);}
   previous=null;
  }
  if(swipe.isRefreshing())swipe.setRefreshing(false);
 }
 FrameLayout contentFrame;DiaryFeed feed;DiaryFeed.Snapshot diaryState;boolean returningDiary;
 ScrollView pages;LinearLayout dashboard;
 void build(){if(feed!=null)diaryState=feed.snapshot();feed=null;theme();root=col();root.setBackgroundColor(paper);root.setPadding(dp(14),0,dp(14),0);toolbar=row();toolbar.setMinimumHeight(dp(54));ScrollView scroll=new ScrollView(this);pages=scroll;scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(false);body=col();body.setPadding(0,dp(12),0,dp(16));scroll.addView(body);FrameLayout viewport=new FrameLayout(this);
  root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
  swipe=new androidx.swiperefreshlayout.widget.SwipeRefreshLayout(this);
  swipe.setColorSchemeColors(accent);swipe.setProgressBackgroundColorSchemeColor(surface);
  swipe.setDistanceToTriggerSync(dp(66));swipe.setOnRefreshListener(this::pull);
  scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);contentFrame=new FrameLayout(this);contentFrame.addView(scroll,-1,-1);swipe.addView(contentFrame,-1,-1);
  swipe.setOnChildScrollUpCallback((outer,child)->feed!=null?feed.list.canScrollVertically(-1):pages.canScrollVertically(-1));
  viewport.addView(swipe,-1,-1);
  pages.setClipToPadding(false);pages.setPadding(0,dp(70),0,0);
  swipe.setProgressViewOffset(false,dp(16),dp(86));
  dashboard=col();dashboard.setVisibility(View.GONE);
  FrameLayout.LayoutParams homeSpace=new FrameLayout.LayoutParams(-1,-1);homeSpace.bottomMargin=dp(84);homeSpace.topMargin=dp(70);viewport.addView(dashboard,homeSpace);
  GradientDrawable topGlass=bg((surface&0xffffff)|0xf6000000,40,false);
  topGlass.setStroke(Math.max(1,dp(.65f)),dark?0x44ffffff:0x20172e27);
  toolbar.setBackground(topGlass);toolbar.setClickable(true);toolbar.setPadding(dp(7),dp(4),dp(7),dp(4));
  FrameLayout.LayoutParams topParams=new FrameLayout.LayoutParams(-1,dp(56),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
  topParams.setMargins(dp(6),dp(8),dp(6),0);viewport.addView(toolbar,topParams);
  dock=row();dock.setPadding(dp(5),dp(5),dp(5),dp(5));
  GradientDrawable capsule=bg((surface&0xffffff)|0xf6000000,40,false);
  capsule.setStroke(Math.max(1,dp(.65f)),dark?0x44ffffff:0x20172e27);
  dock.setBackground(capsule);dock.setElevation(0);dock.setOutlineProvider(null);dock.setClickable(true);
  FrameLayout.LayoutParams floating=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
  floating.setMargins(dp(6),0,dp(6),dp(14));viewport.addView(dock,floating);
  viewport.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
   if(v!=viewport||dock.getParent()!=v)return;
   int reserve=dock.getVisibility()==View.VISIBLE?dock.getHeight()+dp(22):0;
   if(body.getPaddingBottom()!=reserve+dp(8))body.setPadding(0,dp(12),0,reserve+dp(8));
   if(homeSpace.bottomMargin!=reserve){homeSpace.bottomMargin=reserve;dashboard.setLayoutParams(homeSpace);
    if(dashboard.getVisibility()==View.VISIBLE)dashboard.post(()->{if(dashboard.getParent()==v&&dashboard.getVisibility()==View.VISIBLE)drawHome(dashboard);});}
   int width=Math.min(dp(480),Math.max(1,r-l-dp(12)));if(floating.width!=width){topParams.width=width;toolbar.setLayoutParams(topParams);floating.width=width;dock.setLayoutParams(floating);}
  });
  setContentView(root);root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(16)+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),dp(16)+i.getSystemWindowInsetRight(),Math.max(0,i.getSystemWindowInsetBottom()));return i;});getWindow().setStatusBarColor(paper);getWindow().setNavigationBarColor(paper);getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|(Build.VERSION.SDK_INT>=26?View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0));}
 void page(String title){
  if(feed!=null){diaryState=feed.snapshot();contentFrame.removeView(feed.list);feed=null;}
  pages.setVisibility(View.VISIBLE);
  if(previous!=null){body=previous;previous=null;}
  requests=0;if(swipe.isRefreshing())swipe.setRefreshing(false);
  dashboard.setVisibility(View.GONE);swipe.setVisibility(View.VISIBLE);epoch++;body.removeAllViews();toolbar.removeAllViews();pages.scrollTo(0,0);
  boolean home=current.equals("home");detail=!home&&!"share".equals(current)&&!title.equals(TITLES[section()]);
  if(home){ImageView logo=new ImageView(this);logo.setImageResource(R.mipmap.ic_launcher);hgap(toolbar,3);logo.setBackground(bg(accent,28,false));logo.setClipToOutline(true);toolbar.addView(logo,dp(36),dp(36));}
  else if(detail||"share".equals(current))toolbar.addView(tool(11,"返回",this::onBackPressed));
  else{hgap(toolbar,10);toolbar.addView(glyph(section(),accent,24));}
  hgap(toolbar,detail?2:10);TextView t=text(title,home?26:21,ink,true);t.setMaxLines(1);t.setAutoSizeTextTypeUniformWithConfiguration(13,home?26:21,1,android.util.TypedValue.COMPLEX_UNIT_SP);t.setEllipsize(android.text.TextUtils.TruncateAt.END);weight(toolbar,t);
  if(home&&api.loggedIn())toolbar.addView(tool(13,"快速新建",this::quick));
  swipe.setEnabled(api.loggedIn()&&!home&&!detail);
  nav();if(!home)enter(body);
 }
 void quick(){
  sheet("快速新建",new String[]{"写日记","记一笔","添加倒数日","写笔记","上传到云盘"},i->{
   int k=new int[]{0,1,3,4,5}[i];navigate(KEYS[k]);
   switch(i){case 0:modules.diaryEdit(null);break;case 1:modules.txEdit(null,null);break;case 2:modules.eventEdit(null);break;case 3:modules.noteEdit(null);break;case 4:pick("*/*",true,u->stage(u,null));}
  });
 }
 String lastDock="";LinearLayout builtDock;void nav(){if(builtDock==dock&&lastDock.equals(current)&&api.loggedIn()&&dock.getVisibility()==View.VISIBLE)return;builtDock=dock;lastDock=current;
  dock.removeAllViews();dock.setVisibility(api.loggedIn()?View.VISIBLE:View.GONE);if(!api.loggedIn())return;
  String[] keys={"diary","ledger","home","drive","more"},labels={"日迹","记账","首页","云盘","更多"};int[] ids={0,1,8,5,9};
  for(int i=0;i<5;i++){
   String dest=keys[i];boolean home=i==2,active=current.equals(dest)||i==4&&!Arrays.asList(keys).contains(current);
   LinearLayout b=col();b.setGravity(Gravity.CENTER);int color=active?accent:muted;
   tap(b,active&&!home?soft:Color.TRANSPARENT,28,false);ImageView mark=glyph(ids[i],home?(dark?paper:Color.WHITE):color,home?48:22);if(home){mark.setPadding(dp(10),dp(10),dp(10),dp(10));mark.setBackground(bg(accent,28,false));}b.addView(mark);
   if(!home){gap(b,2);TextView caption=text(labels[i],12,color,active);caption.setGravity(Gravity.CENTER);caption.setSingleLine();b.addView(caption,-1,-2);}
   b.setSelected(active);b.setContentDescription(labels[i]);b.setOnClickListener(v->{if(dest.equals("more"))more();else if(!dest.equals(current)||detail)navigate(dest);else if(feed!=null)feed.list.setSelection(0);else pages.smoothScrollTo(0,0);});
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),0,dp(2),0);b.setMinimumHeight(dp(52));dock.addView(b,lp);if(active)Motion.reveal(mark,dp(3),.65f);
  }
 }
 void styleSheet(Dialog dialog){
  Window w=dialog.getWindow();w.setWindowAnimations(R.style.IrinSheetMotion);w.setGravity(Gravity.BOTTOM);w.setBackgroundDrawable(bg(paper,26,false));
  w.setLayout(Math.min(dp(560),getResources().getDisplayMetrics().widthPixels-dp(16)),-2);
  WindowManager.LayoutParams lp=w.getAttributes();lp.y=dp(8);lp.dimAmount=.32f;w.setAttributes(lp);
 }
 void sheet(String title,String[] names,java.util.function.IntConsumer onPick){
  Dialog dialog=new Dialog(this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);LinearLayout l=col();sc.addView(l);l.setPadding(dp(16),dp(20),dp(16),dp(12));heading(l,title);
  for(int i=0;i<names.length;i++){int n=i;TextView v=button(names[i],false,()->{dialog.dismiss();onPick.accept(n);});v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);tap(v,surface,15,false);v.setTextSize(16);v.setMinHeight(dp(50));if(names[i].contains("删除")||names[i].contains("退出"))v.setTextColor(dark?0xffffa899:0xffa63426);l.addView(v,-1,-2);gap(l,5);}
  dialog.setContentView(sc);dialog.setCanceledOnTouchOutside(true);dialog.show();styleSheet(dialog);Motion.reveal(l,dp(14),.68f);
 }
 void more(){sheet("更多",new String[]{"番茄钟","倒数日","记事本","图床","订阅管理","检查更新  ·  "+BuildConfig.VERSION_NAME,"图片缓存","退出登录"},n->{if(n==5)updates.check();else if(n==6)modules.cacheInfo();else if(n==7)confirm("退出登录？",()->run(()->{api.logout();return true;},x->loginPage()));else navigate(KEYS[new int[]{2,3,4,6,7}[n]]);});}
 LinearLayout banner(String title,String sub){
  LinearLayout box=col();box.setPadding(dp(18),dp(14),dp(18),dp(14));GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff183c34,0xff376350});g.setCornerRadius(dp(RADIUS));box.setBackground(g);
  box.addView(text(title,14,0xffe1f3eb,false));gap(box,5);TextView big=text(sub,30,Color.WHITE,true);big.setTypeface(song,Typeface.BOLD);box.addView(big);return box;
 }

 void navigate(String key){if(!api.loggedIn()){loginPage();return;}if("share".equals(key)){sharePage();return;}returningDiary=detail&&current.equals("diary")&&key.equals("diary");current=key;int index=Arrays.asList(KEYS).indexOf(key);page(index<0?"Apps":TITLES[index]);if(index<0){home();return;}modules.show(key);}
 final Updates updates=new Updates(this);
 void home(){
  swipe.setVisibility(View.GONE);dashboard.setVisibility(View.VISIBLE);dashboard.removeAllViews();
  LinearLayout area=dashboard;
  area.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
   public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
    if(area!=dashboard||!current.equals("home")||area.getVisibility()!=View.VISIBLE){area.removeOnLayoutChangeListener(this);return;}
    if(b>t&&r>l){area.removeOnLayoutChangeListener(this);area.post(()->{if(area==dashboard&&area.getVisibility()==View.VISIBLE)drawHome(area);enter(area);});}
   }
  });area.requestLayout();
 }
 void drawHome(LinearLayout area){
  int w=area.getWidth(),h=area.getHeight();if(w<=0||h<=0)return;
  area.removeAllViews();int cols=w>dp(590)||w>h?4:2,rows=8/cols;
  int space=Math.min(dp(12),h/45);area.setPadding(0,space,0,space);
  if(!inbox.items().isEmpty())action(area,"继续上传 "+inbox.items().size()+" 个文件",true,this::sharePage);
  int usable=h-(!inbox.items().isEmpty()?dp(58):0);
  if(usable>dp(430)){
   LinearLayout strip=col();strip.setPadding(dp(18),dp(13),dp(18),dp(14));
   GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff103d37,0xff24655b});g.setCornerRadius(dp(RADIUS));strip.setBackground(g);
   Calendar day=Calendar.getInstance();int today=(day.get(Calendar.DAY_OF_WEEK)+5)%7;
   TextView date=text(new SimpleDateFormat("M 月 d 日   EEEE",Locale.CHINA).format(day.getTime()),19,Color.WHITE,true);strip.addView(date,-1,-2);
   day.add(Calendar.DATE,-today);gap(strip,9);LinearLayout week=row();strip.addView(week,-1,-2);
   for(int n=0;n<7;n++){TextView cell=text(String.valueOf(day.get(Calendar.DAY_OF_MONTH)),14,n==today?0xff104537:0xffe1f4ec,n==today);cell.setGravity(Gravity.CENTER);cell.setMinHeight(dp(34));if(n==today)cell.setBackground(bg(0xffc7f2ce,18,false));weight(week,cell);day.add(Calendar.DATE,1);}
   area.addView(strip,-1,-2);gap(area,12);
  }
  int[] colors={0xff137360,0xff345fb1,0xffbc5137,0xff7954ae,0xff956022,0xff0f7383,0xff4764ad,0xffac4268};
  for(int i=0;i<8;i+=cols){
   LinearLayout line=row();if(i>0)area.addView(new Space(this),1,space);
   area.addView(line,new LinearLayout.LayoutParams(-1,0,1));
   for(int j=i;j<i+cols;j++){
    String key=KEYS[j];boolean stacked=usable>dp(620)&&cols==2;
    LinearLayout tile=stacked?col():row();tile.setGravity(Gravity.CENTER);tile.setPadding(dp(4),0,dp(4),0);
    tap(tile,surface,20,false);int size=stacked?48:34;
    if(w/cols>=dp(134)&&usable>dp(145)){
     int tone=dark?Color.rgb(120+Color.red(colors[j])/2,120+Color.green(colors[j])/2,120+Color.blue(colors[j])/2):colors[j];
     ImageView ic=glyph(j,tone,size);int inset=dp(stacked?9:6);ic.setPadding(inset,inset,inset,inset);ic.setBackground(bg((tone&0xffffff)|0x18000000,stacked?16:12,false));tile.addView(ic);
     if(stacked)gap(tile,7);else hgap(tile,8);
    }
    TextView name=text(TITLES[j],17,ink,true);name.setMaxLines(1);name.setGravity(Gravity.CENTER);name.setAutoSizeTextTypeUniformWithConfiguration(11,17,1,android.util.TypedValue.COMPLEX_UNIT_SP);
    tile.addView(name,-2,-2);tile.setOnClickListener(v->navigate(key));tile.setFocusable(true);
    if(j>i)line.addView(new Space(this),space,1);line.addView(tile,new LinearLayout.LayoutParams(0,-1,1));
   }
  }
 }
 private java.util.concurrent.atomic.AtomicBoolean loginCancel;
 private Dialog loginDialog;
 private boolean loginStarting;
 BrowserPane browser;
 Dialog browserWindow(String url){
  if(!url.startsWith("https://"))throw new IllegalArgumentException("仅允许 HTTPS");
  Dialog window=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
  LinearLayout wrap=col();wrap.setBackgroundColor(paper);
  wrap.setOnApplyWindowInsetsListener((v,in)->{var b=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);return in;});
  BrowserPane pane=new BrowserPane(this,true);browser=pane;
  LinearLayout r=row();weight(r,button("返回",false,()->{if(!pane.back())window.dismiss();}));
  weight(r,button("关闭",false,window::dismiss));wrap.addView(r);wrap.addView(pane,new LinearLayout.LayoutParams(-1,0,1));
  window.setContentView(wrap);window.setOnKeyListener((d,key,e)->key==KeyEvent.KEYCODE_BACK&&e.getAction()==KeyEvent.ACTION_UP&&pane.back());
  window.setOnDismissListener(d->{pane.destroy();if(browser==pane)browser=null;if(window==loginDialog){loginCancel.set(true);loginDialog=null;loginCancel=null;}});
  window.show();pane.load(url);return window;
 }
 void openBrowser(String url){browserWindow(url);}
 @Override protected void onPause(){if(browser!=null)browser.active(false);super.onPause();}
 @Override protected void onResume(){super.onResume();if(browser!=null)browser.active(true);}
 DiaryEditor editor;
 @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
  super.onRequestPermissionsResult(code,permissions,results);
  if(code==73&&editor!=null){
   if(editor.granted(android.Manifest.permission.ACCESS_COARSE_LOCATION)||editor.granted(android.Manifest.permission.ACCESS_FINE_LOCATION))editor.locate();
   else editor.feedback("未授权定位，可手动填写地点");
  }
 }
 void loginPage(){diaryState=null;DriveDownloads.logout();if(notebook!=null)notebook.dialog.dismiss();modules.purge();if(editor!=null)editor.dialog.dismiss();modules.thumbs.evictAll();modules.ledgerData=new JSONObject();dashboard.removeAllViews();current="home";page("Irin");LinearLayout c=card(body);gap(c,18);ImageView brand=new ImageView(this);brand.setImageResource(R.mipmap.ic_launcher);c.addView(brand,dp(76),dp(76));gap(c,18);heading(c,"欢迎回来");line(c,"通过 Cloudflare Access 登录你的工作台",15,false);gap(c,12);EditText server=new EditText(this);server.setText(api.ORIGIN);server.setHint("https://");server.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);server.setTextColor(ink);server.setSelectAllOnFocus(true);c.addView(server,-1,-2);gap(c,10);
 action(c,"登录 Irin",true,()->{try{String origin=Api.server(server.getText().toString());if(!origin.equals(api.ORIGIN)){getSharedPreferences("irin",0).edit().putString("origin",origin).apply();api=new Api(this);modules=new Modules(this);}accessLogin();}catch(Exception e){server.setError(message(e));}});action(c,"检查更新  ·  "+BuildConfig.VERSION_NAME,false,updates::check);if(!inbox.items().isEmpty())line(c,"待上传文件已保留在本机，登录后可选择云盘目录。",13,false);}
 void accessLogin(){
  if(loginStarting||loginDialog!=null)return;loginStarting=true;
  run(api::beginAccess,d->{
   loginStarting=false;java.util.concurrent.atomic.AtomicBoolean cancel=new java.util.concurrent.atomic.AtomicBoolean(false);loginCancel=cancel;
   Dialog dialog=browserWindow(d.browserUrl);loginDialog=dialog;
   pool.execute(()->{try{
    boolean ok=api.pollAccess(d,cancel);
    handler.post(()->{if(isDestroyed()||cancel.get()||loginDialog!=dialog)return;dialog.dismiss();if(ok){toast("登录成功");if(!inbox.items().isEmpty())sharePage();else navigate("home");}});
   }catch(Exception e){handler.post(()->{if(isDestroyed()||cancel.get()||loginDialog!=dialog)return;dialog.dismiss();alert("登录未完成",message(e));});}});
  },()->loginStarting=false);
 }
 @Override protected void onStop(){if(modules.playing!=null)modules.playing.pause();super.onStop();}
 @Override protected void onDestroy(){if(modules.playing!=null)modules.playing.release();if(notebook!=null)notebook.dialog.dismiss();if(editor!=null)editor.dialog.dismiss();if(loginCancel!=null)loginCancel.set(true);modules.images.shutdownNow();pool.shutdownNow();super.onDestroy();}
 void handle(Intent intent){if(intent==null)return;String action=intent.getAction();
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
 void loadGet(String path,Success<JSONObject> render){
  JSONObject hit=api.cached(path);
  if(hit!=null){try{render.accept(hit);return;}catch(Exception e){alert("加载失败",message(e));return;}}
  LinearLayout placeholder=col();
  if(previous==null){
   body.addView(placeholder,-1,-2);
   for(int i=0;i<2;i++){
    LinearLayout box=card(placeholder);
    for(int w:new int[]{124,192}){View bar=new View(this);bar.setBackground(bg(soft,5,false));box.addView(bar,dp(w),dp(10));gap(box,6);}
   }
  }
  load(()->api.get(path),v->{body.removeView(placeholder);render.accept(v);},placeholder);
 }
 <T>void load(Work<T> w,Success<T> s){load(w,s,null);}
 <T>void load(Work<T> w,Success<T> s,View placeholder){
  int gen=epoch;requests++;
  if(requests==1&&previous==null)handler.postDelayed(()->{
   if(gen==epoch&&!isDestroyed()&&requests>0&&swipe.isEnabled()&&!swipe.isRefreshing())swipe.setRefreshing(true);
  },320);
  pool.execute(()->{
   try{T value=w.run();handler.post(()->complete(gen,s,value,null));}
   catch(Exception failure){handler.post(()->{if(gen==epoch&&placeholder!=null)body.removeView(placeholder);complete(gen,s,null,failure);});}
  });
 }
 <T>void complete(int gen,Success<T> success,T value,Exception failure){
  if(isDestroyed()||gen!=epoch)return;
  try{
   if(failure!=null)throw failure;
   success.accept(value);
  }catch(Exception e){
   if(e instanceof Api.Failure&&((Api.Failure)e).status==401){api.clear();loginPage();}
   else if(previous!=null)pullFailed=true;
   else{line(body,message(e),14,false);action(body,"重试",false,()->navigate(current));}
  }finally{if(gen==epoch&&--requests==0)finishPull();}
 }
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
  Form(){scroll.setVerticalScrollBarEnabled(false);scroll.setBackgroundColor(paper);content.setPadding(dp(20),dp(6),dp(20),dp(8));scroll.addView(content);}
  EditText field(String label,String value,boolean multi){line(content,label,13,true);EditText e=new EditText(MainActivity.this);e.setVerticalScrollBarEnabled(false);e.setHorizontalScrollBarEnabled(false);e.setText(value);e.setTextSize(16);e.setMinHeight(dp(50));e.setTextColor(ink);e.setHintTextColor(muted);e.setPadding(dp(12),dp(12),dp(12),dp(12));e.setBackground(bg(surface,14,true));e.setOnFocusChangeListener((v,focus)->{GradientDrawable g=bg(surface,14,true);if(focus)g.setStroke(dp(2),accent);v.setBackground(g);});e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|(multi?android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE:0));if(multi){e.setMinLines(4);e.setGravity(Gravity.TOP);}else e.setSingleLine(true);e.setTypeface(song);content.addView(e,new LinearLayout.LayoutParams(-1,-2));gap(content,12);return e;}
  Spinner select(String label,String[] choices,int index){line(content,label,13,true);Spinner s=new Spinner(MainActivity.this);ArrayAdapter<String> adapter=new ArrayAdapter<>(MainActivity.this,android.R.layout.simple_spinner_dropdown_item,choices);s.setAdapter(adapter);s.setSelection(Math.max(0,Math.min(index,choices.length-1)));s.setMinimumHeight(dp(48));content.addView(s);gap(content,8);return s;}
  CheckBox check(String label,boolean v){CheckBox c=new CheckBox(MainActivity.this);c.setText(label);c.setTypeface(song);c.setTextColor(ink);c.setChecked(v);content.addView(c);gap(content,6);return c;}
  void show(String title,String positive,Work<JSONObject> payload,java.util.function.Consumer<JSONObject> on){AlertDialog d=new AlertDialog.Builder(MainActivity.this).setTitle(title).setView(scroll).setNegativeButton("取消",null).setPositiveButton(positive,null).create();d.getWindow().setWindowAnimations(R.style.IrinSheetMotion);d.getWindow().setGravity(Gravity.BOTTOM);d.setOnShowListener(x->{styleSheet(d);d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{JSONObject b=payload.run();d.dismiss();on.accept(b);}catch(Exception e){toast(message(e));}});});d.show();}
 }
}
