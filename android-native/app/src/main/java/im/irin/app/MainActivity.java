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
 static final String[] KEYS={"diary","ledger","pomodoro","countdown","notes","drive","pics","subscriptions","belongings","localsend"};
 static final String[] TITLES={"日迹","记账本","番茄钟","倒数日","记事本","云盘","托管","订阅管理","归物","LocalSend"};
 static final int[] icons={R.drawable.ir_0,R.drawable.ir_1,R.drawable.ir_2,R.drawable.ir_3,R.drawable.ir_4,R.drawable.ir_5,R.drawable.ir_6,R.drawable.ir_7,R.drawable.ir_8,R.drawable.ir_9,R.drawable.ir_10,R.drawable.ir_11,R.drawable.ir_12,R.drawable.ir_13,R.drawable.ir_14,R.drawable.ir_15};
 Api api;Inbox inbox;Modules modules;LinearLayout root,body,toolbar;TextView status;
 final ExecutorService pool=Executors.newFixedThreadPool(3); final Handler handler=new Handler(Looper.getMainLooper());
 int paper,surface,ink,muted,border,accent,soft;boolean dark;String current="home";volatile int epoch=0;boolean staging,uploading;
 private volatile long lastProgress; private java.util.function.Consumer<List<Uri>> picker;java.util.function.Consumer<Uri> saver;
 interface Work<T>{T run()throws Exception;}
 interface Success<T>{void accept(T result)throws Exception;}
 @Override protected void attachBaseContext(Context base){
  int mode=base.getSharedPreferences("irin",0).getInt("mode",0);
  if(mode!=0){Configuration c=new Configuration(base.getResources().getConfiguration());c.uiMode=(c.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|(mode==2?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);base=base.createConfigurationContext(c);}
  super.attachBaseContext(base);
 }
 @Override public void onCreate(Bundle b){super.onCreate(b);NativeRuntime.verify();api=new Api(this);inbox=new Inbox(this);modules=new Modules(this);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);build();Signals.setup(this);if(b==null)handle(getIntent());if(staging)return;if(!api.loggedIn())loginPage();else if(!inbox.items().isEmpty())sharePage();else navigate(b!=null&&"settings".equals(b.getString("page"))?"settings":"home");}
 @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putString("page",current);}
 @Override public void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handle(i);}
 @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);build();if(staging||uploading||"share".equals(current))sharePage();else if(api.loggedIn())navigate(current);else loginPage();}
 @Override public void onBackPressed(){if(detail){modules.replayPics="pics".equals(current);try{navigate(current);}finally{modules.replayPics=false;}return;}if("drive".equals(current)&&modules.driveBack())return;if(!"home".equals(current)&&api.loggedIn()){navigate("home");return;}super.onBackPressed();}
 Typeface song;
 NoteEditor notebook;
 static final int RADIUS=Design.RADIUS;
 void theme(){song=prefs().getInt("font",0)==0?getResources().getFont(R.font.irin_song):Typeface.DEFAULT;dark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;int mode=prefs().getInt("mode",0);if(mode!=0)dark=mode==2;paper=Color.parseColor(dark?"#231A1C":"#FAEDE9");surface=Color.parseColor(dark?"#35272A":"#FFFAF4");ink=Color.parseColor(dark?"#FFF5E4":"#382326");muted=Color.parseColor(dark?"#DEC2C1":"#735457");border=Color.parseColor(dark?"#604448":"#E6C7C4");int tone=UiState.index(prefs().getInt("tone",0),Design.COLORS[0].length);accent=Design.accent(dark,tone);soft=androidx.core.graphics.ColorUtils.blendARGB(surface,accent,dark?.18f:.10f);}
 int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
 GradientDrawable bg(int color,int radius,boolean stroke){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius));if(stroke)b.setStroke(Math.max(1,dp(.65f)),border);return b;}
 void tap(View v,int c,int radius,boolean stroke){
  if(v instanceof TextView || v instanceof ImageView)Motion.press(v);
  int tint=c==accent?(dark?Color.BLACK:Color.WHITE):accent;
  int ripple=(tint&0xffffff)|(dark?0x55000000:0x40000000);
  v.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),bg(c,radius,stroke),bg(Color.WHITE,radius,false)));
 }
 void pulse(){
  int level=prefs().getInt("haptic",2);
  if(level<=0||level>3||!switchButton.isHapticFeedbackEnabled())return;
  try{
   if(android.provider.Settings.System.getInt(getContentResolver(),"haptic_feedback_enabled",1)==0)return;
   Vibrator motor=getSystemService(VibratorManager.class).getDefaultVibrator();
   if(!motor.hasVibrator())return;
   int strength=motor.hasAmplitudeControl()?new int[]{0,65,145,235}[level]:VibrationEffect.DEFAULT_AMPLITUDE;
   motor.vibrate(VibrationEffect.createOneShot(new int[]{0,10,18,28}[level],strength),
    new VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build());
  }catch(RuntimeException ignored){/* Feedback is optional on vendor ROMs. */}
 }
 LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
 LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setBaselineAligned(false);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
 TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(Design.size(size,prefs().getInt("scale",0)));t.setTextColor(color);t.setTypeface(Typeface.create(song,bold?680:485,false));t.setLineSpacing(dp(1),1.05f);t.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);t.setIncludeFontPadding(false);t.setFallbackLineSpacing(true);return t;}
 void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
 void hgap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(dp(n),1));}
 void weight(LinearLayout row,View v){row.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
 TextView button(String title,boolean primary,Runnable click){TextView t=text(title,14,primary?(dark?paper:Color.WHITE):ink,true);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(Design.TOUCH));t.setPadding(dp(8),dp(8),dp(8),dp(8));tap(t,primary?accent:surface,Design.RADIUS,!primary);int fg=primary?(dark?paper:Color.WHITE):accent;
  t.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},new int[]{(fg&0xffffff)|0x88000000,fg}));t.setOnClickListener(v->click.run());t.setFocusable(true);return t;}
 void action(LinearLayout l,String title,boolean primary,Runnable click){l.addView(button(title,primary,click),new LinearLayout.LayoutParams(-1,-2));gap(l,Design.GAP);}
 void actions(LinearLayout l,String a,Runnable ra,String b,Runnable rb){LinearLayout r=row();weight(r,button(a,l!=body||l.getChildCount()==0,ra));hgap(r,Design.CONTROL_GAP);weight(r,button(b,false,rb));l.addView(r);gap(l,Design.GAP);}
 LinearLayout card(LinearLayout l){LinearLayout c=col();c.setPadding(dp(Design.INSET),dp(Design.INSET),dp(Design.INSET),dp(Design.INSET));tap(c,surface,RADIUS,true);c.setElevation(dark?0:dp(1));c.setOutlineSpotShadowColor(0x33392125);l.addView(c,new LinearLayout.LayoutParams(-1,-2));gap(l,Design.GAP);return c;}
 TextView heading(LinearLayout l,String s){TextView t=text(s,21,ink,true);l.addView(t);gap(l,Design.CONTROL_GAP);return t;}
 void line(LinearLayout l,String s,int size,boolean strong){if(s==null||s.trim().isEmpty())return;TextView t=text(s,size,strong?ink:muted,strong);l.addView(t);gap(l,Design.TIGHT);}
 boolean detail;
 int section(){return Math.max(0,Arrays.asList(KEYS).indexOf(current));}
 ImageView glyph(int id,int color,int size){
  ImageView v=new ImageView(this);v.setImageResource(icons[id]);v.setColorFilter(color);
  v.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));return v;
 }
 ImageView tool(int id,String name,Runnable task){
  ImageView v=glyph(id,ink,Design.TOUCH);v.setPadding(dp(12),dp(12),dp(12),dp(12));tap(v,Color.TRANSPARENT,RADIUS,false);
  v.setContentDescription(name);v.setOnClickListener(x->task.run());return v;
 }
 void listItem(LinearLayout l,String label,String detailText,Runnable click){
  LinearLayout c=card(l),r=row(),copy=col();c.addView(r);
  ImageView icon=glyph(section(),accent,40);icon.setPadding(dp(9),dp(9),dp(9),dp(9));icon.setBackground(bg(soft,Design.RADIUS,false));
  r.addView(icon);hgap(r,Design.CONTROL_GAP);weight(r,copy);
  TextView title=text(label.isEmpty()?"未命名":label,16,ink,true);title.setMaxLines(3);title.setEllipsize(android.text.TextUtils.TruncateAt.END);copy.addView(title);
  if(!detailText.trim().isEmpty()){gap(copy,Design.TIGHT);TextView desc=text(detailText,13,muted,false);desc.setMaxLines(3);desc.setEllipsize(android.text.TextUtils.TruncateAt.END);copy.addView(desc);}
  hgap(r,Design.CONTROL_GAP);r.addView(glyph(10,muted,17));c.setOnClickListener(v->click.run());c.setFocusable(true);
 }
 void empty(LinearLayout l,String s){TextView t=text(s,14,muted,false);t.setGravity(Gravity.CENTER);t.setPadding(dp(10),dp(18),dp(10),dp(18));l.addView(t);}
 androidx.swiperefreshlayout.widget.SwipeRefreshLayout swipe;
 int requests;
 LinearLayout previous;
 boolean pullFailed;
 void pull(){
  if(!api.loggedIn()){swipe.setRefreshing(false);loginPage();return;}
  if(previous!=null||detail||"home".equals(current)||"share".equals(current)){swipe.setRefreshing(false);return;}
  if("belongings".equals(current)){swipe.setRefreshing(false);if(belongings!=null)belongings.sync(-1,false);return;}
  if(feed!=null){feed.reload();return;}
  api.invalidate();epoch++;restoreY=0;requests=0;pullFailed=false;
  previous=body;body=col();body.setPadding(0,dp(Design.INSET),0,previous.getPaddingBottom());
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
 VoiceInput voice;
 void dictate(EditText target){
  if(voice!=null||isFinishing()||isDestroyed())return;
  if(!api.loggedIn()){toast("请先登录");return;}
  voice=new VoiceInput(this,target);voice.open();
 }
 FrameLayout brandButton(){
  FrameLayout switchButton=new FrameLayout(this);
  Motion.press(switchButton);tap(switchButton,getColor(R.color.logo_background),40,false);
  switchButton.setOutlineProvider(new android.view.ViewOutlineProvider(){
   public void getOutline(View view,android.graphics.Outline outline){outline.setOval(0,0,view.getWidth(),view.getHeight());}
  });
  switchButton.setClipToOutline(true);switchButton.setElevation(dp(6));switchButton.setOutlineSpotShadowColor(0x66432427);
  ImageView brandMark=new ImageView(this);
  brandMark.setImageResource(R.drawable.logo_foreground);
  brandMark.setScaleType(ImageView.ScaleType.FIT_CENTER);
  brandMark.setScaleX(1.25f);brandMark.setScaleY(1.25f);
  switchButton.addView(brandMark,new FrameLayout.LayoutParams(-1,-1));
  switchButton.setContentDescription("切换页面，长按智能记录");
  switchButton.setOnLongClickListener(v->{
   if(api.loggedIn())new QuickEntry(this).open("");else toast("请先登录");
   return true;
  });
  return switchButton;
 }
 FrameLayout switchButton;

 ScrollView pages;
 void build(){previous=null;requests=0;if(feed!=null)diaryState=feed.snapshot();feed=null;theme();root=col();root.setBackground(new Scenery(this,paper,0));root.setPadding(dp(Design.EDGE),0,dp(Design.EDGE),0);toolbar=row();toolbar.setMinimumHeight(dp(54));ScrollView scroll=new ScrollView(this);pages=scroll;scroll.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_DOWN)restoreY=0;return false;});scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(false);body=col();body.setPadding(0,dp(Design.INSET),0,dp(16));scroll.addView(body);FrameLayout viewport=new FrameLayout(this);
  root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
  swipe=new androidx.swiperefreshlayout.widget.SwipeRefreshLayout(this);
  swipe.setColorSchemeColors(accent);swipe.setProgressBackgroundColorSchemeColor(surface);
  swipe.setDistanceToTriggerSync(dp(66));swipe.setOnRefreshListener(this::pull);
  scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);contentFrame=new FrameLayout(this);contentFrame.addView(scroll,-1,-1);swipe.addView(contentFrame,-1,-1);
  swipe.setOnChildScrollUpCallback((outer,child)->feed!=null?feed.list.canScrollVertically(-1):pages.canScrollVertically(-1));
  viewport.addView(swipe,-1,-1);
  pages.setClipToPadding(false);pages.setPadding(0,dp(70),0,0);
  swipe.setProgressViewOffset(false,dp(16),dp(86));


  GradientDrawable topGlass=bg((surface&0xffffff)|0xfa000000,Design.RADIUS,false);
  topGlass.setStroke(Math.max(1,dp(.65f)),dark?0x44ffffff:0x20502729);
  toolbar.setBackground(topGlass);toolbar.setClickable(true);toolbar.setPadding(dp(5),dp(4),dp(5),dp(4));
  FrameLayout.LayoutParams topParams=new FrameLayout.LayoutParams(-2,dp(56),Gravity.TOP|Gravity.START);
  topParams.setMargins(dp(6),dp(8),dp(6),0);viewport.addView(toolbar,topParams);
  switchButton=brandButton();
  switchButton.setOnClickListener(v->switcher());
  FrameLayout.LayoutParams anchor=new FrameLayout.LayoutParams(dp(56),dp(56),Gravity.BOTTOM|Gravity.LEFT);
  anchor.setMargins(dp(6),0,0,dp(14));viewport.addView(switchButton,anchor);
  setContentView(root);root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(Design.EDGE)+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),dp(Design.EDGE)+i.getSystemWindowInsetRight(),Math.max(0,i.getSystemWindowInsetBottom()));return i;});getWindow().setStatusBarColor(paper);getWindow().setNavigationBarColor(paper);getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|(Build.VERSION.SDK_INT>=26?View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0));}
 LocalSend lan;
 void closeLan(){if(lan!=null){lan.close();lan=null;}}
 @Override protected void onStart(){
  super.onStart();
  if(api.loggedIn())modules.tick();
  if("localsend".equals(current)&&lan==null&&api.loggedIn())navigate(current);
 }
 String displayed;
 int listY,restoreY,restoreAttempt;
 void restorePosition(int y){
  restoreY=y;
  if(y<=0)return;
  int generation=epoch,attempt=++restoreAttempt;
  UiState.Restore progress=new UiState.Restore();
  ScrollView scroll=pages;
  scroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
   public boolean onPreDraw(){
    if(epoch==generation&&restoreY>0&&attempt==restoreAttempt){
     if(requests>0)return true;
     scroll.scrollTo(0,y);
     if(progress.waitForMore(y,scroll.getScrollY(),modules.batching)){
      scroll.postInvalidateOnAnimation();return true;
     }
     restoreY=0;
    }
    scroll.getViewTreeObserver().removeOnPreDrawListener(this);
    return true;
   }
  });
 }
 void page(String title){page(title,true);}
 void page(String title,boolean subpage){
  int oldY=pages.getScrollY();
  boolean same=current.equals(displayed),wasDetail=detail;
  restoreY=0;modules.batching=false;modules.pending=null;
  closeLan();
  if(feed!=null){diaryState=feed.snapshot();contentFrame.removeView(feed.list);feed=null;}
  pages.setVisibility(View.VISIBLE);
  if(previous!=null){body=previous;previous=null;}
  requests=0;if(swipe.isRefreshing())swipe.setRefreshing(false);
  swipe.setVisibility(View.VISIBLE);epoch++;body.removeAllViews();toolbar.removeAllViews();pages.scrollTo(0,0);
  boolean home=current.equals("home");detail=subpage&&!home&&!"share".equals(current);
  pages.setOnScrollChangeListener((View.OnScrollChangeListener)null);
  boolean settings="settings".equals(current);


  switchButton.setVisibility(api.loggedIn()?View.VISIBLE:View.GONE);
  if(api.loggedIn()){
   if(detail||"share".equals(current))toolbar.addView(tool(11,"返回",this::onBackPressed));
   else if(current.equals("drive"))toolbar.addView(tool(15,"下载中心",()->DriveDownloads.panel(this)));
  }
  boolean hasTop=toolbar.getChildCount()>0;
  toolbar.setVisibility(hasTop?View.VISIBLE:View.GONE);
  pages.setPadding(0,hasTop?dp(70):0,0,api.loggedIn()?dp(70):0);
  swipe.setEnabled(api.loggedIn()&&!home&&!detail&&!settings);
  if(same&&!wasDetail&&detail)listY=oldY;
  if(same&&wasDetail&&!detail&&!"diary".equals(current))restorePosition(listY);
  if(same&&!detail&&!wasDetail&&"belongings".equals(current))restorePosition(oldY);
  if(displayed!=null&&api.loggedIn()&&(!same||wasDetail!=detail)){
   pulse();
   Motion.reveal(contentFrame,detail?dp(8):same?-dp(4):dp(5),.78f);
  }
  displayed=current;
  body.setFocusableInTouchMode(true);body.requestFocus();
 }
 void switcher(){switcher(current,null);}
 void switcher(String activeKey,Dialog source){
  Dialog dialog=new Dialog(this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout grid=col();grid.setPadding(dp(Design.EDGE),dp(8),dp(Design.EDGE),dp(Design.EDGE));
  View handle=new View(this);handle.setBackground(bg(border,4,false));
  LinearLayout.LayoutParams grip=new LinearLayout.LayoutParams(dp(36),dp(4));grip.gravity=Gravity.CENTER_HORIZONTAL;
  grid.addView(handle,grip);gap(grid,Design.EDGE);
  int width=Math.min(440,getResources().getConfiguration().screenWidthDp-2*Design.CONTROL_GAP);
  float scale=getResources().getConfiguration().fontScale*Design.size(13,prefs().getInt("scale",0))/13f;
  int columns=Design.menuColumns(width-2*Design.EDGE,scale);
  String[] keys={"home","diary","ledger","pomodoro","countdown","notes","drive","pics","subscriptions","belongings","localsend","clock","language","lookup","chat","import","settings"};
  for(int i=0;i<keys.length;i+=columns){
   LinearLayout r=row();grid.addView(r);
   for(int k=i;k<Math.min(keys.length,i+columns);k++){
    String key=keys[k],title=switch(key){
     case "home"->"主页";case "settings"->"设置";case "clock"->"翻页时钟";case "language"->"翻译";case "lookup"->"查词";case "chat"->"AI 对话";case "import"->"导入文件";default->TITLES[k-1];};
    LinearLayout tile=col();boolean selected=key.equals(activeKey);
    tile.setSelected(selected);tile.setClickable(true);tile.setMinimumHeight(dp(64));tile.setPadding(dp(4),dp(6),dp(4),dp(6));tile.setGravity(Gravity.CENTER);tile.setContentDescription(title);tile.setTooltipText(title);
    Motion.press(tile);tap(tile,selected?accent:surface,Design.RADIUS,!selected);
    int fg=selected?(dark?paper:Color.WHITE):ink;
    ImageView ic=glyph(k==0?8:k==keys.length-1?14:k-1,selected?fg:accent,24);
    if(key.equals("localsend"))ic.setImageResource(R.drawable.ir_lansend);
    if(key.equals("belongings"))ic.setImageResource(R.drawable.ir_belongings);
    if(key.equals("clock"))ic.setImageResource(R.drawable.ir_clock);
    if(key.equals("language"))ic.setImageResource(R.drawable.ir_language);
    if(key.equals("lookup"))ic.setImageResource(R.drawable.ir_lookup);
    if(key.equals("import"))ic.setImageResource(R.drawable.ir_13);
    if(key.equals("chat"))ic.setImageResource(R.drawable.ir_chat);
    tile.addView(ic);gap(tile,Design.TIGHT);
    TextView caption=text(title,13,fg,true);caption.setGravity(Gravity.CENTER);
    caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    tile.addView(caption,-1,-2);tile.setFocusable(true);tile.setOnClickListener(v->{dialog.dismiss();
     if(source!=null){
      if(selected)return;
      source.dismiss();
     }
     if(key.equals("clock")){pulse();new FlipClock(this);return;}
     if(key.equals("language")||key.equals("lookup")||key.equals("chat")){pulse();new Intelligence(this,key);return;}
     if(key.equals("import")){sharePage();return;}
     if(detail&&key.equals(current))onBackPressed();else if(!key.equals(current))navigate(key);});
    if(k>i)hgap(r,Design.CONTROL_GAP);weight(r,tile);
   }
   for(int k=keys.length-i;k<columns;k++){hgap(r,Design.CONTROL_GAP);weight(r,new Space(this));}
   if(i+columns<keys.length)gap(grid,Design.CONTROL_GAP);
  }
  ScrollView sc=new ScrollView(this);sc.addView(grid);sc.setVerticalScrollBarEnabled(false);
  dialog.setContentView(sc);dialog.show();styleSheet(dialog);dialog.getWindow().setLayout(dp(width),-2);
 }
 void insetEditor(View root){
  root.setOnApplyWindowInsetsListener((v,in)->{
   var b=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
   int edge=dp(Design.EDGE),pad=dp(Design.CONTROL_GAP);
   v.setPadding(b.left+edge,b.top+pad,b.right+edge,b.bottom+pad);return in;
  });
 }
 Spinner choiceMenu(String[] choices){
  Spinner v=new Spinner(this,Spinner.MODE_DROPDOWN);
  v.setDropDownWidth(Math.min(dp(320),getResources().getDisplayMetrics().widthPixels-2*dp(Design.EDGE)));
  v.setPopupBackgroundDrawable(bg(surface,RADIUS,true));v.setMinimumHeight(dp(Design.TOUCH));
  v.setBackground(bg(surface,RADIUS,true));v.setAdapter(choiceOptions(choices));return v;
 }
 ArrayAdapter<String> choiceOptions(String[] choices){
  return new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,choices){
   private TextView item(int i,boolean popup){
    TextView t=text(getItem(i)+(popup?"":"  ▾"),15,ink,!popup);
    t.setGravity(Gravity.CENTER_VERTICAL);t.setMinHeight(dp(Design.TOUCH));
    t.setPadding(dp(Design.INSET),dp(4),dp(8),dp(4));
    if(!popup){t.setMaxLines(2);t.setEllipsize(android.text.TextUtils.TruncateAt.END);}
    return t;
   }
   @Override public View getView(int i,View old,ViewGroup parent){return item(i,false);}
   @Override public View getDropDownView(int i,View old,ViewGroup parent){return item(i,true);}
  };
 }
 void styleSheet(Dialog dialog){
  Window w=dialog.getWindow();w.setWindowAnimations(android.animation.ValueAnimator.areAnimatorsEnabled()?R.style.IrinSheetMotion:0);w.setGravity(Gravity.BOTTOM);w.setBackgroundDrawable(new Scenery(this,paper,Design.RADIUS));
  w.setLayout(Math.min(dp(560),getResources().getDisplayMetrics().widthPixels-2*dp(Design.EDGE)),-2);
  WindowManager.LayoutParams lp=w.getAttributes();lp.y=dp(8);lp.dimAmount=.32f;w.setAttributes(lp);
 }
 void sheet(String title,String[] names,java.util.function.IntConsumer onPick){
  Dialog dialog=new Dialog(this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);LinearLayout l=col();sc.addView(l);l.setPadding(dp(Design.EDGE),dp(Design.EDGE),dp(Design.EDGE),dp(Design.EDGE));heading(l,title);
  for(int i=0;i<names.length;i++){int n=i;TextView v=button(names[i],false,()->{dialog.dismiss();onPick.accept(n);});v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);tap(v,surface,Design.RADIUS,false);v.setTextSize(Design.size(16,prefs().getInt("scale",0)));v.setMinHeight(dp(Design.TOUCH));if(names[i].contains("删除")||names[i].contains("退出"))v.setTextColor(dark?0xffffa899:0xffa63426);l.addView(v,-1,-2);gap(l,Design.TIGHT);}
  dialog.setContentView(sc);dialog.setCanceledOnTouchOutside(true);dialog.show();styleSheet(dialog);
 }
 LinearLayout banner(String title,String sub){
  LinearLayout box=col();box.setPadding(dp(12),dp(10),dp(12),dp(10));box.setBackground(new Scenery(this));
  box.addView(text(title,14,0xfffff5e4,false));gap(box,Design.CONTROL_GAP);View rule=new View(this);rule.setBackgroundColor(0x66fff5e4);box.addView(rule,-1,1);gap(box,Design.CONTROL_GAP);TextView big=text(sub,30,Color.WHITE,true);big.setFontFeatureSettings("tnum");big.setTypeface(song,Typeface.BOLD);box.addView(big);return box;
 }

 Belongings belongings;
 void releaseInventory(){
  Belongings old=belongings;belongings=null;
  if(old!=null)InventoryStore.queue.execute(old.store::close);
 }
 void navigate(String key){if(!api.loggedIn()){loginPage();return;}if("share".equals(key)){sharePage();return;}returningDiary=detail&&current.equals("diary")&&key.equals("diary");current=key;int index=Arrays.asList(KEYS).indexOf(key);page(index<0?(key.equals("settings")?"设置":"主页"):TITLES[index],false);if(index<0){if(key.equals("settings"))settings();else home();return;}
  if(!"localsend".equals(key))imports.lanFiles=Collections.emptyList();
  if("localsend".equals(key)){
   swipe.setEnabled(false);lan=new LocalSend(this);return;
  }
  if("belongings".equals(key)){
   try{
    if(belongings==null||belongings.store.session!=api.token)belongings=new Belongings(this);
    belongings.open();
   }catch(Exception e){alert("无法打开归物",message(e));}
   return;
  }
  modules.show(key);
 }
 final Updates updates=new Updates(this);
 java.time.LocalDate selectedDay=java.time.LocalDate.now(DiaryTime.ZONE);
 void home(){new Planner(this).show();}
 SharedPreferences prefs(){return getSharedPreferences("irin",0);}
 TextView option(String title,String key,String[] labels){
  int value=UiState.index(prefs().getInt(key,key.equals("haptic")?2:0),labels.length);
  return button(title+" · "+labels[value],false,()->sheet(title,labels,n->{
   prefs().edit().putInt(key,n).apply();
   if(key.equals("haptic")){pulse();int y=pages.getScrollY();navigate("settings");restorePosition(y);return;}
   if(key.equals("mode")){recreate();return;}
   theme();build();navigate("settings");
  }));
 }
 static String cacheSize(long n){
  if(n>=1000000000L)return String.format(Locale.ROOT,n%1000000000L==0?"%.0f GB":"%.2f GB",n/1e9);
  if(n>=1000000L)return String.format(Locale.ROOT,n%1000000L==0?"%.0f MB":"%.1f MB",n/1e6);
  return n>=1000?String.format(Locale.ROOT,"%.1f KB",n/1e3):n+" B";
 }
 boolean paired(){
  return Design.paired(getResources().getConfiguration().screenWidthDp,
    getResources().getConfiguration().fontScale*Design.size(14,prefs().getInt("scale",0))/15f);
 }
 void settingsPair(View first,View second){
  LinearLayout r=row();r.setGravity(Gravity.TOP);body.addView(r,-1,-2);
  weight(r,first);hgap(r,Design.CONTROL_GAP);weight(r,second);
  gap(body,Design.GAP);
 }
 void settings(){
  settingsPair(option("外观","mode",new String[]{"跟随系统","浅色","深色"}),
    option("色调","tone",new String[]{"豆沙红","靛蓝","赤陶","紫藤"}));
  settingsPair(option("字体","font",new String[]{"宋体","系统字体"}),
    option("字号","scale",new String[]{"标准","大","特大"}));
  settingsPair(option("切页振动","haptic",new String[]{"关闭","轻","中","强"}),
    button("下载中心",false,()->DriveDownloads.panel(this)));
  LinearLayout cache=card(body),info=row();cache.addView(info,-1,-2);
  info.addView(text("图片缓存",15,ink,true));hgap(info,Design.CONTROL_GAP);
  TextView usage=text("— / "+cacheSize(modules.originals.limit),13,muted,false);
  usage.setGravity(Gravity.END);weight(info,usage);gap(cache,Design.GAP);
  LinearLayout meter=row();meter.setBackground(bg(soft,4,false));meter.setClipToOutline(true);
  View fill=new View(this);fill.setBackgroundColor(accent);meter.setWeightSum(1f);
  meter.addView(fill,new LinearLayout.LayoutParams(0,-1,0f));cache.addView(meter,-1,dp(6));gap(cache,Design.CONTROL_GAP);
  run(modules.originals::used,size->{
   long cap=modules.originals.limit;
   usage.setText(cacheSize(size)+" / "+cacheSize(cap));
   float fraction=Math.min(1f,(float)size/Math.max(1L,cap));
   fill.setLayoutParams(new LinearLayout.LayoutParams(0,-1,fraction));
   meter.setContentDescription("已使用 "+Math.round(fraction*100)+"%");
  });
  LinearLayout controls=row();cache.addView(controls,-1,-2);
  weight(controls,button("调整上限",false,()->sheet("图片缓存上限",new String[]{"256 MB","512 MB","1 GB","2 GB"},i->{
   long cap=new long[]{256000000L,512000000L,1000000000L,2000000000L}[i];
   run(()->{modules.originals.resize(cap);return true;},ok->{prefs().edit().putLong("limit",cap).apply();navigate("settings");});
  })));
  hgap(controls,Design.CONTROL_GAP);weight(controls,button("清理缓存",false,()->confirm("清理图片和页面缓存？登录、服务器设置与下载文件将保留。",()->run(()->{modules.originals.clear();return true;},ok->{BrowserPane.clearResources(this);api.invalidate();diaryState=null;modules.thumbs.evictAll();navigate("settings");}))));
  boolean exact=getSystemService(AlarmManager.class).canScheduleExactAlarms();
  settingsPair(button("通知权限",false,()->startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName()))),
    button(exact?"准时提醒 · 已开":"允许准时提醒",false,()->startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())))));
  settingsPair(button("检查更新",true,updates::check),
    button("退出登录",false,()->confirm("退出当前账号？",()->{api.logout();loginPage();})));
  line(body,"Rinvo "+BuildConfig.VERSION_NAME+" · "+BuildConfig.CORE,13,false);
  line(body,api.ORIGIN,13,false);
 }
 private java.util.concurrent.atomic.AtomicBoolean loginCancel;
 private Dialog loginDialog;
 private boolean loginStarting;
 BrowserPane browser;
 Dialog browserWindow(String url){
  if(!url.startsWith("https://"))throw new IllegalArgumentException("仅允许 HTTPS");
  Dialog window=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
  LinearLayout wrap=col();wrap.setBackground(new Scenery(this,paper,0));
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
  if(code==MediaShelf.REQUEST){if(shelf!=null)shelf.load();return;}
  if(code==VoiceInput.PERMISSION){
   if(voice!=null){
    if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)voice.begin();
    else voice.error("请允许 Rinvo 使用麦克风，或在系统设置中开启权限");
   }
   return;
  }
  if(code==73&&editor!=null){
   if(editor.granted(android.Manifest.permission.ACCESS_COARSE_LOCATION)||editor.granted(android.Manifest.permission.ACCESS_FINE_LOCATION))editor.locate();
   else editor.feedback("未授权定位，可手动填写地点");
  }
 }
 Dialog assistantWindow;
 void closePrivateWindows(){
  picker=null;saver=null;
  if(assistantWindow!=null){assistantWindow.dismiss();assistantWindow=null;}
  if(shelf!=null)shelf.dialog.dismiss();
 }
 void loginPage(){closePrivateWindows();imports.lanFiles=Collections.emptyList();releaseInventory();if(voice!=null)voice.cancel();diaryState=null;DriveDownloads.logout();if(notebook!=null)notebook.dialog.dismiss();modules.purge();if(editor!=null)editor.dialog.dismiss();modules.thumbs.evictAll();modules.ledgerData=new JSONObject();current="home";page("Rinvo");LinearLayout c=card(body);gap(c,Design.EDGE);ImageView brand=new ImageView(this);brand.setImageResource(R.mipmap.ic_launcher);c.addView(brand,dp(76),dp(76));gap(c,Design.EDGE);heading(c,"欢迎回来");line(c,"通过 Cloudflare Access 登录你的工作台",15,false);gap(c,Design.GAP);EditText server=new EditText(this);server.setText(api.ORIGIN);server.setHint("https://");server.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);server.setTextColor(ink);server.setSelectAllOnFocus(true);c.addView(server,-1,-2);gap(c,Design.GAP);
 action(c,"登录 Rinvo",true,()->{try{String origin=Api.server(server.getText().toString());if(!origin.equals(api.ORIGIN)){getSharedPreferences("irin",0).edit().putString("origin",origin).apply();modules.images.shutdownNow();api=new Api(this);modules=new Modules(this);}accessLogin();}catch(Exception e){server.setError(message(e));}});action(c,"检查更新  ·  "+BuildConfig.VERSION_NAME,false,updates::check);if(!inbox.items().isEmpty())line(c,"待上传文件已保留在本机，登录后可选择云盘目录。",13,false);}
 void accessLogin(){
  if(loginStarting||loginDialog!=null)return;loginStarting=true;
  run(api::beginAccess,d->{
   loginStarting=false;java.util.concurrent.atomic.AtomicBoolean cancel=new java.util.concurrent.atomic.AtomicBoolean(false);loginCancel=cancel;
   Dialog dialog=browserWindow(d.browserUrl);loginDialog=dialog;
   pool.execute(()->{try{
    boolean ok=api.pollAccess(d,cancel);
    handler.post(()->{if(isDestroyed()||cancel.get()||loginDialog!=dialog)return;dialog.dismiss();if(ok){modules.tick();toast("登录成功");if(!inbox.items().isEmpty())sharePage();else navigate("home");}});
   }catch(Exception e){handler.post(()->{if(isDestroyed()||cancel.get()||loginDialog!=dialog)return;dialog.dismiss();alert("登录未完成",message(e));});}});
  },()->loginStarting=false);
 }
 @Override protected void onStop(){closeLan();if(voice!=null&&voice.recording)voice.cancel();if(modules.playing!=null)modules.playing.pause();super.onStop();}
 @Override protected void onDestroy(){closePrivateWindows();closeLan();releaseInventory();if(voice!=null)voice.cancel();if(modules.playing!=null)modules.playing.release();if(notebook!=null)notebook.dialog.dismiss();if(editor!=null)editor.dialog.dismiss();if(loginCancel!=null)loginCancel.set(true);modules.images.shutdownNow();pool.shutdownNow();super.onDestroy();}
 final ImportQueue imports=new ImportQueue(this);
 void handle(Intent intent){imports.handle(intent);}
 void stage(List<Uri> uris,String txt){imports.stage(uris,txt);}
 void sharePage(){imports.show();}
 void progress(String label,long n,long total){long now=SystemClock.elapsedRealtime();if(n!=total&&now-lastProgress<150)return;lastProgress=now;final int pct=total>0?(int)Math.min(100,n*100.0/total):0;handler.post(()->{if(status!=null&&status.isAttachedToWindow())status.setText(label+"  "+(total>0?pct+"%":bytes(n)));});}
 void chooseFolder(String parent,String name,java.util.function.BiConsumer<String,String> selected){run(()->api.get("/drive/list?sort=name"+(parent==null?"":"&parent="+Api.path(parent))),d->{ArrayList<String> labels=new ArrayList<>(),ids=new ArrayList<>();labels.add("保存到 "+name);ids.add(parent);JSONArray items=Api.array(d,"items");for(int i=0;i<items.length();i++){JSONObject n=items.optJSONObject(i);if(n!=null&&"folder".equals(Api.str(n,"kind"))){labels.add("文件夹 · "+Api.str(n,"name"));ids.add(Api.str(n,"id"));}}new AlertDialog.Builder(this).setTitle("选择保存位置").setItems(labels.toArray(new String[0]),(dialog,n)->{if(n==0)selected.accept(parent,name);else chooseFolder(ids.get(n),labels.get(n).substring(6),selected);}).setNegativeButton("取消",null).show();});}
 MediaShelf shelf;
 void media(boolean videos,boolean multi,boolean live,java.util.function.Consumer<List<Uri>> callback){
  if(shelf!=null)return;
  shelf=new MediaShelf(this,videos,multi,live,callback);shelf.open();
 }
 void pick(String mime,boolean multi,java.util.function.Consumer<List<Uri>> on){
  if("irin/media".equals(mime)){media(true,multi,true,on);return;}
  if(mime.startsWith("image/")){media(false,multi,false,on);return;}
  if("*/*".equals(mime)&&multi){sheet("添加文件",new String[]{"图片或视频","其他文件"},i->{if(i==0)media(true,true,false,on);else document(mime,multi,on);});return;}
  document(mime,multi,on);
 }
 void document(String mime,boolean multi,java.util.function.Consumer<List<Uri>> on){picker=on;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType(mime);i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multi);startActivityForResult(i,41);}
 void saveFile(String name,String mime,String apiPath){saver=u->run(()->{try(OutputStream out=getContentResolver().openOutputStream(u,"w")){if(out==null)throw new IOException("无法写入文件");api.download(apiPath,out);}return true;},x->toast("已保存文件"));Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(mime);i.putExtra(Intent.EXTRA_TITLE,Inbox.safeName(name));startActivityForResult(i,42);}
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  boolean ok=result==RESULT_OK&&data!=null;
  if(request==41){
   var callback=picker;picker=null;
   if(!ok||callback==null)return;
   LinkedHashSet<Uri> uris=new LinkedHashSet<>();
   if(data.getData()!=null)uris.add(data.getData());
   ClipData clips=data.getClipData();
   if(clips!=null)for(int i=0;i<clips.getItemCount();i++){
    Uri uri=clips.getItemAt(i).getUri();if(uri!=null)uris.add(uri);
   }
   if(!uris.isEmpty())callback.accept(new ArrayList<>(uris));
  }else if(request==42){
   var callback=saver;saver=null;
   if(ok&&callback!=null&&data.getData()!=null)callback.accept(data.getData());
  }else if(request==SiteLibrary.TREE&&ok&&data.getData()!=null&&"pics".equals(current)){
   new SiteLibrary(this).inspect(data.getData(),true);
  }
 }
 <T>void pageRead(Work<T> work,Success<T> success){
  int page=epoch;
  runTask(work,success,()->{},page);
 }
 <T>void run(Work<T> w,Success<T> s){run(w,s,()->{});}
 <T>void run(Work<T> w,Success<T> s,Runnable failed){runTask(w,s,failed,null);}
 <T>void runTask(Work<T> w,Success<T> s,Runnable failed,Integer page){
  Api owner=api;JSONObject session=owner.token;
  pool.execute(()->{
   try{
    T result=w.run();
    handler.post(()->{
     if(isFinishing()||isDestroyed()||!UiState.current(owner,session,api,api.token))return;
     if(page!=null&&page!=epoch)return;
     try{s.accept(result);}catch(Exception e){failed.run();alert("操作失败",message(e));}
    });
   }catch(Exception e){handler.post(()->{
    if(isFinishing()||isDestroyed()||!UiState.current(owner,session,api,api.token))return;
    if(page!=null&&page!=epoch)return;
    failed.run();
    if(e instanceof Api.Failure error&&error.status==401&&owner.expire(session)){
     loginPage();alert("需要重新登录","会话已过期，请重新登录");
    }else alert("操作失败",message(e));
   });}
  });
 }
 void loadGet(String path,Success<JSONObject> render){
  JSONObject hit=api.cached(path);
  if(hit!=null){try{render.accept(hit);return;}catch(Exception e){alert("加载失败",message(e));return;}}
  LinearLayout placeholder=col();
  if(previous==null){
   body.addView(placeholder,-1,-2);
   for(int i=0;i<2;i++){
    LinearLayout box=card(placeholder);
    for(int w:new int[]{124,192}){View bar=new View(this);bar.setBackground(bg(soft,5,false));box.addView(bar,dp(w),dp(10));gap(box,Design.CONTROL_GAP);}
   }
  }
  load(()->api.get(path),v->{body.removeView(placeholder);render.accept(v);},placeholder);
 }
 <T>void load(Work<T> w,Success<T> s){load(w,s,null);}
 <T>void load(Work<T> w,Success<T> s,View placeholder){
  int gen=epoch;JSONObject session=api.token;requests++;
  if(requests==1&&previous==null)handler.postDelayed(()->{
   if(gen==epoch&&!isDestroyed()&&requests>0&&swipe.isEnabled()&&!swipe.isRefreshing())swipe.setRefreshing(true);
  },320);
  pool.execute(()->{
   try{T value=w.run();handler.post(()->complete(gen,session,s,value,null));}
   catch(Exception failure){handler.post(()->{if(gen==epoch&&placeholder!=null)body.removeView(placeholder);complete(gen,session,s,null,failure);});}
  });
 }
 <T>void complete(int gen,JSONObject session,Success<T> success,T value,Exception failure){
  if(isDestroyed()||gen!=epoch)return;
  try{
   if(session!=api.token)return;
   if(failure!=null)throw failure;
   success.accept(value);
  }catch(Exception e){
   if(e instanceof Api.Failure&&((Api.Failure)e).status==401&&api.expire(session)){loginPage();}
   else if(previous!=null)pullFailed=true;
   else{line(body,message(e),14,false);action(body,"重试",false,()->navigate(current));}
  }finally{if(gen==epoch&&--requests==0)finishPull();}
 }
 static String message(Exception e){String m=e.getMessage();return m==null||m.isEmpty()?"暂时无法完成，请重试":m.length()>220?m.substring(0,220):m;}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
 void alert(String title,String s){new AlertDialog.Builder(this).setTitle(title).setMessage(s).setPositiveButton("好",null).show();}
 void confirm(String msg,Runnable r){new AlertDialog.Builder(this).setTitle(msg).setNegativeButton("取消",null).setPositiveButton("确认",(d,n)->r.run()).show();}
 void copy(String s){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Rinvo",s));toast("已复制");}
 void shareText(String s){Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");i.putExtra(Intent.EXTRA_TEXT,s);startActivity(Intent.createChooser(i,"分享"));}
 static String today(){return new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date());}
 static String bytes(long n){if(n<1024)return n+" B";if(n<1024*1024)return String.format(Locale.US,"%.1f KB",n/1024.0);if(n<1024L*1024*1024)return String.format(Locale.US,"%.1f MB",n/(1024.0*1024));return String.format(Locale.US,"%.2f GB",n/(1024.0*1024*1024));}
 static String date(long n){return n<=0?"":new SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US).format(new Date(n));}
 class Form{
  final LinearLayout content=col();int heightLimit=dp(getResources().getConfiguration().screenHeightDp*.55f);
  final ScrollView scroll=new ScrollView(MainActivity.this){
   @Override protected void onMeasure(int width,int height){
    if(heightLimit>0){
     int cap=heightLimit;
     if(MeasureSpec.getMode(height)!=MeasureSpec.UNSPECIFIED)cap=Math.min(cap,MeasureSpec.getSize(height));
     height=MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST);
    }
    super.onMeasure(width,height);
   }
  };
  TextView title(String label){
   TextView t=text(label,18,ink,true);
   t.setPadding(dp(Design.EDGE),dp(Design.EDGE),dp(Design.EDGE),0);return t;
  }
  Form(){scroll.setVerticalScrollBarEnabled(false);scroll.setBackground(new Scenery(MainActivity.this,paper,0));content.setPadding(dp(Design.EDGE),dp(Design.CONTROL_GAP),dp(Design.EDGE),dp(Design.CONTROL_GAP));scroll.addView(content);}
  EditText field(String label,String value,boolean multi){return field(content,label,value,multi);}
  EditText field(LinearLayout parent,String label,String value,boolean multi){line(parent,label,13,true);EditText e=new EditText(MainActivity.this);e.setVerticalScrollBarEnabled(false);e.setHorizontalScrollBarEnabled(false);e.setText(value);e.setTextSize(Design.size(16,prefs().getInt("scale",0)));e.setMinHeight(dp(Design.TOUCH));e.setLineSpacing(dp(2),1.06f);e.setTextColor(ink);e.setHintTextColor(muted);e.setPadding(dp(Design.INSET),dp(Design.CONTROL_GAP),dp(Design.INSET),dp(Design.CONTROL_GAP));e.setBackground(bg(surface,Design.RADIUS,true));e.setOnFocusChangeListener((v,focus)->{GradientDrawable g=bg(surface,Design.RADIUS,true);if(focus)g.setStroke(dp(2),accent);v.setBackground(g);});e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|(multi?android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE:0));if(multi){
   e.setMinLines(3);e.setGravity(Gravity.TOP);
   e.setOnTouchListener(new View.OnTouchListener(){
    float lastY;
    public boolean onTouch(View view,MotionEvent event){
     int action=event.getActionMasked();
     if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE){
      boolean inside=action==MotionEvent.ACTION_DOWN?
       view.canScrollVertically(1)||view.canScrollVertically(-1):
       view.canScrollVertically(event.getY()<lastY?1:-1);
      view.getParent().requestDisallowInterceptTouchEvent(inside);lastY=event.getY();
     }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
      view.getParent().requestDisallowInterceptTouchEvent(false);
     }
     return false;
    }
   });
  }else e.setSingleLine(true);e.setTypeface(song);parent.addView(e,new LinearLayout.LayoutParams(-1,-2));gap(parent,Design.GAP);return e;}
  Spinner select(String label,String[] choices,int index){line(content,label,13,true);Spinner s=choiceMenu(choices);s.setSelection(Math.max(0,Math.min(index,choices.length-1)));content.addView(s);gap(content,Design.GAP);return s;}
  CheckBox check(String label,boolean v){CheckBox c=new CheckBox(MainActivity.this);c.setText(label);c.setTypeface(song);c.setTextColor(ink);c.setChecked(v);content.addView(c);gap(content,Design.CONTROL_GAP);return c;}
  void show(String title,String positive,Work<JSONObject> payload,java.util.function.Consumer<JSONObject> on){AlertDialog d=new AlertDialog.Builder(MainActivity.this).setCustomTitle(title(title)).setView(scroll).setNegativeButton("取消",null).setPositiveButton(positive,null).create();d.getWindow().setWindowAnimations(R.style.IrinSheetMotion);d.getWindow().setGravity(Gravity.BOTTOM);d.setOnShowListener(x->{styleSheet(d);d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{JSONObject b=payload.run();on.accept(b);d.dismiss();}catch(Exception e){toast(message(e));}});});d.show();}
 }
}
