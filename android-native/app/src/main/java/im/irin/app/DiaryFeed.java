package im.irin.app;

import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static im.irin.app.Api.*;

final class DiaryFeed extends BaseAdapter {
 final MainActivity a;
 final Modules m;
 final ListView list;
 final TextView marker;
 final LinearLayout footer;
 final TextView[] counters;
 final ArrayList<JSONObject> rows=new ArrayList<>();
 final HashSet<String> seen=new HashSet<>();
 final String filters;
 final int epoch;
 int next=0,request,statsRequest;
 boolean loading,failed;
 DiaryFeed(Modules modules,LinearLayout header,LinearLayout overview){
  m=modules;a=m.a;epoch=a.epoch;
  counters=m.metrics(overview,"碎片","—","记录天数","—","连续记录","—");
  filters=m.params(m.diaryFilters,"date","tag","location")+(m.diaryTrash?"&trash=1":"")+(m.diaryQ.isEmpty()?"":"&q="+path(m.diaryQ));
  list=new ListView(a);list.setDivider(null);list.setSelector(android.R.color.transparent);list.setVerticalScrollBarEnabled(false);
  list.setOverScrollMode(View.OVER_SCROLL_NEVER);list.setClipToPadding(false);list.setPadding(0,0,0,a.dp(Design.EDGE));
  header.setPadding(0,a.dp(Design.INSET),0,0);
  list.addHeaderView(header,null,false);footer=a.col();list.addFooterView(footer,null,false);
  marker=a.text("",14,a.muted,true);marker.setSingleLine(true);marker.setMaxWidth(a.getResources().getDisplayMetrics().widthPixels/2);marker.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);marker.setPadding(a.dp(8),0,a.dp(8),0);marker.setVisibility(View.GONE);a.toolbar.addView(marker);
 }
 record Snapshot(String filters,long generation,long time,ArrayList<JSONObject> rows,int next,int first,int top,JSONObject totals){}
 JSONObject totals;
 long loaded;
 Snapshot snapshot(){
  if(!a.api.loggedIn()||rows.isEmpty()||list.getChildCount()==0)return null;
  return new Snapshot(filters,loaded,android.os.SystemClock.elapsedRealtime(),new ArrayList<>(rows),next,list.getFirstVisiblePosition(),list.getChildAt(0).getTop()-list.getListPaddingTop(),totals);
 }
 void summary(JSONObject d){
  totals=d;counters[0].setText(str(d,"total_entries"));counters[1].setText(str(d,"total_days"));counters[2].setText(str(d,"streak_days"));
 }
 void mount(){
  Snapshot saved=a.diaryState;a.diaryState=null;
  boolean restore=saved!=null&&(a.returningDiary||android.os.SystemClock.elapsedRealtime()-saved.time<90000)&&filters.equals(saved.filters)&&saved.generation==a.api.generation;
  a.returningDiary=false;
  if(restore){
   loaded=saved.generation;rows.addAll(saved.rows);next=saved.next;
   for(JSONObject j:rows)seen.add(str(j,"id"));
   if(saved.totals!=null)summary(saved.totals);
  }
  a.feed=this;a.pages.setVisibility(View.GONE);a.contentFrame.addView(list,-1,-1);
  list.setAdapter(this);
  list.setOnScrollListener(new AbsListView.OnScrollListener(){
   public void onScrollStateChanged(AbsListView v,int state){}
   public void onScroll(AbsListView v,int first,int count,int total){
    int i=first-1;
    String title=i>=0&&i<rows.size()?DiaryTime.heading(day(i)):"";
    if(!marker.getText().toString().equals(title))marker.setText(title);marker.setVisibility(title.isEmpty()?View.GONE:View.VISIBLE);if(active())a.toolbar.setVisibility(title.isEmpty()?View.GONE:View.VISIBLE);
    if(count>0&&!loading&&!failed&&next>0&&first+count>=total-5)list.post(()->{if(active()&&!loading&&!failed&&next>0)fetch(false);});
   }
  });
  if(restore){if(saved.first!=0||saved.top<0)list.setSelectionFromTop(saved.first,Math.min(0,saved.top));if(totals==null)statsOnly();}
  else initial();
 
 }
 boolean active(){return a.feed==this&&epoch==a.epoch&&!a.isDestroyed();}
 void reload(){
  if(!active())return;
  a.api.invalidate();initial();
 }
 void initial(){fetch(true);statsOnly();}
 void statsOnly(){
  int serial=++statsRequest;
  a.pool.execute(()->{
   try{JSONObject d=item(a.api.get("/diary/me"),"stats");
    a.handler.post(()->{if(active()&&serial==statsRequest)summary(d);});
   }catch(Exception ignored){}
  });
 }
 void fetch(boolean first){
  if(!active()||(!first&&(loading||next<0)))return;
  JSONObject session=a.api.token;long version=a.api.generation;int off=first?0:next;int serial=++request;loading=true;failed=false;footer.removeAllViews();
  if(first)a.handler.postDelayed(()->{if(active()&&serial==request&&loading&&!a.swipe.isRefreshing())a.swipe.setRefreshing(true);},320);
  else{ProgressBar spinner=new ProgressBar(a);spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(a.accent));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(24),a.dp(24));lp.gravity=Gravity.CENTER;footer.addView(spinner,lp);}
  a.pool.execute(()->{
   try{JSONObject data=a.api.get("/diary/entries?limit=30&offset="+off+filters);
    a.handler.post(()->{
     if(!active()||serial!=request)return;
     if(first){loaded=version;seen.clear();rows.clear();}
     JSONArray entries=array(data,"entries");
     for(int i=0;i<entries.length();i++){
      JSONObject j=entries.optJSONObject(i);if(j!=null&&seen.add(str(j,"id")))rows.add(j);
     }
     int cursor=data.optInt("next_offset",-1);next=cursor>off&&entries.length()>0?cursor:-1;
     loading=false;footer.removeAllViews();if(rows.isEmpty())a.empty(footer,"暂无日记");
     notifyDataSetChanged();if(first){a.swipe.setRefreshing(false);}
    });
   }catch(Exception e){a.handler.post(()->{
    if(!active()||serial!=request)return;
    loading=false;failed=true;footer.removeAllViews();a.swipe.setRefreshing(false);
    if(e instanceof Api.Failure&&((Api.Failure)e).status==401&&a.api.expire(session)){a.loginPage();return;}
    if(first&&!rows.isEmpty())a.toast("刷新失败，已保留原内容");
    a.action(footer,"重试",false,()->fetch(first));
   });}
  });
 }
 String day(int i){return str(rows.get(i),"entry_date");}
 public int getCount(){return rows.size();}
 public JSONObject getItem(int i){return rows.get(i);}
 public long getItemId(int i){return i;}
 @Override public View getView(int i,View recycled,ViewGroup parent){
  LinearLayout box=recycled instanceof LinearLayout?(LinearLayout)recycled:a.col();
  box.removeAllViews();JSONObject j=rows.get(i);String date=day(i);
  if(i==0||!date.equals(day(i-1))){
   TextView heading=a.text(DiaryTime.heading(date),19,a.ink,true);
   heading.setTextColor(a.accent);heading.setPadding(a.dp(4),a.dp(12),0,a.dp(10));heading.setOnClickListener(v->{
    boolean same=date.equals(m.diaryFilters[0]);Arrays.fill(m.diaryFilters,"");m.diaryQ="";if(!same)m.diaryFilters[0]=date;m.refresh();
   });box.addView(heading,-1,-2);
  }
  LinearLayout card=a.card(box);m.diaryPost(card,j,false);card.setOnClickListener(v->m.diaryDetail(j));return box;
 }
}
