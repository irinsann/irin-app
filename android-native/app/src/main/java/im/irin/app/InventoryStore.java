package im.irin.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.*;
import java.util.concurrent.*;
import java.nio.charset.StandardCharsets;
import static im.irin.app.Api.obj;
import static im.irin.app.Inventory.*;

final class InventoryStore extends SQLiteOpenHelper {
 static final ExecutorService queue=Executors.newSingleThreadExecutor();
 final String owner;
 final Api api;
 final JSONObject session;
 record Snapshot(long revision,String data,boolean dirty,long generation){}
 InventoryStore(Context c,Api api)throws Exception{
  super(c.getApplicationContext(),"belongings.db",null,1);
  this.api=api;session=api.token;
  String token=api.bearer();
  JSONObject claims=new JSONObject(new String(java.util.Base64.getUrlDecoder().decode(token.split("[.]")[1]),StandardCharsets.UTF_8));
  String user=claims.optString("email","").trim().toLowerCase(java.util.Locale.ROOT);
  if(user.isEmpty())user=claims.optString("sub","");
  require(!user.isEmpty(),"请重新登录后使用归物");
  owner=api.ORIGIN+"|"+user;
 }
 public void onCreate(SQLiteDatabase db){
  db.execSQL("CREATE TABLE inventory(owner TEXT PRIMARY KEY,revision INTEGER NOT NULL,data TEXT NOT NULL,dirty INTEGER NOT NULL,generation INTEGER NOT NULL)");
 }
 public void onUpgrade(SQLiteDatabase db,int before,int after){throw new IllegalStateException("缺少归物升级脚本");}
 Snapshot read(){
  try(Cursor c=getReadableDatabase().rawQuery("SELECT revision,data,dirty,generation FROM inventory WHERE owner=?",new String[]{owner})){
   return c.moveToFirst()?new Snapshot(c.getLong(0),c.getString(1),c.getInt(2)!=0,c.getLong(3)):new Snapshot(0,"[]",false,0);
  }
 }
 Snapshot write(Snapshot prev,String data,long rev,boolean dirty){
  require(session==api.token,"会话已切换");
  require(read().generation()==prev.generation(),"本地记录已变化，请刷新后再试");
  long next=prev.generation()+1;
  getWritableDatabase().execSQL("INSERT OR REPLACE INTO inventory VALUES(?,?,?,?,?)",new Object[]{owner,rev,data,dirty?1:0,next});
  return new Snapshot(rev,data,dirty,next);
 }
 Snapshot local(Snapshot prev,JSONArray items)throws Exception{
  validate(items,DiaryTime.today());
  return write(prev,items.toString(),prev.revision(),true);
 }
 static final class Conflict extends Exception{
  final long revision;
  Conflict(long revision){super("云端已变化，选择保留的版本");this.revision=revision;}
 }
 // Network runs outside the SQLite queue so a slow request never blocks offline edits.
 Snapshot sync(Snapshot local,long overwrite,boolean download)throws Exception{
  require(session==api.token,"请重新打开归物");
  JSONObject remote=api.call("GET","/belongings",null);
  long rev=remote.getLong("revision");JSONArray other=remote.getJSONArray("items");
  validate(other,DiaryTime.today());
  String data=other.toString();
  if(local.dirty()&&!download&&!data.equals(local.data())){
   if(rev!=local.revision()&&rev!=overwrite)throw new Conflict(rev);
   require(session==api.token,"会话已变化");
   JSONObject response=api.post("/belongings",obj("revision",rev,"items",new JSONArray(local.data())));
   long sent=response.getLong("revision");
   return queue.submit(()->{
    Snapshot latest=read();
    if(latest.revision()!=local.revision())return latest;
    return write(latest,latest.data(),sent,latest.generation()!=local.generation());
   }).get();
  }
  if(download&&overwrite!=rev)throw new Conflict(rev);
  return queue.submit(()->{
   Snapshot latest=read();
   if(latest.generation()!=local.generation())return latest;
   if(!latest.dirty()&&latest.revision()==rev&&latest.data().equals(data))return latest;
   return write(latest,data,rev,false);
  }).get();
 }
}
