package im.irin.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import android.view.*;
import okhttp3.*;
import org.json.*;
import java.util.*;
import java.io.*;
import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import static im.irin.app.Api.*;

final class Modules {
 final MainActivity a;final Api api;
 String folder=null,driveView="files",driveQuery="",diaryQ="",notesQ="",picsQ="",ledgerQ="";
 boolean diaryTrash=false,notesTrash=false;String ledgerMonth=MainActivity.today().substring(0,7);
 JSONObject ledgerData=new JSONObject();JSONObject pomSettings=new JSONObject(); 
 record FolderState(String id,String view,String query,int y){}
 final ArrayList<FolderState> folderHistory=new ArrayList<>();
 final OriginalCache originals;
 Modules(MainActivity activity){a=activity;api=a.api;originals=new OriginalCache(new File(a.getCacheDir(),"originals"),activity.prefs().getLong("limit",OriginalCache.LIMIT));}
 void purge(){picturePages.clear();gallery=new JSONArray();folderHistory.clear();thumbs.evictAll();motionCache.evictAll();a.pool.execute(()->{try{originals.clear();}catch(IOException ignored){}});}
 void cacheInfo(){
  a.run(originals::used,size->new AlertDialog.Builder(a).setTitle("图片缓存")
   .setMessage("已使用 "+MainActivity.cacheSize(size)+" / "+MainActivity.cacheSize(originals.limit))
   .setNegativeButton("取消",null).setPositiveButton("清空缓存",(dialog,n)->a.run(()->{originals.clear();return true;},ok->{thumbs.evictAll();a.toast("缓存已清空");})).show());
 }
 FileInputStream original(String url)throws Exception{
  JSONObject account=api.token;
  if(account==null||!api.loggedIn())throw new IOException("请重新登录");
  return originals.read(str(account,"access_token")+"|"+url,out->{
   if(account!=api.token)throw new IOException("登录已变更");
   try(Response res=imageCall(url).execute()){
    if(!res.isSuccessful()||res.body()==null)throw new IOException("原图读取失败");
    long length=res.body().contentLength(),written=0;
    try(InputStream in=res.body().byteStream()){
     byte[] buffer=new byte[65536];int n;
     while((n=in.read(buffer))!=-1){
      if(account!=api.token||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
      out.write(buffer,0,n);written+=n;
     }
    }
    if(length>=0&&written!=length)throw new IOException("原图不完整");
   }
  });
 }
 String s(JSONObject j,String k){return str(j,k);}
 String id(JSONObject j){return path(s(j,"id"));}
 String value(EditText v){return v.getText().toString().trim();}
 String first(JSONObject j,String... keys){for(String k:keys){String v=s(j,k);if(!v.isEmpty())return v;}return "";}
 String brief(String s){return s.length()>140?s.substring(0,140)+"…":s;}
 String money(long cents){return "¥"+String.format(Locale.US,"%.2f",cents/100.0);}
 String cash(JSONObject j,String k){return money(j.optLong(k));}
 String date(JSONObject j,String k){Object v=j.opt(k);return v instanceof Number?MainActivity.date(((Number)v).longValue()):s(j,k);}
 String join(JSONArray arr){ArrayList<String> x=new ArrayList<>();for(int i=0;i<arr.length();i++){Object o=arr.opt(i);String v=o instanceof JSONObject?first((JSONObject)o,"name","tag"):arr.optString(i);if(!v.isEmpty())x.add(v);}return String.join(" · ",x);}
 JSONArray tags(String s){JSONArray r=new JSONArray();for(String x:s.split("[,，、]"))if(!x.trim().isEmpty())r.put(x.trim());return r;}
 String uid(){return UUID.randomUUID().toString();}
 long cents(String s){return new BigDecimal(s.isEmpty()?"0":s).movePointRight(2).setScale(0,java.math.RoundingMode.HALF_UP).longValueExact();}
 String dec(long cents){return String.format(Locale.US,"%.2f",cents/100.0);}
 void show(String k){batching=false;pending=null;switch(k){case "diary":diary();break;case "ledger":ledger();break;case "pomodoro":pomodoro();break;case "countdown":countdown();break;case "notes":notes();break;case "drive":drive();break;case "pics":pics();break;case "subscriptions":subscriptions();break;}}
 void refresh(){a.navigate(a.current);}
 void mutate(MainActivity.Work<JSONObject> w){a.run(w,r->{a.toast("已保存");refresh();});}
 void remove(String title,String p,JSONObject payload,Runnable after){a.confirm(title,()->a.run(()->api.delete(p,payload),r->{a.toast("已删除");after.run();}));}
 void search(String title,String current,java.util.function.Consumer<String> done){MainActivity.Form f=a.new Form();EditText input=f.field("关键词",current,false);f.show(title,"搜索",()->obj("q",value(input)),b->done.accept(s(b,"q")));}
 void textDialog(String title,String message){a.alert(title,message);}
 void choose(String title,String[] names,java.util.function.IntConsumer done){a.sheet(title,names,done);}
 boolean batching;Runnable pending;void list(LinearLayout target,JSONArray items,java.util.function.Consumer<JSONObject> renderer){
  if(items.length()==0){a.empty(target,"暂无内容");return;}
  int gen=a.epoch;batching=true;pending=null;
  new Runnable(){int i;public void run(){if(gen!=a.epoch||a.isDestroyed())return;int stop=Math.min(target==a.body&&!a.detail?i+10:items.length(),items.length());while(i<stop){JSONObject j=items.optJSONObject(i++);if(j!=null)renderer.accept(j);}if(i<items.length())target.postOnAnimation(this);else{batching=false;Runnable done=pending;pending=null;if(done!=null)done.run();}}}.run();
 }
 void append(String title,Runnable next){int gen=a.epoch;Runnable insert=()->{if(gen!=a.epoch)return;TextView b=a.button(title,false,()->{});b.setOnClickListener(v->{a.body.removeView(b);next.run();});a.body.addView(b,-1,-2);
  if(a.restoreY>0)a.pages.postOnAnimation(()->a.pages.post(()->{
   if(gen==a.epoch&&a.restoreY>0&&b.getParent()==a.body){a.body.removeView(b);next.run();}
  }));
 };if(batching)pending=insert;else insert.run();}
 void menu(String title,String[] actions,java.util.function.IntConsumer click){choose(title,actions,click);}
 void export(String module){a.saveFile("irin-"+module+"-"+MainActivity.today()+".json","application/json","/"+module+"/export?format=json");}
 // Reads exact caller-granted URI into a bounded private temporary file, uploads original bytes, removes temp.
 // Resolve companions only within the visible collection. A server link wins over a filename match.
 Map<String,String> galleryLinks(JSONArray rows){
  Map<String,String> links=new HashMap<>();
  for(int i=0;i<rows.length();i++){
   JSONObject j=rows.optJSONObject(i);if(j==null)continue;
   JSONObject live=j.optJSONObject("live");
   if(live!=null&&!s(live,"url").isEmpty())links.put(s(j,"url"),s(live,"url"));
  }
  return links;
 }
 Map<String,String> companions(JSONArray rows,boolean drive){
  List<JSONObject> all=new ArrayList<>();Map<String,String> links=galleryLinks(rows);
  for(int i=0;i<rows.length();i++){
   JSONObject j=rows.optJSONObject(i);if(j==null||"folder".equals(s(j,"kind")))continue;all.add(j);
  }
  LivePhoto.pairs(all,j->(drive?s(j,"parent_id")+"/":"")+first(j,"original_name","orig_filename","name")).forEach((photo,movie)->{
   String aUrl=drive?"/drive/nodes/"+id(photo)+"/download":first(photo,"url","public_url");
   String bUrl=drive?"/drive/nodes/"+id(movie)+"/download":first(movie,"url","public_url");
   if(!aUrl.isEmpty()&&!bUrl.isEmpty()&&!links.containsKey(aUrl))links.put(aUrl,bUrl);
  });
  return links;
 }
 String fileName(Uri uri){
  try(android.database.Cursor c=a.getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
   if(c!=null&&c.moveToFirst())return Inbox.safeName(c.getString(0));
  }catch(Exception ignored){}
  return "";
 }
 void pickPhoto(java.util.function.Consumer<Uri> accept){
  a.media(false,false,false,uris->{if(!uris.isEmpty())accept.accept(uris.get(0));});
 }
 JSONObject upload(Uri uri,String endpoint,boolean multipart,long max)throws Exception{
  return upload(uri,endpoint,multipart,max,null);
 }
 JSONObject upload(Uri uri,String endpoint,boolean multipart,long max,Uri movie)throws Exception{
  String name="file",mime=a.getContentResolver().getType(uri);try(android.database.Cursor c=a.getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())name=Inbox.safeName(c.getString(0));}catch(Exception ignored){}
  if(!"content".equals(uri.getScheme()))throw new IOException("仅接受授权文件");if(mime==null)mime="application/octet-stream";
  File f=File.createTempFile("irin-upload-",".tmp",a.getCacheDir());
  try{try(InputStream in=a.getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(f)){if(in==null)throw new IOException("无法打开文件");byte[] b=new byte[65536];int n;long total=0;while((n=in.read(b))!=-1){total+=n;if(total>max)throw new IOException("文件大小超出限制");out.write(b,0,n);}}
   if(movie!=null)throw new IOException("请使用日迹或托管上传动态照片");
   if(!endpoint.startsWith("/diary/")&&mime.startsWith("image/")){
    try(RandomAccessFile original=new RandomAccessFile(f,"rw")){
     LivePhoto.Clip clip=LivePhoto.scan(original.getChannel());
     if(clip!=null)original.setLength(clip.start());
    }
   }
   byte[] preview=endpoint.equals("/ledger/ai/parse-image")?ImagePreview.jpeg(a,uri):null;
   MediaType mt=MediaType.parse(mime);if(mt==null)mt=BIN;Signals.Upload report=new Signals.Upload(a,name,f.length());boolean ok=false;try{RequestBody raw=report.body(f,mt);
   RequestBody body=raw;
   if(multipart){
    MultipartBody.Builder form=new MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file",name,raw);
    if(preview!=null)form.addFormDataPart("ai_image","preview.jpg",RequestBody.create(preview,MediaType.get("image/jpeg")));
    body=form.build();
   }
   String target=multipart?endpoint:endpoint+(endpoint.contains("?")?"&":"?")+"filename="+path(name);
   JSONObject result=api.binary("POST",target,body);ok=true;return result;}finally{report.finish(ok);}
  }finally{f.delete();}
 }
 void pickUpload(String endpoint,String type,boolean multipart,long max,MainActivity.Success<JSONObject> done){
  if(type.equals("image/*")){
   pickPhoto(photo->a.run(()->upload(photo,endpoint,multipart,max),done));return;
  }
  a.pick(type,false,uris->{if(!uris.isEmpty())a.run(()->upload(uris.get(0),endpoint,multipart,max),done);});}

