package im.irin.app;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.room.*;
import java.util.concurrent.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

@Database(entities={OfflineStore.Page.class},version=1,exportSchema=false)
abstract class OfflineStore extends RoomDatabase {
 @Entity(tableName="pages")
 public static class Page {
  @PrimaryKey @NonNull public String id="";
  public String scope;
  public long stamp;
  public byte[] iv,body;
 }
 @Dao interface Pages {
  @Query("SELECT * FROM pages WHERE id=:id") Page find(String id);
  @Insert(onConflict=OnConflictStrategy.REPLACE) void save(Page page);
  @Query("DELETE FROM pages WHERE scope=:scope") void clear(String scope);
  @Query("DELETE FROM pages WHERE id NOT IN (SELECT id FROM pages ORDER BY stamp DESC LIMIT 64)") void trim();
 }
 abstract Pages pages();
 private static OfflineStore db;
 private static synchronized Pages open(Context c){
  if(db==null)db=Room.databaseBuilder(c,OfflineStore.class,"reading.db").build();
  return db.pages();
 }
 private static final ExecutorService writes=Executors.newSingleThreadExecutor();
 static String hash(String value){
  try{return Inbox.hex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));}
  catch(Exception e){throw new IllegalStateException(e);}
 }
 static boolean allowed(String path){
  return path.matches("/(diary/entries|diary/me|ledger/transactions|ledger/bootstrap|notes/notes(/[a-zA-Z0-9_-]+)?|subscriptions/members|countdown/events|pomodoro/sessions|pomodoro/stats/summary)([?].*)?");
 }
 static void clear(Context c,String scope){
  writes.execute(()->{try{open(c).clear(scope);}catch(Exception ignored){}});
 }
 static void save(Api api,String path,JSONObject result){
  if(!allowed(path)||!api.loggedIn())return;
  String scope=api.scope(), raw=result.toString();
  if(raw.length()>600000)return;
  writes.execute(()->{
   try{
    Page p=new Page();p.scope=scope;p.id=hash(scope+path);p.stamp=System.currentTimeMillis();
    Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE,api.vault.key());cipher.updateAAD(p.id.getBytes(UTF_8));
    p.iv=cipher.getIV();p.body=cipher.doFinal(raw.getBytes(UTF_8));
    Pages dao=open(api.context);dao.save(p);dao.trim();
   }catch(Exception ignored){}
  });
 }
 static JSONObject load(Api api,String path){
  if(!allowed(path)||!api.loggedIn())return null;
  try{
   String scope=api.scope(),id=hash(scope+path);
   Page p=open(api.context).find(id);
   if(p==null||!scope.equals(p.scope))return null;
   Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
   cipher.init(Cipher.DECRYPT_MODE,api.vault.key(),new GCMParameterSpec(128,p.iv));cipher.updateAAD(id.getBytes(UTF_8));
   JSONObject result=new JSONObject(new String(cipher.doFinal(p.body),UTF_8));
   return api.loggedIn()&&scope.equals(api.scope())?result:null;
  }catch(Exception ignored){return null;}
 }
}
