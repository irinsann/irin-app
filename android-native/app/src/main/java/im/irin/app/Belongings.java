package im.irin.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import static im.irin.app.Inventory.*;
import static im.irin.app.Api.obj;
import static im.irin.app.InventoryStore.Snapshot;

final class Belongings {
 final MainActivity a;
 final InventoryStore store;
 final String[] tabs={"物品","心愿单","回收站"};
 final String[] sortNames={"购买时间","价格","日均成本","名称"};
 Snapshot snap;
 JSONArray rows=new JSONArray();
 String query="",category="",state="",detail="",group="";
 int tab,sort,limit=30;
 boolean reverse,byTag,syncing,saving,pending;
 long conflict=-1;
 TextView status;
 String info="读取本地数据…";
 Belongings(MainActivity host)throws Exception{a=host;store=new InventoryStore(a,a.api);}
 boolean live(){return !a.isDestroyed()&&a.api.token==store.session&&a.belongings==this;}
 boolean visible(){return live()&&"belongings".equals(a.current);}
 void open(){
  detail="";
  if(snap!=null){render();sync(-1,false);return;}
  a.line(a.body,info,15,false);
  InventoryStore.queue.execute(()->{
   try{Snapshot data=store.read();a.handler.post(()->{if(live()){apply(data);sync(-1,false);}});}
   catch(Exception e){a.handler.post(()->{if(visible())a.alert("本地读取失败",MainActivity.message(e));});}
  });
 }
 void apply(Snapshot data){
  if(snap!=null&&data.generation()<snap.generation())return;
  try{rows=new JSONArray(data.data());snap=data;if(visible())render();}
  catch(Exception e){a.alert("读取失败",MainActivity.message(e));}
 }
 void setInfo(String s){info=s;if(status!=null)status.setText(s);}
 void sync(long overwrite,boolean download){
  if(snap==null||!live())return;
  if(syncing){pending=true;return;}
  Snapshot from=snap;syncing=true;setInfo("正在同步…");
  a.pool.execute(()->{
   try{
    Snapshot result=store.sync(from,overwrite,download);
    a.handler.post(()->{
     if(!live())return;
     syncing=false;conflict=-1;
     setInfo(result.dirty()?"本地已保存 · 待同步":"已同步 · 版本 "+result.revision());
     if(snap.generation()<result.generation()){
      if(snap.data().equals(result.data()))snap=result;else apply(result);
     }
     if(pending||result.dirty()){pending=false;sync(-1,false);}
    });
   }catch(Exception e){a.handler.post(()->{
    syncing=false;pending=false;if(!live())return;
    if(e instanceof InventoryStore.Conflict){conflict=((InventoryStore.Conflict)e).revision;setInfo("同步冲突 · 点此处理");}
    else setInfo((snap.dirty()?"本地已保存":"当前为本地数据")+" · 同步失败，点此重试");
   });}
  });
 }
 void syncMenu(){
  if(conflict<0){sync(-1,false);return;}
  long rev=conflict;
  a.sheet("选择保留的版本",new String[]{"先导出本地 JSON","保留本地，覆盖云端","使用云端，覆盖本地"},n->{
   if(n==0)export(false);
   else a.confirm(n==1?"以本地完整数据替换云端？":"用云端完整数据替换本地未同步记录？",()->sync(rev,n==2));
  });
 }
 void save(JSONArray items,String show){save(items,show,null);}
 void save(JSONArray items,String show,QuickEntry queue){
  if(saving||!live()){a.toast("请稍后再保存");return;}
  if(queue!=null)queue.saving();
  saving=true;Snapshot from=snap;
  InventoryStore.queue.execute(()->{
   try{
    Snapshot base=store.read();
    require(base.data().equals(from.data()),"数据有变化，请重新打开后再保存");
    Snapshot result=store.local(base,items);
    a.handler.post(()->{saving=false;if(!live())return;detail=show;limit=30;apply(result);sync(-1,false);if(queue!=null){a.toast("已保存到归物");queue.saved();}});
   }catch(Exception e){a.handler.post(()->{saving=false;if(live()){if(queue!=null)queue.reset();a.alert("未保存",MainActivity.message(e));}});}
  });
 }
 JSONObject find(String id){
  for(int i=0;i<rows.length();i++)if(rows.optJSONObject(i).optString("id").equals(id))return rows.optJSONObject(i);
  return null;
 }
 JSONObject copy(JSONObject x){
  try{return new JSONObject(x.toString());}catch(Exception e){throw new IllegalArgumentException(e);}
 }
 void put(JSONObject old,JSONObject change,boolean show){put(old,change,show,null);}
 void put(JSONObject old,JSONObject change,boolean show,QuickEntry queue){
  String id=change.optString("id");
  if(old!=null&&find(id)!=old){a.toast("数据已更新，请重新编辑");return;}
  JSONArray next=new JSONArray();
  for(int i=0;i<rows.length();i++){JSONObject x=rows.optJSONObject(i);next.put(x==old?change:x);}
  if(old==null)next.put(change);
  save(next,show?id:"",queue);
 }
 void change(JSONObject x,String key,Object value,boolean show){
  try{put(x,copy(x).put(key,value),show);}catch(Exception e){a.toast(MainActivity.message(e));}
 }
 void reset(){query=category=state=group="";limit=30;}
 void render(){
  String today=DiaryTime.today();
  JSONObject item=find(detail);
  if(item!=null){a.page("物品详情");show(item,today);return;}
  detail="";a.page("归物",false);
  LinearLayout header=a.row();a.body.addView(header);
  a.weight(header,a.text("归物",27,a.ink,true));
  header.addView(a.button("备份与同步",false,this::backup));
  status=a.text(info,13,a.muted,false);status.setPadding(0,a.dp(8),0,a.dp(12));
  status.setOnClickListener(v->syncMenu());a.body.addView(status,-1,-2);
  List<JSONObject> all=new ArrayList<>(),filtered=new ArrayList<>();
  Set<String> cats=new TreeSet<>();long gross=0,active=0,budget=0;double daily=0;int count=0,trash=0;
  for(int i=0;i<rows.length();i++){
   JSONObject x=rows.optJSONObject(i);String s=x.optString("state");
   int section=x.optBoolean("deleted")?2:s.equals("心愿")?1:0;
   if(section==2)trash++;
   if(section==1)budget+=x.optLong("price");
   if(section==0){
    all.add(x);gross+=gross(x);
    if(s.equals("使用中")){active+=gross(x);daily+=daily(x,today);count++;}
   }
   cats.add(x.optString("category"));
   if(query.isEmpty()&&tab!=section)continue;
   if(!query.isEmpty()){
    String content=String.join(" ",x.optString("name"),x.optString("category"),x.optString("tags"),x.optString("note"),s,x.optString("link"),x.optJSONArray("fees").toString());
    if(!content.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))continue;
   }
   if(!category.isEmpty()&&!category.equals(x.optString("category")))continue;
   if(!state.isEmpty()&&!state.equals(s))continue;
   if(!group.isEmpty()&&!groups(x).contains(group))continue;
   filtered.add(x);
  }
  if(tab==0){
   LinearLayout banner=a.banner("总资产 · 累计购入及附加费用",yuan(gross));
   a.gap(banner,Design.CONTROL_GAP);banner.addView(a.text("在用 "+count+" 件  ·  "+yuan(active),15,0xffffffff,true));
   banner.addView(a.text("在用日均成本  "+yuan(daily),14,0xffffffff,false));a.body.addView(banner);a.gap(a.body,Design.GAP);
  }
  LinearLayout nav=a.row();a.body.addView(nav);
  for(int i=0;i<tabs.length;i++){
   final int k=i;if(i>0)a.hgap(nav,Design.CONTROL_GAP);
   a.weight(nav,a.button(tabs[i],i==tab,()->{tab=k;reset();render();}));
  }
  a.gap(a.body,Design.GAP);
  if(tab!=2)a.action(a.body,"智能记录",false,()->new QuickEntry(a).inventory());
  if(tab==0){
   a.actions(a.body,"物品建档",()->edit(null,false),"成本分布",()->chart(all));
  }else if(tab==1){
   a.line(a.body,"心愿预算  "+yuan(budget),17,true);
   a.action(a.body,"添加心愿",true,()->edit(null,true));
  }else if(trash>0){
   a.actions(a.body,"全部恢复",()->batch(false),"清空回收站",()->batch(true));
  }
  a.actions(a.body,"全局搜索",this::search,"筛选与排序",()->filter(cats));
  if(!query.isEmpty()||!category.isEmpty()||!state.isEmpty()||!group.isEmpty())
   a.action(a.body,"清除筛选  "+String.join(" ",query,category,state,group).trim(),false,()->{reset();render();});
  Comparator<JSONObject> order=switch(sort){
   case 1->Comparator.comparingLong(x->x.optLong("price"));
   case 2->Comparator.comparingDouble(x->x.optString("bought").isEmpty()?Double.NEGATIVE_INFINITY:daily(x,today));
   case 3->Comparator.comparing(x->x.optString("name"));
   default->Comparator.comparing(x->x.optString("bought"));
  };
  filtered.sort(reverse?order:order.reversed());
  a.line(a.body,(query.isEmpty()?tabs[tab]:"全局结果")+" · "+filtered.size()+" 条    "+sortNames[sort]+(reverse?" ↑":" ↓"),14,false);
  if(filtered.isEmpty())a.empty(a.body,"暂无记录");
  for(int i=0;i<Math.min(limit,filtered.size());i++)tile(filtered.get(i),today);
  if(limit<filtered.size())a.action(a.body,"显示更多",false,()->{int y=a.pages.getScrollY();limit+=30;render();a.pages.post(()->a.pages.scrollTo(0,y));});
 }
 void tile(JSONObject x,String today){
  LinearLayout card=a.card(a.body),r=a.row(),copy=a.col();card.addView(r);
  TextView icon=a.text(x.optString("icon"),24,a.accent,false);icon.setGravity(Gravity.CENTER);icon.setBackground(a.bg(a.soft,Design.RADIUS,false));
  r.addView(icon,a.dp(48),a.dp(48));a.hgap(r,Design.CONTROL_GAP);a.weight(r,copy);
  a.line(copy,x.optString("name"),17,true);
  String s=x.optString("state");
  a.line(copy,(x.optBoolean("deleted")?"回收站 · ":"")+s+" · "+x.optString("category"),13,false);
  a.line(copy,s.equals("心愿")?"预算 "+yuan(x.optLong("price")):yuan(net(x))+"   "+yuan(daily(x,today))+"/天",15,true);
  card.setOnClickListener(v->{detail=x.optString("id");render();});
 }
 void search(){
  MainActivity.Form f=a.new Form();EditText input=f.field("搜索资产、心愿及回收站",query,false);
  f.show("全局搜索","搜索",()->obj("q",input.getText().toString().trim()),b->{reset();query=b.optString("q");render();});
 }
 void filter(Set<String> cats){
  MainActivity.Form f=a.new Form();List<String> names=new ArrayList<>(cats);names.add(0,"全部分类");
  Spinner c=f.select("分类",names.toArray(new String[0]),Math.max(0,names.indexOf(category)));
  Spinner st=f.select("状态",new String[]{"全部状态","使用中","闲置","已出掉","报废","心愿"},Arrays.asList(STATES).indexOf(state)+1);
  Spinner by=f.select("排序",sortNames,sort);CheckBox asc=f.check("升序",reverse);
  f.show("筛选与排序","应用",JSONObject::new,b->{category=c.getSelectedItemPosition()==0?"":c.getSelectedItem().toString();state=st.getSelectedItemPosition()==0?"":STATES[st.getSelectedItemPosition()-1];sort=by.getSelectedItemPosition();reverse=asc.isChecked();limit=30;render();});
 }
 Set<String> groups(JSONObject x){
  Set<String> names=new LinkedHashSet<>();
  if(byTag){for(String t:x.optString("tags").split("[,，、]"))if(!t.trim().isEmpty())names.add(t.trim());}
  else names.add(x.optString("category"));
  if(names.isEmpty())names.add("未标记");return names;
 }
 void chart(List<JSONObject> all){
  a.page("成本分布");a.actions(a.body,"分类",()->{byTag=false;chart(all);},"标签",()->{byTag=true;chart(all);});
  Map<String,Double> totals=new TreeMap<>();double sum=0;
  for(JSONObject x:all){Set<String> names=groups(x);double cost=gross(x);sum+=cost;for(String name:names)totals.merge(name,cost/names.size(),Double::sum);}
  a.line(a.body,byTag?"按标签分摊购入总成本，多标签均分":"按分类汇总购入及附加费用",14,false);
  List<String> keys=new ArrayList<>(totals.keySet());keys.sort((l,r)->Double.compare(totals.get(r),totals.get(l)));
  if(keys.isEmpty())a.empty(a.body,"建档后可查看成本分布");
  for(String name:keys){
   double value=totals.get(name);float part=sum==0?0:(float)(value/sum);
   LinearLayout box=a.card(a.body);a.line(box,name,17,true);a.line(box,yuan(value)+String.format(Locale.CHINA,"   %.1f%%",part*100),14,false);
   LinearLayout bar=a.row();bar.setWeightSum(1);bar.setBackground(a.bg(a.soft,5,false));box.addView(bar,-1,a.dp(10));
   View fill=new View(a);fill.setBackground(a.bg(a.accent,5,false));bar.addView(fill,new LinearLayout.LayoutParams(0,-1,part));
   box.setOnClickListener(v->{reset();group=name;tab=0;render();});
  }
 }
 void show(JSONObject x,String today){
  String state=x.optString("state");boolean wish=state.equals("心愿");
  LinearLayout box=a.card(a.body);a.heading(box,x.optString("icon")+"  "+x.optString("name"));
  a.line(box,state+" · "+x.optString("category")+"   "+x.optString("tags"),14,false);
  String image=x.optString("image");
  if(!image.isEmpty()){
   ImageView iv=new ImageView(a);iv.setScaleType(ImageView.ScaleType.CENTER_CROP);iv.setClipToOutline(true);iv.setBackground(a.bg(a.soft,Design.RADIUS,false));
   box.addView(iv,-1,a.dp(180));a.modules.thumbnail(image,iv);iv.setOnClickListener(v->new PhotoViewer(a,java.util.Collections.singletonList(image),0));a.gap(box,Design.GAP);
  }
  a.line(box,(wish?"预估价格  ":"购买价格  ")+yuan(x.optLong("price")),16,true);
  if(!wish){
   long n=days(x,today),times=x.optLong("uses");
   a.line(box,x.optString("bought")+" 至 "+(retired(state)?x.optString("retired"):"今天")+" · "+n+" 天",14,false);
   a.line(box,"总成本 "+yuan(gross(x))+"   回血 "+yuan(x.optLong("recovery")),15,false);
   a.line(box,"净成本 "+yuan(net(x)),20,true);
   a.line(box,"日均 "+yuan(daily(x,today))+"   按次 "+(times==0?"—":yuan((double)net(x)/times)),16,true);
   a.line(box,"累计使用 "+times+" 次",14,false);
  }
  a.line(box,x.optString("note"),15,false);
  if(!x.optString("link").isEmpty())a.action(box,"复制购买链接",false,()->a.copy(x.optString("link")));
  boolean deleted=x.optBoolean("deleted");
  if(deleted)a.action(a.body,"恢复",true,()->change(x,"deleted",false,false));
  else{
   a.action(a.body,"编辑"+(wish?"心愿":"物品"),false,()->edit(x,wish));
   if(wish)a.action(a.body,"转为已购资产",true,()->{
    try{JSONObject next=copy(x).put("state","使用中").put("bought",DiaryTime.today());tab=0;reset();put(x,next,true);}
    catch(Exception e){a.toast(MainActivity.message(e));}
   });
   else{
    if(!retired(state))a.action(a.body,"使用 +1",true,()->change(x,"uses",x.optLong("uses")+1,true));
    a.action(a.body,retired(state)?"修改退役结算":"退役结算",false,()->settle(x));
    a.action(a.body,"添加关联支出",false,()->fee(x,-1));
   }
  }
  JSONArray fees=x.optJSONArray("fees");
  if(fees.length()>0)a.heading(a.body,"关联支出 · "+yuan(gross(x)-x.optLong("price")));
  for(int i=0;i<fees.length();i++){
   int idx=i;JSONObject f=fees.optJSONObject(i);
   LinearLayout c=a.card(a.body);a.line(c,f.optString("name")+"   "+yuan(f.optLong("amount")),16,true);a.line(c,f.optString("date"),14,false);
   if(!deleted)c.setOnClickListener(v->a.sheet("关联支出",new String[]{"编辑","删除"},k->{
    if(k==0)fee(x,idx);else a.confirm("删除这笔关联支出？",()->{JSONObject next=copy(x);next.optJSONArray("fees").remove(idx);put(x,next,true);});
   }));
  }
  if(!deleted)a.action(a.body,"移至回收站",false,()->change(x,"deleted",true,false));
 }
 JSONObject checked(JSONObject x)throws Exception{validate(new JSONArray().put(x),DiaryTime.today());return x;}
 String value(EditText v){return v.getText().toString().trim();}
 void draft(QuickEntry queue,JSONObject entry){
  a.run(()->{
   Snapshot local=InventoryStore.queue.submit(store::read).get();
   return local.generation()==0?store.sync(local,-1,false):local;
  },data->{
   if(!live()||!queue.active())return;
   if(snap==null||snap.generation()<data.generation())apply(data);
   JSONObject draft=entry.getJSONObject("draft"),old=null;
   if("update".equals(entry.getString("action"))){
    String name=draft.getString("original");
    for(int i=0;i<rows.length();i++){
     JSONObject row=rows.getJSONObject(i);
     if(!row.optBoolean("deleted")&&name.equalsIgnoreCase(row.optString("name"))){
      require(old==null,"存在同名物品，请打开归物详情手动编辑");old=row;
     }
    }
    require(old!=null,"未找到对应物品，请核对原名");
    require(!retired(old.optString("state")),"已退役物品请在归物详情编辑");
   }
   boolean wish=old==null?"心愿".equals(draft.optString("state")):"心愿".equals(old.optString("state"));
   if(old!=null&&draft.has("state"))require(wish=="心愿".equals(draft.optString("state")),"请在归物详情转换心愿状态");
   queue.reset();edit(old,wish,draft,queue,entry.optString("source"));
  },queue::failed);
 }
 void edit(JSONObject old,boolean wish){edit(old,wish,null,null,"");}
 void edit(JSONObject old,boolean wish,JSONObject draft,QuickEntry queue,String source){
  JSONObject x=old==null?obj("id",UUID.randomUUID().toString(),"category","其他","icon","📦","state",wish?"心愿":"使用中","bought",wish?"":DiaryTime.today(),"retired","","recovery",0,"uses",0,"fees",new JSONArray(),"deleted",false):copy(old);
  MainActivity.Form f=a.new Form();
  if(draft!=null){
   a.line(f.content,"原文 · "+source,14,false);
   if(old!=null)a.line(f.content,"更新 · "+old.optString("name"),15,true);
   for(String k:new String[]{"title","category","state","tags","note","date"}){
    if(draft.has(k)&&!(wish&&k.equals("date")))try{
     x.put(k.equals("title")?"name":k.equals("date")?"bought":k,draft.getString(k));
    }catch(JSONException e){throw new IllegalArgumentException(e);}
   }
  }
  EditText name=f.field("名称",x.optString("name"),false);
  EditText price=f.field(wish?"预估价格（元）":"购买价格（元）",draft!=null&&draft.has("price")?java.math.BigDecimal.valueOf(draft.optDouble("price")).stripTrailingZeros().toPlainString():old==null?"":money(x.optLong("price")),false);
  EditText cat=f.field("分类",x.optString("category"),false);
  EditText date=wish?null:f.field("购买日期",x.optString("bought"),false);
  Spinner st=wish||retired(x.optString("state"))?null:f.select("状态",new String[]{"使用中","闲置"},x.optString("state").equals("闲置")?1:0);
  EditText tags=f.field("标签 · 逗号分隔",x.optString("tags"),false);
  EditText icon=f.field("图标 · Emoji",x.optString("icon"),false);
  EditText image=f.field("图片链接 · 站内托管 HTTPS",x.optString("image"),false);
  a.action(f.content,"上传图片",false,()->a.confirm("静态图片会上传至托管，持有链接的人可查看。",()->
   a.modules.pickPhoto(photo->a.run(()->a.modules.upload(photo,"/pics/upload",false,50L*1024*1024),r->{
    String url=r.getString("url");a.modules.URIcheck(url);image.setText(url);
   }))));
  EditText link=f.field("购买链接",x.optString("link"),false);
  EditText note=f.field("备注",x.optString("note"),true);
  f.show(wish?"心愿":"物品档案","保存",()->{
   String url=value(image);if(!url.isEmpty())a.modules.URIcheck(url);
   if(date!=null)x.put("bought",value(date));if(st!=null)x.put("state",st.getSelectedItem().toString());
   return checked(x.put("name",value(name)).put("price",cents(value(price))).put("category",value(cat)).put("tags",value(tags)).put("icon",value(icon).isEmpty()?"📦":value(icon)).put("image",url).put("link",value(link)).put("note",value(note)));
  },b->put(old,b,true,queue));
 }
 void settle(JSONObject x){
  MainActivity.Form f=a.new Form();boolean sold=retired(x.optString("state"));
  Spinner st=f.select("退役状态",new String[]{"已出掉","报废"},x.optString("state").equals("报废")?1:0);
  EditText date=f.field("退役日期",sold?x.optString("retired"):DiaryTime.today(),false);
  EditText cash=f.field("回血金额（元）",money(x.optLong("recovery")),false);
  f.show("退役结算","确认结算",()->checked(copy(x).put("state",st.getSelectedItem().toString()).put("retired",value(date)).put("recovery",cents(value(cash)))),b->put(x,b,true));
 }
 void fee(JSONObject x,int idx){
  JSONObject fee=idx<0?new JSONObject():x.optJSONArray("fees").optJSONObject(idx);
  MainActivity.Form f=a.new Form();
  EditText name=f.field("配件、维修或保养项目",fee.optString("name"),false);
  EditText amount=f.field("金额（元）",idx<0?"":money(fee.optLong("amount")),false);
  EditText date=f.field("日期",fee.optString("date",retired(x.optString("state"))?x.optString("retired"):DiaryTime.today()),false);
  f.show("关联支出","保存",()->{
   JSONObject next=copy(x);JSONArray list=next.getJSONArray("fees");
   list.put(idx<0?list.length():idx,obj("name",value(name),"amount",cents(value(amount)),"date",value(date)));return checked(next);
  },b->put(x,b,true));
 }
 void batch(boolean erase){
  Snapshot before=snap;
  a.confirm(erase?"永久删除回收站内全部记录和关联支出？此操作无法撤销。":"恢复回收站内全部记录？",()->{
   if(before!=snap){a.toast("数据已更新，请重试");return;}
   JSONArray next=new JSONArray();
   for(int i=0;i<rows.length();i++){
    JSONObject x=rows.optJSONObject(i);
    if(!x.optBoolean("deleted"))next.put(x);
    else if(!erase){JSONObject restored=copy(x);restored.remove("deleted");try{restored.put("deleted",false);}catch(Exception e){return;}next.put(restored);}
   }
   save(next,"");
  });
 }
 void backup(){
  a.sheet("归物 · 备份与同步",new String[]{conflict>=0?"处理同步冲突":"立即同步","导出 JSON","导出 CSV","导入 JSON / CSV"},i->{
   if(i==0)syncMenu();else if(i==3)a.pick("*/*",false,list->{if(!list.isEmpty())readFile(list.get(0));});else export(i==2);
  });
 }
 void export(boolean asCsv){
  String source=snap.data();
  a.saver=uri->a.run(()->{
   JSONArray items=new JSONArray(source);
   String data=asCsv?csv(items):obj("version",1,"items",items).toString(2);
   try(OutputStream stream=a.getContentResolver().openOutputStream(uri,"wt")){
    if(stream==null)throw new IOException("无法写入");stream.write(data.getBytes(StandardCharsets.UTF_8));
   }return true;
  },v->a.toast("已导出归物备份"));
  Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
  i.setType(asCsv?"text/csv":"application/json");i.putExtra(Intent.EXTRA_TITLE,"归物-"+DiaryTime.today()+(asCsv?".csv":".json"));a.startActivityForResult(i,42);
 }
 void readFile(Uri uri){
  String base=snap.data();
  a.run(()->{
   try(InputStream in=a.getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
    if(in==null)throw new IOException("无法读取备份");
    byte[] buf=new byte[8192];int n;
    while((n=in.read(buf))!=-1){require(out.size()+n<=4000000,"备份文件过大");out.write(buf,0,n);}
    JSONArray imported=parse(out.toString("UTF-8"));validate(imported,DiaryTime.today());return imported;
   }
  },items->{
   if(!visible())return;
   a.confirm("备份共 "+items.length()+" 条，包含心愿和回收站。确认替换全部归物数据并同步？",()->{
    if(!base.equals(snap.data())){a.toast("数据已变化，请重新导入");return;}
    reset();tab=0;save(items,"");
   });
  });
 }
}