 // 日迹
 void diary(){
  LinearLayout header=a.col();
  LinearLayout overview=a.col();header.addView(overview);
  Runnable review=()->menu("回顾",new String[]{"历史上的今天","AI 回顾","导出日迹"},n->{if(n==0)a.pageRead(()->api.get("/diary/on-this-day"),r->diaryResults("历史上的今天",array(r,"entries")));if(n==1)a.pageRead(()->api.get("/diary/ai/summaries"),r->{JSONArray arr=array(r,"summaries");StringBuilder b=new StringBuilder();for(int i=0;i<arr.length();i++){JSONObject j=arr.optJSONObject(i);if(j!=null)b.append(first(j,"title","end_date")).append("\n").append(first(j,"summary","content")).append("\n\n");}textDialog("AI 回顾",b.length()==0?"暂无回顾":b.toString());});if(n==2)export("diary");});
  LinearLayout tools=a.row();header.addView(tools);a.gap(header,Design.GAP);
  a.weight(tools,a.button("写日记",true,()->diaryEdit(null)));a.hgap(tools,Design.CONTROL_GAP);
  a.weight(tools,a.button("AI 回忆",false,this::recall));a.hgap(tools,Design.CONTROL_GAP);
  a.weight(tools,a.button("日历",false,()->calendar(java.time.YearMonth.now(DiaryTime.ZONE))));a.hgap(tools,Design.CONTROL_GAP);
  a.weight(tools,a.button("更多",false,()->menu("日迹",new String[]{"搜索日记","标签与足迹","那年今日与 AI 回顾",diaryTrash?"返回日迹":"回收站"},n->{
   if(n==0)search("搜索日迹",diaryQ,q->{diaryQ=q;refresh();});
   if(n==1)fields("日迹筛选",diaryFilters,new String[]{"日期 YYYY-MM-DD","标签","地点"});
   if(n==2)review.run();
   if(n==3){diaryTrash=!diaryTrash;refresh();}
  })));
  if(diaryTrash)a.action(header,"回收站  ·  返回日迹",false,()->{diaryTrash=false;refresh();});
  if(!diaryQ.isEmpty())a.action(header,"清除搜索  ·  "+diaryQ,false,()->{diaryQ="";refresh();});
  if(!diaryFilters[1].isEmpty())a.action(header,"#"+diaryFilters[1]+"   ×   清除筛选",false,()->{Arrays.fill(diaryFilters,"");refresh();});else if(!diaryFilters[0].isEmpty()||!diaryFilters[2].isEmpty())a.action(header,"清除筛选",false,()->{Arrays.fill(diaryFilters,"");refresh();});
  new DiaryFeed(this,header,overview).mount();
 }
 String stamp(JSONObject j){return DiaryTime.display(first(j,"entry_date","date"),s(j,"created_at"));}
 void diaryPost(LinearLayout card,JSONObject j,boolean full){
  if(!full){String label=stamp(j);int pos=label.indexOf("  ");String clock=pos<0?"":label.substring(pos+2);
   a.line(card,(j.optBoolean("pinned")||j.optInt("pinned")==1?"置顶  ·  ":"")+clock,13,false);}
  LinkedHashSet<String> tags=new LinkedHashSet<>();
  JSONArray labels=array(j,"tags");
  for(int n=0;n<labels.length();n++){
   String tag=labels.optString(n,"").trim();if(tag.startsWith("#"))tag=tag.substring(1);
   if(!tag.isEmpty())tags.add(tag);
  }
  String text=first(j,"content","excerpt","snippet").stripTrailing();
  // Only fold a terminal run of standalone tags. Preserve inline mentions.
  while(!tags.isEmpty()){
   int pos=text.lastIndexOf('#');
   if(pos<0||(pos>0&&!Character.isWhitespace(text.charAt(pos-1)))||!tags.contains(text.substring(pos+1)))break;
   text=text.substring(0,pos).stripTrailing();
  }
  if(!text.isEmpty()){
   TextView prose=a.text(text,full?17:16,a.ink,false);
   prose.setLineSpacing(a.dp(3),1.08f);prose.setTextIsSelectable(full);card.addView(prose);a.gap(card,Design.CONTROL_GAP);
  }
  photos(card,array(j,"media"),true);
  if(!tags.isEmpty()){
   a.gap(card,Design.TIGHT);card.addView(new TagRow(a,tags,tag->{
    boolean same=tag.equals(diaryFilters[1]);Arrays.fill(diaryFilters,"");diaryQ="";if(!same)diaryFilters[1]=tag;refresh();
   }),-1,-2);
  }
  String place=s(j,"location").trim();
  if(!place.isEmpty()){
   a.gap(card,Design.CONTROL_GAP);LinearLayout footer=a.row();
   ImageView pin=new ImageView(a);pin.setImageResource(R.drawable.ir_location);pin.setColorFilter(a.muted);
   footer.addView(pin,a.dp(16),a.dp(16));a.hgap(footer,Design.TIGHT);a.weight(footer,a.text(place,13,a.muted,false));card.addView(footer,-1,-2);
  }
 }
 void diaryResults(String title,JSONArray entries){a.page(title);list(a.body,entries,j->a.listItem(a.body,stamp(j),brief(s(j,"content")),()->diaryDetail(j)));}
 void recall(){MainActivity.Form f=a.new Form();EditText q=f.field("想回忆什么？","",true);f.show("AI 回忆","查询",()->obj("query",value(q)),b->{a.toast("正在检索…");a.run(()->api.post("/diary/ai/recall",b),r->{a.page("AI 回忆");LinearLayout c=a.card(a.body);a.line(c,first(r,"answer","text"),16,true);JSONArray src=array(r,"sources");list(a.body,src,j->a.listItem(a.body,stamp(j),brief(first(j,"content","excerpt","snippet")),()->diaryDetail(j)));});});}
 void diaryDetail(JSONObject j){a.page(stamp(j));LinearLayout c=a.card(a.body);diaryPost(c,j,true);JSONArray media=array(j,"media");if(media.length()>0)a.action(a.body,"附件与链接",false,()->{
   String[] names=new String[media.length()];for(int i=0;i<names.length;i++)names[i]=first(media.optJSONObject(i),"original_name","mime_type","md5");
   menu("复制附件链接",names,i->{String url=first(media.optJSONObject(i),"url","public_url");a.copy(url.startsWith("/")?api.ORIGIN+url:url);});});
  if(diaryTrash){a.action(a.body,"恢复",true,()->mutate(()->api.post("/diary/entries/"+id(j)+"/restore",obj())));return;}a.action(a.body,"编辑日记与附件",true,()->diaryEdit(j));a.action(a.body,"移至回收站",false,()->remove("将这篇日记移至回收站？","/diary/entries/"+id(j),null,this::refresh));}
 void diaryEdit(JSONObject old){a.editor=new DiaryEditor(this,old);}
  // 记账
 void ledger(){LinearLayout top=a.col();a.body.addView(top);a.actions(a.body,"AI 记账",()->ledgerAi(false),"识图记账",()->ledgerAi(true));a.actions(a.body,"新增流水",()->txEdit(null,null),"账户 / 储值卡",this::ledgerAccounts);a.actions(a.body,ledgerMonth,()->{MainActivity.Form f=a.new Form();EditText m=f.field("月份 YYYY-MM",ledgerMonth,false);f.show("选择月份","确定",()->obj("m",value(m)),b->{ledgerMonth=s(b,"m");refresh();});},ledgerQ.isEmpty()?"搜索":ledgerQ,()->search("搜索流水",ledgerQ,q->{ledgerQ=q;refresh();}));a.actions(a.body,"筛选流水",this::ledgerFilters,"记账工具",this::ledgerTools);reset(ledgerFilter);
  String month=path(ledgerMonth),query="/ledger/transactions?month="+month+"&limit=500"+(ledgerQ.isEmpty()?"":"&q="+path(ledgerQ))+params(ledgerFilter,"tx_type","account_id","prepaid_card_id","category_id");
  a.loadGet("/ledger/bootstrap?month="+month,r->{ledgerData=r;JSONObject summary=item(r,"summary");LinearLayout c=a.banner(ledgerMonth+"  ·  支出",cash(summary,"expense_cents"));a.gap(c,Design.CONTROL_GAP);c.addView(a.text("收入  "+cash(summary,"income_cents")+"     结余  "+money(summary.optLong("income_cents")-summary.optLong("expense_cents")),14,Color.WHITE,false));top.addView(c);a.gap(top,Design.GAP);
   metrics(top,"待还分期",cash(summary,"pending_installment_cents"),"总欠款",cash(summary,"total_debt_cents"),"储值余额",cash(summary,"total_prepaid_balance_cents"));});
  a.loadGet(query,r->{a.heading(a.body,"流水");transactions(array(r,"transactions"),0);});}
  void ledgerAi(boolean image){if(image){a.confirm("静态图片会上传至托管。仅用于识别、不保存原图时，请使用智能记录。",()->pickUpload("/ledger/ai/parse-image","image/*",true,50L*1024*1024,r->txEdit(null,r)));return;}new QuickEntry(a).open("");}
 void txDetail(JSONObject j){a.page("流水详情");LinearLayout c=a.card(a.body);a.line(c,first(j,"title","category_name"),21,true);a.line(c,money(j.optLong("amount_cents")),28,true);a.line(c,s(j,"occurred_at")+"  "+s(j,"occurred_time"),14,false);a.line(c,s(j,"note"),16,true);a.line(c,first(j,"account_name","prepaid_card_name")+" · "+s(j,"category_name"),14,false);photos(c,array(j,"attachments"));a.actions(a.body,"编辑",()->txEdit(j,null),"返回",this::refresh);a.action(a.body,"删除流水",false,()->remove("删除这条流水？","/ledger/transactions/"+id(j),null,this::refresh));}
 String[] choices(JSONArray rows,boolean none,String field){ArrayList<String> s=new ArrayList<>();if(none)s.add("不选择");for(int i=0;i<rows.length();i++){JSONObject r=rows.optJSONObject(i);s.add(r==null?"":first(r,field,"name","id"));}return s.toArray(new String[0]);}
 int choice(JSONArray rows,String id){for(int i=0;i<rows.length();i++){JSONObject j=rows.optJSONObject(i);if(j!=null&&id.equals(s(j,"id")))return i+1;}return 0;}
 Object selected(JSONArray rows,Spinner s){int i=s.getSelectedItemPosition()-1;JSONObject j=rows.optJSONObject(i);return j==null?JSONObject.NULL:str(j,"id");}
 void txEdit(JSONObject old,JSONObject result){txEdit(old,result,null);}
 void txEdit(JSONObject old,JSONObject result,QuickEntry queue){if(ledgerData.length()==0){a.pageRead(()->api.get("/ledger/bootstrap"),r->{if(r.length()==0){a.toast("账户数据为空，请刷新后重试");return;}ledgerData=r;txEdit(old,result,queue);});return;}JSONObject j=old!=null?old:result==null?new JSONObject():item(result,"draft");MainActivity.Form f=a.new Form();if(result!=null){
   if(!str(result,"ai_raw").isEmpty()&&!result.has("attachment"))a.line(f.content,"原文 · "+str(result,"ai_raw"),14,false);
   if(result.optJSONObject("attachment")!=null)photos(f.content,new JSONArray().put(result.optJSONObject("attachment")));
   if(!str(result,"warning").isEmpty())a.line(f.content,str(result,"warning"),14,true);
   JSONArray warnings=array(j,"warnings");
   for(int i=0;i<warnings.length();i++)a.line(f.content,warnings.optString(i),14,true);
  }
  String[] codes={"expense","income","transfer","prepaid_topup","prepaid_spend"},titles={"支出","收入","转账","储值卡充值","储值卡消费"};String tx=first(j,"tx_type");int ti=Math.max(0,Arrays.asList(codes).indexOf(tx));Spinner kind=f.select("类型",titles,ti);if(old!=null)kind.setEnabled(false);EditText title=f.field("标题",s(j,"title"),false),amount=f.field("金额",j.has("amount_cents")?dec(j.optLong("amount_cents")):s(j,"amount"),false),date=f.field("日期",first(j,"occurred_at").isEmpty()?MainActivity.today():s(j,"occurred_at"),false),time=f.field("时间",first(j,"occurred_time").isEmpty()?new SimpleDateFormat("HH:mm",Locale.US).format(new Date()):s(j,"occurred_time"),false),note=f.field("备注",s(j,"note"),true);JSONArray accounts=array(ledgerData,"accounts"),cats=array(ledgerData,"categories"),cards=array(ledgerData,"prepaid_cards");Spinner account=f.select("账户",choices(accounts,true,"name"),choice(accounts,s(j,"account_id"))),to=f.select("转入账户",choices(accounts,true,"name"),choice(accounts,s(j,"to_account_id"))),cat=f.select("分类",choices(cats,true,"name"),choice(cats,s(j,"category_id"))),card=f.select("储值卡",choices(cards,true,"name"),choice(cards,s(j,"prepaid_card_id")));EditText deduct=f.field("储值卡减免",dec(j.optLong("prepaid_deduct_cents")),false),bonus=f.field("充值赠送",dec(j.optLong("bonus_cents")),false);f.show(result==null?(old==null?"新增流水":"编辑流水"):"AI 草稿 · 请核对","保存",()->{JSONObject b=obj("tx_type",codes[kind.getSelectedItemPosition()],"title",value(title),"amount_cents",cents(value(amount)),"occurred_at",value(date),"occurred_time",value(time),"note",value(note),"account_id",selected(accounts,account),"to_account_id",selected(accounts,to),"category_id",selected(cats,cat),"prepaid_card_id",selected(cards,card),"prepaid_deduct_cents",cents(value(deduct)),"bonus_cents",cents(value(bonus)));if(result!=null){b.put("ai_raw",s(result,"ai_raw"));JSONObject att=result.optJSONObject("attachment");if(att!=null)b.put("attachments",new JSONArray().put(att));}return b;},b->{if(queue!=null)queue.saving();a.run(()->old==null?api.post("/ledger/transactions",b):api.patch("/ledger/transactions/"+id(old),b),r->{a.toast("已保存");refresh();if(queue!=null)queue.saved();},()->{if(queue!=null)queue.reset();});});}
 void ledgerAccounts(){a.page("账户与储值卡");a.actions(a.body,"新增账户",()->accountEdit(null),"新增储值卡",()->cardEdit(null));a.load(()->obj("accounts",array(api.get("/ledger/accounts"),"accounts"),"cards",array(api.get("/ledger/prepaid-cards"),"cards")),r->{a.heading(a.body,"账户");list(a.body,array(r,"accounts"),j->a.listItem(a.body,s(j,"name"),cash(j,"balance_cents"),()->accountEdit(j)));a.heading(a.body,"储值卡");list(a.body,array(r,"cards"),j->a.listItem(a.body,s(j,"name"),cash(j,"balance_cents"),()->cardEdit(j)));});}
 void accountEdit(JSONObject j){JSONObject x=j==null?new JSONObject():j;MainActivity.Form f=a.new Form();EditText name=f.field("账户名称",s(x,"name"),false),balance=f.field("初始余额",dec(x.optLong("initial_balance_cents")),false);CheckBox archived=f.check("归档",x.optInt("archived")==1);f.show(j==null?"新增账户":"编辑账户","保存",()->obj("name",value(name),"initial_balance_cents",cents(value(balance)),"archived",archived.isChecked()),b->a.run(()->j==null?api.post("/ledger/accounts",b):api.patch("/ledger/accounts/"+id(j),b),r->ledgerAccounts()));}
 void cardEdit(JSONObject j){JSONObject x=j==null?new JSONObject():j;MainActivity.Form f=a.new Form();EditText name=f.field("储值卡名称",s(x,"name"),false),balance=f.field("初始余额",dec(x.optLong("initial_balance_cents")),false),note=f.field("备注",s(x,"note"),true);f.show(j==null?"新增储值卡":"编辑储值卡","保存",()->obj("name",value(name),"initial_balance_cents",cents(value(balance)),"note",value(note)),b->a.run(()->j==null?api.post("/ledger/prepaid-cards",b):api.patch("/ledger/prepaid-cards/"+id(j),b),r->ledgerAccounts()));}
 void ledgerTools(){menu("记账工具",new String[]{"本月统计","分期台账","新增分类","运行备份","导出流水"},n->{switch(n){case 0:a.pageRead(()->api.get("/ledger/stats?month="+path(ledgerMonth)),this::ledgerReport);break;case 1:a.pageRead(()->api.get("/ledger/debt/overview"),r->statsPage("分期台账",r));break;case 2:MainActivity.Form f=a.new Form();EditText name=f.field("分类名称","",false);Spinner kind=f.select("类型",new String[]{"支出","收入"},0);f.show("新增分类","保存",()->obj("name",value(name),"kind",kind.getSelectedItemPosition()==0?"expense":"income"),b->mutate(()->api.post("/ledger/categories",b)));break;case 3:a.confirm("立即备份记账数据？",()->mutate(()->api.post("/ledger/backups/run",obj())));break;case 4:export("ledger");}});}
 void statsPage(String title,JSONObject data){a.page(title);renderStats(a.body,data,0);}
 void renderStats(LinearLayout parent,JSONObject r,int depth){if(depth>2)return;Iterator<String> keys=r.keys();while(keys.hasNext()){String k=keys.next();Object v=r.opt(k);if(v==null||v==JSONObject.NULL||k.equals("ok")||k.equals("id"))continue;if(v instanceof JSONObject){LinearLayout c=a.card(parent);a.line(c,k,14,true);renderStats(c,(JSONObject)v,depth+1);}else if(v instanceof JSONArray){JSONArray items=(JSONArray)v;if(items.length()>0){LinearLayout c=a.card(parent);a.line(c,k,14,true);for(int i=0;i<Math.min(items.length(),40);i++){JSONObject j=items.optJSONObject(i);if(j!=null)renderStats(c,j,depth+1);}}}else a.line(parent,k.replace("_cents","")+"  "+(k.endsWith("_cents")&&v instanceof Number?money(((Number)v).longValue()):v),13,false);}}
 // 番茄钟 · local clock is independent of page navigation.
 JSONObject timer;TextView timerLabel;FocusDial dial;boolean ticking=false,finishingTimer=false;
 void restoreTimer(){if(timer==null){try{var pref=a.getPreferences(0);String key="active_timer:"+api.ORIGIN;
 if(api.ORIGIN.equals(BuildConfig.IRIN_ORIGIN)&&pref.contains("active_timer"))pref.edit().putString(key,pref.getString("active_timer","{}")).remove("active_timer").apply();
 timer=new JSONObject(pref.getString(key,"{}"));}catch(Exception e){timer=new JSONObject();}}}
 void saveTimer(){Signals.timer(a,this);a.getPreferences(0).edit().putString("active_timer:"+api.ORIGIN,timer.toString()).apply();}
 long remaining(){restoreTimer();long planned=timer.optLong("planned_seconds");if(s(timer,"id").isEmpty())return 25*60;long elapsed=timer.optLong("elapsed_before");if(!timer.optBoolean("paused"))elapsed+=Math.max(0,(System.currentTimeMillis()-timer.optLong("running_since"))/1000);return Math.max(0,planned-elapsed);}
 void tick(){if(ticking)return;ticking=true;a.handler.post(new Runnable(){public void run(){if(a.isDestroyed()||a.modules!=Modules.this||!api.loggedIn()){ticking=false;return;}restoreTimer();long n=remaining();if(dial!=null&&dial.isAttachedToWindow())dial.progress(n,timer.optLong("planned_seconds",1500));if(timerLabel!=null&&timerLabel.isAttachedToWindow())timerLabel.setText(String.format(Locale.US,"%02d:%02d",n/60,n%60));if(!s(timer,"id").isEmpty()&&n<=0&&!finishingTimer&&api.loggedIn())endTimer(true);if(!a.isDestroyed()&&a.modules==Modules.this&&api.loggedIn()&&(!s(timer,"id").isEmpty()||"pomodoro".equals(a.current))){a.handler.postDelayed(this,500);}else ticking=false;}});}
 void pomodoro(){restoreTimer();LinearLayout timerCard=a.card(a.body);timerLabel=a.text(String.format(Locale.US,"%02d:%02d",remaining()/60,remaining()%60),48,a.accent,true);timerLabel.setGravity(Gravity.CENTER);timerLabel.setTypeface(a.song,Typeface.BOLD);
  String mode=s(timer,"id").isEmpty()?"准备专注":timer.optBoolean("paused")?"已暂停":"focus".equals(s(timer,"type"))?"专注中":"休息中";
  dial=new FocusDial(a,timerLabel,mode);dial.progress(remaining(),timer.optLong("planned_seconds",1500));
  timerCard.addView(dial,-1,-2);a.gap(timerCard,Design.EDGE);if(s(timer,"id").isEmpty()){a.actions(timerCard,"开始专注",()->startTimerForm("focus"),"休息",()->menu("休息类型",new String[]{"短休息","长休息"},n->startTimerForm(n==0?"short_break":"long_break")));}else{a.actions(timerCard,timer.optBoolean("paused")?"继续":"暂停",()->{if(timer.optBoolean("paused")){try{timer.put("paused",false);timer.put("running_since",System.currentTimeMillis());}catch(Exception ignored){}}else{long elapsed=timer.optLong("planned_seconds")-remaining();try{timer.put("paused",true);timer.put("elapsed_before",elapsed);}catch(Exception ignored){}}saveTimer();refresh();},"结束",()->a.confirm("结束本次计时？",()->endTimer(false)));}tick();
  a.actions(a.body,"统计",()->a.pageRead(()->api.get("/pomodoro/stats/summary?today="+MainActivity.today()),r->{a.page("专注统计");JSONObject d=item(r,"summary");metrics(a.body,"本周分钟",""+d.optLong("week_seconds")/60,"本月分钟",""+d.optLong("month_seconds")/60,"累计分钟",""+d.optLong("all_seconds")/60);a.line(a.body,"累计完成 "+s(d,"all_count")+" 次专注",16,true);}),"设置",this::pomSettings);
  LinearLayout stats=a.col();a.body.addView(stats);a.loadGet("/pomodoro/stats/summary?today="+MainActivity.today(),r->{JSONObject d=item(r,"summary");metrics(stats,"今日目标",s(d,"today_count")+"/"+s(d,"daily_goal_count"),"专注分钟",""+d.optLong("today_seconds")/60,"连续天数",s(d,"streak"));});
  a.actions(a.body,"筛选记录",()->fields("专注记录",focusFilter,new String[]{"开始日期 YYYY-MM-DD","结束日期 YYYY-MM-DD","标签"}),"导出记录",()->export("pomodoro"));reset(focusFilter);sessions("");
 }
 void startTimerForm(String type){a.pageRead(()->api.get("/pomodoro/settings"),r->{pomSettings=item(r,"settings");MainActivity.Form f=a.new Form();int minutes=pomSettings.optInt(type.equals("focus")?"focus_minutes":type.equals("short_break")?"short_break_minutes":"long_break_minutes",type.equals("focus")?25:5);EditText min=f.field("分钟",String.valueOf(minutes),false),tag=f.field("标签","",false),note=f.field("备注","",true);f.show("开始计时","开始",()->{int n=Integer.parseInt(value(min));if(n<1||n>180)throw new IllegalArgumentException("分钟数须为 1–180");long now=System.currentTimeMillis();return obj("id",uid(),"type",type,"status","in_progress","planned_seconds",n*60,"actual_seconds",0,"started_at",now,"local_date",MainActivity.today(),"tag",value(tag),"note",value(note),"client_updated_at",now);},b->a.run(()->api.post("/pomodoro/sessions",b),x->{timer=b;timer.put("running_since",System.currentTimeMillis());timer.put("elapsed_before",0);timer.put("paused",false);saveTimer();refresh();}));});}
 void endTimer(boolean complete){if(finishingTimer||s(timer,"id").isEmpty())return;if(complete)Signals.finished(a);finishingTimer=true;String id=s(timer,"id");long planned=timer.optLong("planned_seconds"),actual=planned-remaining(),now=System.currentTimeMillis();JSONObject payload=obj("status",complete?"completed":"aborted","actual_seconds",complete?planned:actual,"ended_at",now,"client_updated_at",now);a.run(()->api.patch("/pomodoro/sessions/"+path(id),payload),r->{timer=new JSONObject();saveTimer();finishingTimer=false;a.toast(complete?"番茄完成":"已保存记录");if("pomodoro".equals(a.current))refresh();},()->{finishingTimer=false;if(complete)try{timer.put("paused",true);timer.put("elapsed_before",planned-1);saveTimer();}catch(Exception ignored){}});}
 void pomSettings(){a.pageRead(()->api.get("/pomodoro/settings"),r->{JSONObject j=item(r,"settings");MainActivity.Form f=a.new Form();EditText focus=f.field("专注分钟",s(j,"focus_minutes"),false),shortB=f.field("短休息分钟",s(j,"short_break_minutes"),false),longB=f.field("长休息分钟",s(j,"long_break_minutes"),false),goal=f.field("每日目标",s(j,"daily_goal_count"),false),interval=f.field("长休息间隔",s(j,"long_break_interval"),false);CheckBox sound=f.check("声音提醒",j.optInt("sound_enabled")==1),auto=f.check("自动开始休息",j.optInt("auto_start_break")==1);f.show("番茄钟设置","保存",()->obj("focus_minutes",Integer.parseInt(value(focus)),"short_break_minutes",Integer.parseInt(value(shortB)),"long_break_minutes",Integer.parseInt(value(longB)),"daily_goal_count",Integer.parseInt(value(goal)),"long_break_interval",Integer.parseInt(value(interval)),"sound_enabled",sound.isChecked()?1:0,"auto_start_break",auto.isChecked()?1:0),b->mutate(()->api.put("/pomodoro/settings",b)));});}
 void sessionDetail(JSONObject j){a.page("专注记录");LinearLayout c=a.card(a.body);a.line(c,j.optInt("actual_seconds")/60+" 分钟",30,true);a.line(c,s(j,"local_date")+" · "+s(j,"status"),14,false);a.line(c,s(j,"tag")+"  "+s(j,"note"),16,true);a.actions(a.body,"编辑复盘",()->{MainActivity.Form f=a.new Form();EditText tag=f.field("标签",s(j,"tag"),false),note=f.field("复盘",s(j,"note"),true);f.show("编辑复盘","保存",()->obj("tag",value(tag),"note",value(note),"client_updated_at",System.currentTimeMillis()),b->mutate(()->api.patch("/pomodoro/sessions/"+id(j),b)));},"添加图片",()->pickUpload("/pomodoro/sessions/"+id(j)+"/images","image/*",false,20L*1024*1024,r->{a.toast("图片已添加");refresh();}));mediaList(array(j,"images"),null);a.action(a.body,"删除记录",false,()->remove("删除计时记录？","/pomodoro/sessions/"+id(j),null,this::refresh));a.action(a.body,"导出",false,()->export("pomodoro"));}
 // 倒数日
 void countdown(){new Planner(a).smartButton();a.actions(a.body,"添加倒数日",()->eventEdit(null),eventModes[mode],()->menu("筛选",eventModes,i->{mode=i;refresh();}));a.loadGet("/countdown/events",r->list(a.body,filtered(array(r,"events"),j->mode==0||(days(s(j,"target_date"),"yearly".equals(s(j,"repeat")))>=0)==(mode==1)),j->{LinearLayout c=a.card(a.body);a.line(c,(j.optInt("pinned")==1?"置顶  ·  ":"")+s(j,"title")+("yearly".equals(s(j,"repeat"))?"    每年":""),18,true);long days=days(s(j,"target_date"),"yearly".equals(s(j,"repeat")));c.addView(a.text(days==0?"今天":days>0?"还有 "+days+" 天":"已过 "+(-days)+" 天",29,a.accent,true));a.gap(c,Design.CONTROL_GAP);a.line(c,s(j,"target_date")+"  "+s(j,"note"),13,false);c.setOnClickListener(v->eventDetail(j));}));}
 long days(String date,boolean yearly){try{SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd",Locale.US);fmt.setTimeZone(TimeZone.getTimeZone("UTC"));Calendar now=Calendar.getInstance(TimeZone.getTimeZone("UTC")),target=Calendar.getInstance(TimeZone.getTimeZone("UTC"));now.setTime(fmt.parse(MainActivity.today()));target.setTime(fmt.parse(date));if(yearly){target.set(Calendar.YEAR,now.get(Calendar.YEAR));if(target.before(now))target.add(Calendar.YEAR,1);}return (target.getTimeInMillis()-now.getTimeInMillis())/86400000L;}catch(Exception e){return 0;}}
 void eventEdit(JSONObject old){JSONObject j=old==null?new JSONObject():old;MainActivity.Form f=a.new Form();EditText title=f.field("事件名称",s(j,"title"),false),date=f.field("目标日期 YYYY-MM-DD",first(j,"target_date").isEmpty()?MainActivity.today():s(j,"target_date"),false),note=f.field("备注",s(j,"note"),true);CheckBox yearly=f.check("每年重复","yearly".equals(s(j,"repeat"))),pin=f.check("置顶",j.optInt("pinned")==1);f.show(old==null?"添加倒数日":"编辑倒数日","保存",()->obj("title",value(title),"target_date",value(date),"note",value(note),"repeat",yearly.isChecked()?"yearly":"none","pinned",pin.isChecked()),b->mutate(()->old==null?api.post("/countdown/events",b):api.put("/countdown/events/"+id(j),b)));}
 void eventDetail(JSONObject j){a.page(s(j,"title"));LinearLayout c=a.card(a.body);a.line(c,s(j,"target_date"),18,true);a.line(c,s(j,"note"),16,false);a.actions(a.body,"添加评论",()->commentEdit(j,null,null),"编辑倒数日",()->eventEdit(j));a.action(a.body,"删除倒数日",false,()->remove("删除倒数日及其评论？","/countdown/events/"+id(j),null,this::refresh));a.heading(a.body,"评论");comments(j,0);} void comments(JSONObject j,int off){a.loadGet("/countdown/events/"+id(j)+"/comments?offset="+off,r->{list(a.body,array(r,"comments"),x->{LinearLayout cc=a.card(a.body);a.line(cc,s(x,"content"),15,true);a.line(cc,date(x,"created_at"),12,false);JSONArray images=array(x,"images");photos(cc,images);cc.setOnClickListener(v->menu("评论",new String[]{"编辑","查看图片链接","删除"},n->{if(n==0)commentEdit(j,x,null);if(n==1){StringBuilder b=new StringBuilder();for(int i=0;i<images.length();i++)b.append(s(images.optJSONObject(i),"url")).append("\n");a.copy(b.toString());}if(n==2)remove("删除评论？","/countdown/events/"+id(j)+"/comments/"+id(x),null,()->eventDetail(j));}));});if(UiState.nextOffset(off,r.optInt("next_offset",-1)))append("更多评论",()->comments(j,r.optInt("next_offset")));});}
 void commentEdit(JSONObject event,JSONObject old,JSONArray attached){JSONObject j=old==null?new JSONObject():old;JSONArray ids=attached==null?new JSONArray():attached;if(attached==null){JSONArray imgs=array(j,"images");for(int i=0;i<imgs.length();i++){JSONObject v=imgs.optJSONObject(i);if(v!=null)ids.put(s(v,"md5"));}}MainActivity.Form f=a.new Form();EditText t=f.field("评论",s(j,"content"),true);a.line(f.content,"已选照片："+ids.length(),13,false);a.action(f.content,"添加照片",false,()->pickUpload("/countdown/events/"+id(event)+"/comment-images","image/*",false,20L*1024*1024,r->{String md5=s(item(r,"image"),"md5");if(!md5.isEmpty()&&ids.length()<9){ids.put(md5);a.toast("照片已添加，保存评论即可");}}));f.show("评论","保存",()->obj("id",old==null?uid():s(j,"id"),"content",t.getText().toString(),"images",ids),b->a.run(()->old==null?api.post("/countdown/events/"+id(event)+"/comments",b):api.put("/countdown/events/"+id(event)+"/comments/"+id(j),b),r->eventDetail(event)));}
 // 记事本
 void notes(){a.actions(a.body,"新建笔记",()->noteEdit(null),notesTrash?"返回笔记":"回收站",()->{notesTrash=!notesTrash;refresh();});a.actions(a.body,notesQ.isEmpty()?"搜索":notesQ,()->search("搜索笔记",notesQ,q->{notesQ=q;refresh();}),"导出",()->export("notes"));a.action(a.body,noteFilter[0].isEmpty()?"按标签筛选":"标签  ·  "+noteFilter[0],false,()->fields("笔记",noteFilter,new String[]{"标签"}));reset(noteFilter);notesPage(0);}
 void notesPage(int off){a.loadGet("/notes/notes?limit=60&offset="+off+params(noteFilter,"tag")+(notesTrash?"&trashed=1":"")+(notesQ.isEmpty()?"":"&q="+path(notesQ)),r->{list(a.body,array(r,"notes"),j->a.listItem(a.body,(j.optInt("is_pinned")==1?"置顶  ·  ":"")+first(j,"display_title","title"),date(j,"updated_at")+"  "+brief(first(j,"excerpt","preview","content"))+"  "+join(array(j,"tags")),()->a.pageRead(()->api.get("/notes/notes/"+id(j)),d->noteDetail(item(d,"note")))));if(UiState.nextOffset(off,r.optInt("next_offset",-1)))append("加载更多",()->notesPage(r.optInt("next_offset")));});}
 void noteDetail(JSONObject j){a.page(first(j,"display_title","title"));LinearLayout c=a.card(a.body);a.line(c,date(j,"updated_at")+"  ·  版本 "+s(j,"version"),13,false);TextView prose=a.text(s(j,"content"),16,a.ink,false);prose.setTextIsSelectable(true);prose.setLineSpacing(a.dp(5),1.1f);c.addView(prose);a.line(c,join(array(j,"tags")),13,false);a.actions(a.body,"复制正文",()->a.copy(s(j,"content")),"Markdown 预览",()->a.notebook=new NoteEditor(this,j,true));if(notesTrash){a.action(a.body,"恢复笔记",true,()->mutate(()->api.post("/notes/notes/"+id(j)+"/restore",obj("base_version",j.optInt("version"),"mutation_id",uid()))));return;}a.actions(a.body,"编辑",()->noteEdit(j),"历史版本",()->a.pageRead(()->api.get("/notes/notes/"+id(j)+"/revisions"),r->revisions(j,array(r,"revisions"))));mediaList(array(j,"images"),null);a.action(a.body,"移至回收站",false,()->remove("将笔记移至回收站？","/notes/notes/"+id(j),obj("base_version",j.optInt("version"),"mutation_id",uid()),this::refresh));}
 void noteEdit(JSONObject old){a.notebook=new NoteEditor(this,old,false);}
 void revisions(JSONObject note,JSONArray revisions){a.page("历史版本");list(a.body,revisions,j->a.listItem(a.body,"版本 "+j.optInt("version"),s(j,"preview"),()->a.pageRead(()->api.get("/notes/notes/"+id(note)+"/revisions/"+id(j)),r->{JSONObject v=item(r,"revision");new AlertDialog.Builder(a).setTitle(first(v,"title","version")).setMessage(s(v,"content")).setNegativeButton("关闭",null).setPositiveButton("恢复",(d,n)->a.confirm("恢复此历史版本？",()->a.run(()->api.post("/notes/notes/"+id(note)+"/revisions/"+id(j)+"/restore",obj("base_version",note.optInt("version"),"mutation_id",uid())),updated->noteDetail(item(updated,"note"))))).show();})));}
 // 私有云盘
 void drive(){

  a.actions(a.body,"上传文件",()->a.pick("*/*",true,u->a.stage(u,null)),"新建文件夹",()->{MainActivity.Form f=a.new Form();EditText name=f.field("文件夹名称","",false);f.show("新建文件夹","创建",()->obj("name",value(name),"parent_id",folder),b->mutate(()->api.post("/drive/folders",b)));});
  a.actions(a.body,driveQuery.isEmpty()?"搜索":driveQuery,()->search("搜索云盘",driveQuery,q->{driveQuery=q;driveView=q.isEmpty()?"files":"search";refresh();}),"其他入口",()->menu("云盘",new String[]{"全部文件","最近文件","收藏","回收站","分享管理","容量"},n->{if(n>=4){if(n==4)shares();else a.pageRead(()->api.get("/drive/stats"),this::driveStats);return;}driveView=new String[]{"files","recent","starred","trash"}[n];driveQuery="";folder=null;folderHistory.clear();refresh();}));
  if(!a.inbox.items().isEmpty())a.action(a.body,"继续上传",true,a::sharePage);if(folder!=null)a.action(a.body,"返回上一级",false,()->{driveBack();});
  a.actions(a.body,sortNames[sort],()->menu("排序",sortNames,n->{sort=n;refresh();}),fileNames[fileType],()->menu("文件类型",fileNames,n->{fileType=n;refresh();}));
  LinearLayout cap=a.col();a.body.addView(cap);a.loadGet("/drive/stats",d->{LinearLayout c=a.card(cap);a.line(c,MainActivity.bytes(d.optLong("used"))+"   /   "+MainActivity.bytes(d.optLong("quota"))+"      "+s(d,"files")+" 个文件",13,true);bar(c,d.optLong("used"),d.optLong("quota"));c.setOnClickListener(v->driveStats(d));});drivePage(0);
 }
 boolean driveBack(){
  if(folder==null)return false;
  FolderState state=folderHistory.isEmpty()?new FolderState(null,"files","",0):folderHistory.remove(folderHistory.size()-1);
  folder=state.id();driveView=state.view();driveQuery=state.query();a.pulse();refresh();a.restorePosition(state.y());return true;
 }
 void openGroup(JSONArray rows,JSONObject selected,boolean drive){
  ArrayList<String> urls=new ArrayList<>();int index=0;
  for(int i=0;i<rows.length();i++){
   JSONObject j=rows.optJSONObject(i);if(j==null)continue;
   if(drive?!FileBadge.photo(j):!"image".equals(s(j,"kind")))continue;
   String url=drive?"/drive/nodes/"+id(j)+"/download":s(j,"url");if(url.isEmpty())continue;
   if(j==selected)index=urls.size();urls.add(url);
  }
  if(!urls.isEmpty())new PhotoViewer(a,urls,index,drive?Collections.emptyMap():galleryLinks(rows),!drive);
 }
  void drivePage(int offset){String p="/drive/list?sort="+new String[]{"name","date","size"}[sort]+"&type="+new String[]{"","folder","image","video","audio","text","application"}[fileType]+"&view="+path(driveView)+"&offset="+offset+(folder!=null?"&parent="+path(folder):"")+(driveQuery.isEmpty()?"":"&q="+path(driveQuery));a.loadGet(p,r->{if(offset==0){String bread=join(array(r,"path"));if(!bread.isEmpty())a.line(a.body,"云盘 / "+bread,14,true);}list(a.body,array(r,"items"),j->{boolean isFolder="folder".equals(s(j,"kind"));LinearLayout row=a.card(a.body);LinearLayout h=a.row();h.addView(new FileBadge(a,j),new LinearLayout.LayoutParams(a.dp(46),a.dp(46)));a.hgap(h,Design.CONTROL_GAP);LinearLayout info=a.col();TextView title=a.text(s(j,"name"),16,a.ink,true);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);title.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);info.addView(title);a.gap(info,Design.TIGHT);a.line(info,(j.optBoolean("starred")?"★  ":"")+(isFolder?"文件夹":MainActivity.bytes(j.optLong("size")))+" · "+date(j,"updated_at"),12,false);a.line(info,s(j,"note")+"  "+join(array(j,"tags")),13,false);h.addView(info,new LinearLayout.LayoutParams(0,-2,1));TextView more=a.button("•••",false,()->driveDetail(j));more.setContentDescription("更多操作");more.setMinWidth(a.dp(48));more.setPadding(0,0,0,0);more.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);h.addView(more);row.addView(h);row.setOnClickListener(v->{if(isFolder&&!"trash".equals(driveView)){folderHistory.add(new FolderState(folder,driveView,driveQuery,a.pages.getScrollY()));a.pulse();folder=s(j,"id");driveView="files";driveQuery="";refresh();}else if(!"trash".equals(driveView)&&FileBadge.photo(j))openGroup(array(r,"items"),j,true);else driveDetail(j);});});if(!r.isNull("next"))append("加载更多",()->drivePage(r.optInt("next")));});}
 void driveDetail(JSONObject j){String name=s(j,"name"),p="/drive/nodes/"+id(j);boolean isFolder="folder".equals(s(j,"kind"));if("trash".equals(driveView)){choose(name,new String[]{"恢复","彻底删除"},n->{if(n==0)mutate(()->api.post(p+"/restore",obj()));else remove("永久删除 "+name+"？此操作不可撤销。",p+"?permanent=1",null,this::refresh);});return;}
  ArrayList<String> labels=new ArrayList<>(Arrays.asList("重命名","编辑备注与标签",j.optBoolean("starred")?"取消收藏":"收藏","移动","复制","创建分享"));if(!isFolder){labels.add("下载文件");labels.add("提取直链");}labels.add("移至回收站");
  choose(name,labels.toArray(new String[0]),n->{switch(n){case 0:MainActivity.Form f=a.new Form();EditText v=f.field("名称",name,false);f.show("重命名","保存",()->obj("name",value(v)),b->mutate(()->api.patch(p,b)));break;case 1:MainActivity.Form g=a.new Form();EditText note=g.field("备注",s(j,"note"),true),tags=g.field("标签",join(array(j,"tags")).replace(" · ",","),false);g.show("详细信息","保存",()->obj("note",value(note),"tags",tags(value(tags))),b->mutate(()->api.patch(p,b)));break;case 2:mutate(()->api.patch(p,obj("starred",!j.optBoolean("starred"))));break;case 3:a.chooseFolder(null,"云盘根目录",(dest,label)->a.confirm("移动到 "+label+"？",()->mutate(()->api.patch(p,obj("parent_id",dest)))));break;case 4:a.chooseFolder(null,"云盘根目录",(dest,label)->a.confirm("复制到 "+label+"？",()->mutate(()->api.post(p+"/copy",obj("parent_id",dest)))));break;case 5:newShare(j);break;default:if(!isFolder&&n==6)DriveDownloads.start(a,new DriveDownloads.Job(j));else if(!isFolder&&n==7)directLink(j);else remove("移至回收站？",p,null,this::refresh);}});
 }
 void driveStats(JSONObject j){a.page("云盘容量");LinearLayout c=a.card(a.body);a.line(c,MainActivity.bytes(j.optLong("used"))+" / "+MainActivity.bytes(j.optLong("quota")),24,true);a.line(c,"上传预留 "+MainActivity.bytes(j.optLong("pending")),14,false);a.action(a.body,"调整容量上限",false,()->{MainActivity.Form f=a.new Form();EditText size=f.field("容量（GiB）",String.valueOf(j.optLong("quota")/(1024L*1024*1024)),false);f.show("调整容量","保存",()->obj("quota_bytes",Long.parseLong(value(size))*1024L*1024*1024),b->a.run(()->api.put("/drive/settings",b),this::driveStats));});}
 void directLink(JSONObject j){
  MainActivity.Form form=a.new Form();
  a.line(form.content,"拿到直链的人无需登录即可读取原文件，包括文件中的音视频。网址不含文件名和日期，可在分享管理中撤销。",15,false);
  EditText days=form.field("有效天数（1–365，留空永久）","7",false);
  form.show("提取直链","生成并复制",()->obj("target_id",s(j,"id"),"direct",true,"expires_days",value(days).isEmpty()?null:Integer.parseInt(value(days))),
   body->a.run(()->api.post("/drive/shares",body),r->{
    JSONObject share=item(r,"share");
    if(!share.optBoolean("direct"))throw new IOException("直链服务暂不可用");
    a.copy(share.getString("link"));
   }));
 }
 void newShare(JSONObject j){MainActivity.Form f=a.new Form();EditText password=f.field("提取码（可留空）","",false),days=f.field("有效天数（空=永久）","7",false),max=f.field("下载次数（空=不限）","",false);CheckBox preview=f.check("允许预览",true);f.show("创建分享","创建",()->obj("target_id",s(j,"id"),"password",value(password),"expires_days",value(days).isEmpty()?null:Integer.parseInt(value(days)),"max_downloads",value(max).isEmpty()?null:Integer.parseInt(value(max)),"allow_preview",preview.isChecked()),b->a.run(()->api.post("/drive/shares",b),r->{String link=s(item(r,"share"),"link");new AlertDialog.Builder(a).setTitle("分享已创建").setMessage(link).setNegativeButton("关闭",null).setNeutralButton("复制",(d,n)->a.copy(link)).setPositiveButton("分享",(d,n)->a.shareText(link)).show();}));}
 void shares(){a.page("分享管理");a.loadGet("/drive/shares",r->list(a.body,array(r,"shares"),j->a.listItem(a.body,(j.optBoolean("direct")?"直链 · ":"")+s(j,"name"),j.isNull("revoked_at")?"已下载 "+j.optInt("download_count")+" 次":"已撤销",()->menu("分享",new String[]{"复制链接","分享链接","访问记录","撤销"},n->{String link=s(j,"link");if(n==0)a.copy(link);if(n==1)a.shareText(link);if(n==2)a.pageRead(()->api.get("/drive/shares/"+id(j)+"/visits"),d->statsPage("访问记录",d));if(n==3)a.confirm("撤销这个分享？",()->a.run(()->api.delete("/drive/shares/"+id(j),null),d->shares()));}))));}
 // 托管
 void pics(){a.action(a.body,"HTML 网站托管",false,()->new SiteLibrary(a).open());a.actions(a.body,"上传图片 / 视频",()->a.pick("irin/media",true,uris->a.stage(uris,null)),picsQ.isEmpty()?"搜索":picsQ,()->search("搜索托管",picsQ,q->{picsQ=q;refresh();}));a.action(a.body,"格式与标签",false,()->fields("筛选托管",picFilter,new String[]{"格式，如 jpg","标签"}));reset(picFilter);picsPage(1);}
 JSONArray gallery=new JSONArray();
 boolean replayPics;
 final ArrayList<JSONObject> picturePages=new ArrayList<>();
 void picsPage(int page){
  int generation=a.epoch;
  if(page==1){gallery=new JSONArray();a.action(a.body,"批量复制直链",false,()->copyImages(gallery));}
  a.pages.setOnScrollChangeListener((View.OnScrollChangeListener)null);
  if(replayPics&&!picturePages.isEmpty()){
   for(int i=0;i<picturePages.size();i++)renderPictures(picturePages.get(i),i+1,generation);
   return;
  }
  a.loadGet("/pics/images?limit=36&page="+page+params(picFilter,"ext","tag")+(picsQ.isEmpty()?"":"&q="+path(picsQ)),r->{
   if(page==1)picturePages.clear();
   picturePages.add(r);
   renderPictures(r,page,generation);
  });
 }
 void renderPictures(JSONObject r,int page,int generation){
   JSONArray raw=array(r,"items"),rows=new JSONArray();
   Set<String> paired=new HashSet<>(galleryLinks(raw).values());
   for(int n=0;n<raw.length();n++){JSONObject item=raw.optJSONObject(n);if(item!=null&&!paired.contains(s(item,"url")))rows.put(item);}
   if(page==1&&rows.length()==0)a.empty(a.body,"暂无图片");
   int edge=Math.max(a.dp(104),Math.min(a.dp(280),(a.getResources().getDisplayMetrics().widthPixels-a.dp(40))/2));
   for(int i=0;i<rows.length();i+=2){
    LinearLayout row=a.row();a.body.addView(row);a.gap(a.body,Design.CONTROL_GAP);
    for(int k=i;k<i+2;k++){
     if(k!=i)a.hgap(row,Design.CONTROL_GAP);
     JSONObject j=rows.optJSONObject(k);if(j==null){a.weight(row,new Space(a));continue;}
     gallery.put(j);ImageView iv=new ImageView(a);iv.setScaleType(ImageView.ScaleType.CENTER_CROP);iv.setBackground(a.bg(a.soft,Design.RADIUS,false));iv.setClipToOutline(true);
     if(video(j)){iv.setImageResource(android.R.drawable.ic_media_play);iv.setScaleType(ImageView.ScaleType.CENTER);}
     else thumbnail(s(j,"url"),iv);
     iv.setContentDescription("查看媒体详情");iv.setOnClickListener(v->picDetail(j));FrameLayout cell=new FrameLayout(a);cell.addView(iv,-1,-1);
     if(j.optJSONObject("live")!=null){
      TextView label=a.text("◎ LIVE",12,Color.WHITE,true);label.setBackground(a.bg(0xaa392326,Design.RADIUS,false));label.setPadding(a.dp(8),a.dp(4),a.dp(8),a.dp(4));
      FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);lp.setMargins(a.dp(9),a.dp(9),0,0);cell.addView(label,lp);label.setOnClickListener(v->openGroup(gallery,j,false));
     }
     row.addView(cell,new LinearLayout.LayoutParams(0,edge,1));
    }
   }
   if(page==picturePages.size()&&rows.length()>0&&r.optBoolean("hasMore")){
    Runnable check=new Runnable(){boolean fetched;public void run(){
     if(!fetched&&generation==a.epoch&&a.pages.getHeight()>0&&a.body.getHeight()-a.pages.getScrollY()<a.pages.getHeight()+a.dp(360)){fetched=true;picsPage(page+1);}
    }};
    a.pages.setOnScrollChangeListener((v,x,y,ox,oy)->check.run());a.pages.postOnAnimation(()->a.pages.post(check));
   }
 }
 final java.util.concurrent.ExecutorService images=java.util.concurrent.Executors.newFixedThreadPool(3);
 final android.util.LruCache<String,Boolean> motionCache=new android.util.LruCache<>(512);
 final android.util.LruCache<String,Bitmap> thumbs=new android.util.LruCache<>(24*1024*1024){
  @Override protected int sizeOf(String key,Bitmap bmp){return bmp.getAllocationByteCount();}
 };
 Call imageCall(String url)throws Exception{
  if(url.matches("/drive/nodes/[A-Za-z0-9_-]+/download"))return api.http.newCall(api.request("GET",url,null));
  if(url.matches("/diary/api/media/[a-zA-Z0-9.]+"))return api.http.newCall(api.request("GET",url.replace("/diary/api/","/diary/"),null));
  URIcheck(url);return api.http.newCall(new Request.Builder().url(url).build());
 }
 void thumbnail(String url,ImageView image){
  int page=a.epoch;
  image.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
   public void onViewAttachedToWindow(View v){if(page==a.epoch)fetchPreview(url,image);}
   public void onViewDetachedFromWindow(View v){image.setImageDrawable(null);}
  });
  if(image.isAttachedToWindow())fetchPreview(url,image);
 }
 void fetchPreview(String url,ImageView image){
  Bitmap cached=thumbs.get(url);if(cached!=null){image.setImageBitmap(cached);return;}
  int gen=a.epoch;
  images.execute(()->{
   if(gen!=a.epoch||!image.isAttachedToWindow())return;
   try(FileInputStream source=original(url)){
    BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;BitmapFactory.decodeFileDescriptor(source.getFD(),null,opt);
    int w=opt.outWidth,h=opt.outHeight;if(w<=0||h<=0)return;
    int sample=1;while(w/sample>1800||(long)(w/sample)*(h/sample)>3500000)sample*=2;
    Bitmap bmp;
    if(h>2L*w||w>3L*h){
     BitmapRegionDecoder decoder;try(android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.dup(source.getFD())){decoder=BitmapRegionDecoder.newInstance(fd);}
     try{
      int right=Math.min(w,h*3),bottom=Math.min(h,w*2);
      opt.inSampleSize=1;while(right/opt.inSampleSize>1600||bottom/opt.inSampleSize>2400)opt.inSampleSize*=2;
      opt.inJustDecodeBounds=false;bmp=decoder.decodeRegion(new Rect(0,0,right,bottom),opt);
     }finally{decoder.recycle();}
    }else{opt.inSampleSize=sample;opt.inJustDecodeBounds=false;bmp=BitmapFactory.decodeFileDescriptor(source.getFD(),null,opt);}
    a.handler.post(()->{if(gen==a.epoch&&bmp!=null){thumbs.put(url,bmp);if(!image.isAttachedToWindow())return;image.setImageBitmap(bmp);Motion.reveal(image,0,.4f);}});
   }catch(Exception ignored){}
  });
 }
  void URIcheck(String url)throws Exception{java.net.URI u=java.net.URI.create(url),o=java.net.URI.create(api.ORIGIN);String host=o.getHost();String suffix=host.contains(".")?host.substring(host.indexOf('.')+1):host;if(!"https".equals(u.getScheme())||u.getUserInfo()!=null||u.getPort()!=-1||!("assets."+suffix).equals(u.getHost()))throw new IOException("不可信的图片域名");}
 void picDetail(JSONObject j){a.page("媒体详情");a.action(a.body,video(j)?"播放视频":j.optJSONObject("live")!=null?"查看原图与 Live 动态":"查看原图",true,()->{if(video(j))playVideo(s(j,"url"));else openGroup(gallery,j,false);});LinearLayout c=a.card(a.body);a.line(c,first(j,"original_name","key"),20,true);a.line(c,MainActivity.bytes(j.optLong("size"))+"  "+s(j,"mime_type"),14,false);a.line(c,date(j,"created_at"),13,false);a.line(c,s(j,"note"),15,true);a.line(c,join(array(j,"tags")),13,false);a.actions(a.body,"复制链接",()->a.copy(s(j,"url")),"分享链接",()->a.shareText(s(j,"url")));a.action(a.body,"复制 Markdown",false,()->a.copy(s(item(j,"formats"),"markdown")));a.action(a.body,"编辑信息",false,()->{MainActivity.Form f=a.new Form();EditText note=f.field("备注",s(j,"note"),true),tag=f.field("标签",join(array(j,"tags")).replace(" · ",","),false);f.show("编辑信息","保存",()->obj("note",value(note),"tags",tags(value(tag))),b->mutate(()->api.patch("/pics/images/"+path(s(j,"md5")),b)));});a.action(a.body,"删除媒体",false,()->remove("永久删除此媒体？引用该图片的内容可能受影响。","/pics/images/"+path(s(j,"md5")),null,this::refresh));}
 void mediaList(JSONArray imgs,java.util.function.Consumer<JSONObject> remove){photos(a.body,imgs);for(int i=0;i<imgs.length();i++){JSONObject j=imgs.optJSONObject(i);if(j!=null)a.listItem(a.body,first(j,"orig_filename","original_name","name","mime_type"),"图片附件",()->{if(remove==null)a.copy(s(j,"url"));else choose("图片",new String[]{"复制链接","移除图片"},n->{if(n==0)a.copy(s(j,"url"));else remove.accept(j);});});}}
 // 订阅管理
 void subscriptions(){new Planner(a).smartButton();
  a.actions(a.body,"新增会员",()->memberEdit(null),"费用与汇率",()->menu("订阅",new String[]{"费用统计","汇率","导出"},n->{if(n==0)a.pageRead(()->api.get("/subscriptions/members"),r->{a.page("费用统计");subscriptionSummary(item(r,"summary"));});if(n==1)rate();if(n==2)export("subscriptions");}));
  a.actions(a.body,memberSortNames[memberSort],()->menu("排序",memberSortNames,i->{memberSort=i;refresh();}),memberQuery.isEmpty()?"搜索会员":memberQuery,()->search("会员名称或平台",memberQuery,q->{memberQuery=q;refresh();}));
  a.loadGet("/subscriptions/members",r->{
   subscriptionSummary(item(r,"summary"));ArrayList<JSONObject> rows=new ArrayList<>();
   JSONArray data=array(r,"members");for(int i=0;i<data.length();i++){JSONObject j=data.getJSONObject(i);if((s(j,"name")+" "+s(j,"platform")).toLowerCase(Locale.ROOT).contains(memberQuery.toLowerCase(Locale.ROOT)))rows.add(j);}
   rows.sort((u,v)->{if(memberSort==1)return java.text.Collator.getInstance(Locale.CHINA).compare(s(u,"name"),s(v,"name"));if(memberSort>=2)return Double.compare(cost(v),cost(u));return Integer.compare(u.optInt("days_left",Integer.MAX_VALUE),v.optInt("days_left",Integer.MAX_VALUE));});
   if(rows.isEmpty())a.empty(a.body,"没有匹配的会员");
   for(JSONObject j:rows){JSONObject cur=item(j,"current");String expiry=s(j,"expiry_date");int left=j.optInt("days_left");
    LinearLayout c=a.card(a.body);pair(c,s(j,"name"),expiry.isEmpty()?"":left<0?"已过期":left==0?"今日到期":"剩 "+left+" 天");
    a.line(c,s(j,"platform")+"  "+(expiry.isEmpty()?"":"至 "+expiry),13,false);
    if(cur.length()>0)a.line(c,s(cur,"currency")+"  "+s(cur,"price")+"     月均 "+s(cur,"monthly_cost")+"     日均 "+s(cur,"daily_cost"),14,true);
    c.setOnClickListener(v->memberDetail(j));}
  });
 }
 void memberEdit(JSONObject old){JSONObject j=old==null?new JSONObject():old;MainActivity.Form f=a.new Form();EditText name=f.field("名称",s(j,"name"),false),platform=f.field("平台",s(j,"platform"),false),category=f.field("分类",s(j,"category"),false),owner=f.field("账号",s(j,"owner"),false),note=f.field("备注",s(j,"note"),true);CheckBox renew=f.check("自动续费",j.optInt("auto_renew")==1);f.show(old==null?"新增会员":"编辑会员","保存",()->obj("name",value(name),"platform",value(platform),"category",value(category),"owner",value(owner),"note",value(note),"auto_renew",renew.isChecked()),b->mutate(()->old==null?api.post("/subscriptions/members",b):api.patch("/subscriptions/members/"+id(j),b)));}
 void memberDetail(JSONObject j){a.page(s(j,"name"));LinearLayout c=a.card(a.body);a.line(c,first(j,"platform","category"),16,true);a.line(c,"到期："+s(j,"expiry_date"),16,false);a.line(c,s(j,"note"),14,false);a.actions(a.body,"添加续费记录",()->recordEdit(j,null),"编辑会员",()->memberEdit(j));a.action(a.body,"删除会员",false,()->remove("删除会员及其全部续费记录？","/subscriptions/members/"+id(j),null,this::refresh));a.heading(a.body,"续费记录");a.loadGet("/subscriptions/records?member_id="+id(j),r->list(a.body,array(r,"records"),record->a.listItem(a.body,s(record,"currency")+" "+s(record,"price"),s(record,"start_date")+" — "+s(record,"expiry_date"),()->menu("续费记录",new String[]{"续费","编辑","删除"},n->{if(n==0){a.confirm("按原周期生成一条续费记录？",()->a.run(()->api.post("/subscriptions/records/"+id(record)+"/renew",obj()),x->memberDetail(j)));}if(n==1)recordEdit(j,record);if(n==2)remove("删除这条记录？","/subscriptions/records/"+id(record),null,()->memberDetail(j));}))));}
 void recordEdit(JSONObject member,JSONObject old){JSONObject j=old==null?new JSONObject():old;String[] periods={"day","week","month","quarter","half_year","year","custom","lifetime"},labels={"日","周","月","季度","半年","年","自定义","永久"};MainActivity.Form f=a.new Form();EditText price=f.field("价格",s(j,"price").isEmpty()?"0":s(j,"price"),false),start=f.field("开始日期",s(j,"start_date").isEmpty()?MainActivity.today():s(j,"start_date"),false),expiry=f.field("到期日期（留空自动计算）",s(j,"expiry_date"),false),periodValue=f.field("自定义时长",s(j,"period_value").isEmpty()?"1":s(j,"period_value"),false),note=f.field("备注",s(j,"note"),true);Spinner currency=f.select("币种",new String[]{"CNY","USD"},"USD".equals(s(j,"currency"))?1:0),period=f.select("周期",labels,old==null?2:Math.max(0,Arrays.asList(periods).indexOf(s(j,"period"))));String[] units={"day","week","month","year"};Spinner unit=f.select("自定义单位",new String[]{"天","周","月","年"},Math.max(0,Arrays.asList(units).indexOf(s(j,"period_unit"))));f.show(old==null?"新增续费":"编辑续费","保存",()->{JSONObject b=obj("member_id",s(member,"id"),"price",Double.parseDouble(value(price)),"currency",currency.getSelectedItem().toString(),"period",periods[period.getSelectedItemPosition()],"period_value",Integer.parseInt(value(periodValue)),"period_unit",units[unit.getSelectedItemPosition()],"start_date",value(start),"note",value(note));if(!value(expiry).isEmpty())b.put("expiry_date",value(expiry));return b;},b->a.run(()->old==null?api.post("/subscriptions/records",b):api.patch("/subscriptions/records/"+id(j),b),r->memberDetail(member)));}
 void rate(){a.pageRead(()->api.get("/subscriptions/rate"),r->{JSONObject j=item(r,"fx");if(j.length()==0)j=r;MainActivity.Form f=a.new Form();EditText rate=f.field("USD → CNY",first(j,"rate"),false);f.show("手动汇率","保存",()->obj("rate",Double.parseDouble(value(rate))),b->mutate(()->api.put("/subscriptions/rate",b)));});}

 final String[] diaryFilters={"","",""},ledgerFilter={"","","",""},picFilter={"",""},noteFilter={""},focusFilter={"","",""};
 int mode,sort,fileType,memberSort;String memberQuery="";
 final String[] eventModes={"全部事件","即将到来","已过去"},sortNames={"按名称","最近更新","文件大小"},fileNames={"全部类型","文件夹","图片","视频","音频","文本","应用文件"},memberSortNames={"到期时间","会员名称","月均费用","日均费用"};
 double cost(JSONObject j){JSONObject c=item(j,"current");String k=memberSort==2?"monthly_cost":"daily_cost";return c.optDouble(k+"_cny",c.optDouble(k,0));}
 void subscriptionSummary(JSONObject d){
  JSONObject m=item(d,"monthly");LinearLayout c=a.banner("订阅  ·  月均费用","¥ "+s(m,"total_cny"));a.body.addView(c);a.gap(c,Design.CONTROL_GAP);
  c.addView(a.text("日均 ¥"+s(item(d,"daily"),"total_cny")+"     即将到期 "+array(d,"expiring_soon").length()+"     已过期 "+array(d,"expired").length(),14,Color.WHITE,false));
  if(m.optDouble("usd_original",0)>0)c.addView(a.text("美元 $"+s(m,"usd_original")+"    "+(m.isNull("rate")?"未折算":"汇率 "+s(m,"rate")),13,Color.WHITE,false));a.gap(a.body,Design.EDGE);
 }
 void copyImages(JSONArray rows){
  String[] labels=new String[rows.length()];boolean[] checked=new boolean[rows.length()];
  for(int i=0;i<labels.length;i++)labels[i]=first(rows.optJSONObject(i),"original_name","key");
  AlertDialog d=new AlertDialog.Builder(a).setTitle("选择图片或视频").setMultiChoiceItems(labels,checked,(x,i,b)->checked[i]=b).setNegativeButton("取消",null).setNeutralButton("全选",null).setPositiveButton("复制",(x,n)->{ArrayList<String> links=new ArrayList<>();for(int i=0;i<checked.length;i++)if(checked[i])links.add(s(rows.optJSONObject(i),"url"));if(!links.isEmpty())a.copy(String.join("\n",links));}).show();
  d.getListView().setVerticalScrollBarEnabled(false);d.getButton(-3).setOnClickListener(v->{Arrays.fill(checked,true);for(int i=0;i<checked.length;i++)d.getListView().setItemChecked(i,true);});
 }
 void pair(LinearLayout l,String key,String value){LinearLayout row=a.row();TextView name=a.text(key,15,a.ink,true);a.weight(row,name);a.hgap(row,Design.CONTROL_GAP);TextView val=a.text(value,16,a.accent,true);val.setMaxWidth(a.dp(164));row.addView(val);l.addView(row);a.gap(l,Design.CONTROL_GAP);}
 TextView[] metrics(LinearLayout parent,String... data){
  TextView[] values=new TextView[data.length/2];
  LinearLayout c=a.card(parent),r=a.row();c.addView(r);
  for(int i=0;i<data.length;i+=2){LinearLayout cell=a.col();cell.setGravity(Gravity.CENTER);a.weight(r,cell);TextView key=a.text(data[i],13,a.muted,false);key.setGravity(Gravity.CENTER);cell.addView(key,-1,-2);a.gap(cell,1);TextView val=a.text(data[i+1],18,a.accent,true);val.setGravity(Gravity.CENTER);val.setSingleLine();val.setAutoSizeTextTypeUniformWithConfiguration(10,18,1,android.util.TypedValue.COMPLEX_UNIT_SP);cell.addView(val,-1,a.dp(32));values[i/2]=val;}
  return values;
 }
 void bar(LinearLayout parent,long value,long total){
  FrameLayout track=new FrameLayout(a);track.setBackground(a.bg(a.soft,4,false));parent.addView(track,-1,a.dp(6));View fill=new View(a);fill.setBackground(a.bg(a.accent,4,false));track.addView(fill,-1,-1);fill.setPivotX(0);fill.setScaleX(0);fill.animate().scaleX(Math.min(1,Math.max(0,value/(float)Math.max(1,total)))).setInterpolator(Motion.EASE).setDuration(Motion.ARRIVE).start();a.gap(parent,Design.CONTROL_GAP);
 }
 void ledgerReport(JSONObject data){
  a.page("本月统计");JSONObject assets=item(data,"assets");LinearLayout c=a.banner("净资产",cash(assets,"net_worth_cents"));a.body.addView(c);a.gap(a.body,Design.GAP);
  metrics(a.body,"可用资金",cash(assets,"liquid_assets_cents"),"储值卡",cash(assets,"prepaid_balance_cents"),"负债",cash(assets,"total_debt_cents"));
  for(String key:new String[]{"expense_by_category","prepaid_spend_by_category"}){
   JSONArray rows=array(data,key);if(rows.length()==0)continue;LinearLayout group=a.card(a.body);a.heading(group,key.startsWith("expense")?"支出分布":"储值卡消费");long sum=0;
   for(int i=0;i<rows.length();i++)sum+=rows.optJSONObject(i).optLong("total_cents");
   for(int i=0;i<rows.length();i++){JSONObject j=rows.optJSONObject(i);pair(group,s(j,"name")+"  ·  "+s(j,"count")+" 笔",cash(j,"total_cents"));bar(group,j.optLong("total_cents"),sum);}
  }
  LinearLayout year=a.card(a.body);a.heading(year,"年度收支");JSONArray rows=array(data,"yearly_series");long max=1;
  for(int i=0;i<rows.length();i++)max=Math.max(max,rows.optJSONObject(i).optLong("expense_cents"));
  for(int i=0;i<rows.length();i++){JSONObject j=rows.optJSONObject(i);pair(year,s(j,"month"),cash(j,"expense_cents"));bar(year,j.optLong("expense_cents"),max);a.line(year,"收入 "+cash(j,"income_cents")+"    结余 "+money(j.optLong("income_cents")-j.optLong("expense_cents")),13,false);}
  LinearLayout accounts=a.card(a.body);a.heading(accounts,"账户余额");JSONArray ac=array(assets,"accounts");for(int i=0;i<ac.length();i++){JSONObject j=ac.optJSONObject(i);pair(accounts,s(j,"name"),cash(j,"balance_cents"));}
 }
 void transactions(JSONArray rows,int start){
  if(rows.length()==0)a.empty(a.body,"本月没有匹配的流水");
  for(int i=start;i<Math.min(start+24,rows.length());i++){JSONObject j=rows.optJSONObject(i);LinearLayout c=a.card(a.body);String type=s(j,"tx_type");String label=switch(type){case "income"->"收入";case "transfer"->"转账";case "prepaid_topup"->"充值";case "prepaid_spend"->"储值消费";case "installment_payment"->"分期还款";default->"支出";};
   pair(c,first(j,"title","category_name"),(type.equals("income")?"+ ":"")+cash(j,"amount_cents"));a.line(c,s(j,"occurred_at")+"  "+s(j,"occurred_time")+"   "+label+" · "+first(j,"account_name","prepaid_card_name")+"  "+s(j,"category_name"),13,false);a.line(c,s(j,"note"),14,false);c.setOnClickListener(v->txDetail(j));}
  if(start+24<rows.length()){TextView more=a.button("更多流水",false,()->{});a.body.addView(more,-1,-2);more.setOnClickListener(v->{a.body.removeView(v);transactions(rows,start+24);});}
 }
 void ledgerFilters(){
  if(ledgerData.length()==0){a.pageRead(()->api.get("/ledger/bootstrap?month="+path(ledgerMonth)),d->{if(d.length()==0){a.toast("账户数据为空，请刷新后重试");return;}ledgerData=d;ledgerFilters();});return;}
  MainActivity.Form f=a.new Form();String[] codes={"","expense","income","transfer","prepaid_topup","prepaid_spend","installment_payment"};
  Spinner type=f.select("类型",new String[]{"全部","支出","收入","转账","储值卡充值","储值卡消费","分期还款"},Arrays.asList(codes).indexOf(ledgerFilter[0]));
  JSONArray[] options={array(ledgerData,"accounts"),array(ledgerData,"prepaid_cards"),array(ledgerData,"categories")};Spinner[] sp=new Spinner[3];
  for(int i=0;i<3;i++)sp[i]=f.select(new String[]{"账户","储值卡","分类"}[i],choices(options[i],true,"name"),choice(options[i],ledgerFilter[i+1]));
  f.show("筛选流水","应用",()->obj(),b->{ledgerFilter[0]=codes[type.getSelectedItemPosition()];for(int i=0;i<3;i++){Object v=selected(options[i],sp[i]);ledgerFilter[i+1]=v==JSONObject.NULL?"":v.toString();}refresh();});
 }
 String params(String[] values,String... keys){StringBuilder b=new StringBuilder();for(int i=0;i<keys.length;i++)if(!values[i].isEmpty())b.append("&").append(keys[i]).append("=").append(path(values[i]));return b.toString();}
 void fields(String title,String[] values,String[] labels){MainActivity.Form f=a.new Form();EditText[] inputs=new EditText[values.length];for(int i=0;i<values.length;i++)inputs[i]=f.field(labels[i],values[i],false);f.show(title,"应用",()->obj(),b->{for(int i=0;i<values.length;i++)values[i]=value(inputs[i]);refresh();});}
 void reset(String[] filter){for(String v:filter)if(!v.isEmpty()){a.action(a.body,"清除筛选",false,()->{Arrays.fill(filter,"");refresh();});return;}}
 JSONArray filtered(JSONArray src,java.util.function.Predicate<JSONObject> test){JSONArray out=new JSONArray();for(int i=0;i<src.length();i++){JSONObject j=src.optJSONObject(i);if(j!=null&&test.test(j))out.put(j);}return out;}
 void sessions(String cursor){String url="/pomodoro/sessions?limit=30"+params(focusFilter,"from","to","tag")+(cursor.isEmpty()?"":"&cursor="+path(cursor));a.loadGet(url,r->{list(a.body,array(r,"sessions"),j->{String type=s(j,"type");a.listItem(a.body,(type.equals("focus")?"专注":type.equals("short_break")?"短休":"长休")+"   "+j.optInt("actual_seconds")/60+" 分钟    "+s(j,"tag"),s(j,"local_date")+"  "+s(j,"note"),()->sessionDetail(j));});if(!s(r,"cursor").isEmpty())append("更早记录",()->sessions(s(r,"cursor")));});}
 void calendar(java.time.YearMonth month){
  a.page(month.getYear()+"年"+month.getMonthValue()+"月");a.gap(a.body,1);a.actions(a.body,"上个月",()->calendar(month.minusMonths(1)),"下个月",()->calendar(month.plusMonths(1)));
  a.loadGet("/diary/calendar?start="+month.atDay(1)+"&end="+month.atEndOfMonth(),r->{
   JSONObject counts=item(r,"counts");LinearLayout c=a.card(a.body),row=a.row();c.addView(row);
   for(String day:new String[]{"一","二","三","四","五","六","日"}){TextView t=a.text(day,13,a.muted,false);t.setGravity(Gravity.CENTER);a.weight(row,t);}
   int offset=month.atDay(1).getDayOfWeek().getValue()-1;
   for(int i=0;i<42;i++){if(i%7==0){if(i>=offset+month.lengthOfMonth())break;a.gap(c,Design.TIGHT);row=a.row();c.addView(row);}int n=i-offset+1;if(n<1||n>month.lengthOfMonth()){LinearLayout.LayoutParams blank=new LinearLayout.LayoutParams(0,-2,1);blank.setMargins(a.dp(2),0,a.dp(2),0);row.addView(new Space(a),blank);continue;}
    String date=month.atDay(n).toString();int count=counts.optInt(date);boolean today=date.equals(DiaryTime.today());
    TextView cell=a.text(String.valueOf(n),15,today?(a.dark?a.paper:Color.WHITE):count>0?a.accent:a.ink,count>0||today);
    cell.setGravity(Gravity.CENTER);cell.setMinimumHeight(a.dp(44));a.tap(cell,today?a.accent:count>0?a.soft:a.surface,Design.RADIUS,false);
    if(count>0){android.graphics.drawable.GradientDrawable dot=a.bg(cell.getCurrentTextColor(),3,false);dot.setBounds(0,0,a.dp(4),a.dp(4));cell.setCompoundDrawables(null,null,null,dot);cell.setPadding(0,a.dp(4),0,0);}
    cell.setContentDescription(date+" "+count+" 条");cell.setOnClickListener(v->{Arrays.fill(diaryFilters,"");diaryFilters[0]=date;diaryTrash=false;diaryQ="";refresh();});LinearLayout.LayoutParams slot=new LinearLayout.LayoutParams(0,-2,1);slot.setMargins(a.dp(2),0,a.dp(2),0);row.addView(cell,slot);}
   a.action(a.body,"查看今天",false,()->{Arrays.fill(diaryFilters,"");diaryFilters[0]=DiaryTime.today();diaryTrash=false;diaryQ="";refresh();});
  });
 }
 boolean video(JSONObject j){
  return first(j,"mime_type","mime","kind").toLowerCase(Locale.ROOT).startsWith("video")||
    Uri.parse(first(j,"url","public_url")).getPath()!=null&&Uri.parse(first(j,"url","public_url")).getPath().matches("(?i).*\\.(mp4|mov|webm|m4v|mkv|3gp)");
 }
 androidx.media3.exoplayer.ExoPlayer playing;
 void playVideo(String url){playVideo(url,null,false);}
 @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
 void playVideo(String url,File clip,boolean motion){
  try{
   Request req=clip==null?imageCall(url).request():null;
   var source=new androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(api.http);
   String token=req==null?null:req.header("CF-Access-Token");
   if(token!=null)source.setDefaultRequestProperties(Collections.singletonMap("CF-Access-Token",token));
   var player=new androidx.media3.exoplayer.ExoPlayer.Builder(a).build();
   playing=player;
   Dialog dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
   var view=new androidx.media3.ui.PlayerView(a);
   view.setPlayer(player);view.setShowBuffering(androidx.media3.ui.PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
   LinearLayout root=a.col();root.setBackgroundColor(Color.BLACK);
   root.setOnApplyWindowInsetsListener((v,in)->{var b=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);return in;});
   TextView close=a.text("关闭",16,Color.WHITE,true);close.setGravity(Gravity.CENTER);close.setOnClickListener(v->dialog.dismiss());
   root.addView(close,a.dp(80),a.dp(48));root.addView(view,new LinearLayout.LayoutParams(-1,0,1));
   dialog.setContentView(root);dialog.setOnDismissListener(d->{view.setPlayer(null);player.release();if(clip!=null)clip.delete();if(playing==player)playing=null;});
   dialog.show();
   player.addListener(new androidx.media3.common.Player.Listener(){
    @Override public void onPlaybackStateChanged(int state){if(motion&&state==androidx.media3.common.Player.STATE_ENDED)dialog.dismiss();}
    public void onPlayerError(androidx.media3.common.PlaybackException error){dialog.dismiss();a.toast("视频播放失败，请检查网络或视频格式");}
   });
   if(clip!=null)player.setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(clip)));
   else player.setMediaSource(new androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(source).createMediaSource(androidx.media3.common.MediaItem.fromUri(req.url().toString())));
   player.prepare();player.play();
  }catch(Exception e){if(clip!=null)clip.delete();if(playing!=null){playing.release();playing=null;}a.toast("无法打开视频");}
 }
 void photos(LinearLayout parent,JSONArray media){photos(parent,media,false);}
 void photos(LinearLayout parent,JSONArray media,boolean diary){
  Map<String,String> linked=diary?companions(media,false):Collections.emptyMap();
  ArrayList<String> urls=new ArrayList<>();
  for(int i=0;i<media.length();i++){JSONObject m=media.optJSONObject(i);if(m==null)continue;String url=first(m,"url","public_url");if(url.isEmpty())continue;
   if(linked.containsValue(url))continue;
   if(video(m)){
    TextView tile=a.button("▶  播放视频",false,()->playVideo(url));
    tile.setBackground(a.bg(0xff382326,Design.RADIUS,false));tile.setTextColor(Color.WHITE);
    parent.addView(tile,-1,a.dp(112));a.gap(parent,Design.CONTROL_GAP);
   }else urls.add(url);}
  LinearLayout row=null;
  for(int i=0;i<urls.size();i++){
   int index=i;String url=urls.get(i);boolean single=urls.size()==1;
   if(i%3==0){row=a.row();parent.addView(row);a.gap(parent,Design.CONTROL_GAP);}else a.hgap(row,Design.TIGHT);
   ImageView iv=new ImageView(a){
    void crop(){
     if(!single||getDrawable()==null||getWidth()==0)return;
     int w=Math.max(1,getDrawable().getIntrinsicWidth()),h=Math.max(1,getDrawable().getIntrinsicHeight());
     float scale=Math.max(getWidth()/(float)w,getHeight()/(float)h);
     Matrix matrix=new Matrix();matrix.setScale(scale,scale);matrix.postTranslate((getWidth()-scale*w)/2,h>w*1.65f?0:(getHeight()-scale*h)/2);setImageMatrix(matrix);
    }
    @Override public void setImageBitmap(Bitmap bmp){super.setImageBitmap(bmp);crop();}
    @Override protected void onLayout(boolean change,int l,int t,int r,int b){super.onLayout(change,l,t,r,b);crop();}
   };
   iv.setScaleType(single?ImageView.ScaleType.MATRIX:ImageView.ScaleType.CENTER_CROP);iv.setBackground(a.bg(a.soft,Design.RADIUS,false));iv.setClipToOutline(true);iv.setContentDescription("查看原图 "+(i+1));
   FrameLayout frame=new FrameLayout(a);frame.addView(iv,-1,-1);row.addView(frame,new LinearLayout.LayoutParams(0,a.dp(single?228:104),1));thumbnail(url,iv);
   if(diary){
    TextView badge=a.text("◎ LIVE",12,Color.WHITE,true);badge.setBackground(a.bg(0xbb392326,Design.RADIUS,false));badge.setPadding(a.dp(8),a.dp(4),a.dp(8),a.dp(4));
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);lp.setMargins(a.dp(6),a.dp(6),0,0);
    frame.addView(badge,lp);
    if(!linked.containsKey(url)){
     badge.setVisibility(View.GONE);
     badge.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
      public void onViewDetachedFromWindow(View v){}
      public void onViewAttachedToWindow(View v){
       Boolean known=motionCache.get(url);
       if(known!=null){if(known)badge.setVisibility(View.VISIBLE);return;}
       images.execute(()->{if(!badge.isAttachedToWindow())return;
        try(FileInputStream source=original(url)){
         boolean found=LivePhoto.scan(source.getChannel())!=null;motionCache.put(url,found);
         if(found)a.handler.post(()->badge.setVisibility(View.VISIBLE));
        }catch(Exception ignored){}
       });
      }
     });
    }
   }
   iv.setOnClickListener(v->new PhotoViewer(a,urls,index,linked,diary));
  }
 }
}
