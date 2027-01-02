package im.irin.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.*;
import okhttp3.*;
import okio.BufferedSink;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.concurrent.TimeUnit;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;

final class Api {
 final String ORIGIN;String ACCESS_AUD=BuildConfig.ACCESS_AUDIENCE, ACCESS_ISSUER=BuildConfig.ACCESS_ISSUER;
 static final MediaType JSON=MediaType.parse("application/json; charset=utf-8"), BIN=MediaType.parse("application/octet-stream");
 final OkHttpClient http=new OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(100,TimeUnit.SECONDS).writeTimeout(180,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
 final Vault vault;
 volatile JSONObject token;
 final OkHttpClient relayHttp=http.newBuilder().callTimeout(70,TimeUnit.SECONDS).readTimeout(65,TimeUnit.SECONDS).build();
 final Context context;
 String scope(){JSONObject t=token;return t==null?"":OfflineStore.hash(ORIGIN+" "+str(t,"access_token"));}
 Api(Context c){context=c.getApplicationContext();ORIGIN=c.getSharedPreferences("irin",0).getString("origin",BuildConfig.IRIN_ORIGIN);
  vault=new Vault(c);token=vault.get(sessionKey());vault.delete("token");vault.delete("pending");vault.delete("client");}
 static JSONObject obj(Object... a){JSONObject o=new JSONObject();try{for(int i=0;i<a.length;i+=2)o.put((String)a[i],a[i+1]==null?JSONObject.NULL:a[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}return o;}
 static JSONArray array(JSONObject o,String k){JSONArray a=o.optJSONArray(k);return a==null?new JSONArray():a;}
 static JSONObject item(JSONObject o,String k){JSONObject a=o.optJSONObject(k);return a==null?new JSONObject():a;}
 static String location(JSONObject o){
  String place=str(o,"location").trim();
  return "null".equalsIgnoreCase(place)?"":place;
 }
 static String str(JSONObject o,String k){return o.isNull(k)?"":o.optString(k,"");}
 static String path(String s){return Uri.encode(s);}
 static class Failure extends IOException{final int status;Failure(int s,String m){super(m);status=s;}}
 boolean loggedIn(){JSONObject t=token;return t!=null&&!str(t,"access_token").isEmpty()&&t.optLong("expires_at")>System.currentTimeMillis();}
 synchronized void clear(){if(token!=null)OfflineStore.clear(context,scope());invalidate();token=null;vault.delete(sessionKey());}
 private JSONObject raw(Request r)throws Exception {
  try(Response res=http.newCall(r).execute()){
   String body=res.body()==null?"":res.body().string(); JSONObject o;
   try{o=new JSONObject(body);}catch(Exception e){throw new Failure(res.code()==302?401:res.code(),res.code()==401||res.code()==302?"请先登录":"服务器返回异常 ("+res.code()+")");}
   if(!res.isSuccessful()){JSONObject err=o.optJSONObject("error");String msg=err==null?o.optString("error_description",str(o,"error")):str(err,"message");throw new Failure(res.code()==302?401:res.code(),msg.isEmpty()?"请求失败 ("+res.code()+")":msg);}
   return o;
  }
 }
 /** Standard Access CLI browser login (no Managed OAuth grant or callback). */
 final class AccessLogin {
  final AccessBox box=new AccessBox();
  final String browserUrl,relayUrl;
  final long expires=android.os.SystemClock.elapsedRealtime()+600000L;
  AccessLogin() {
   String capability=box.capability();
   HttpUrl redirect=HttpUrl.get(ORIGIN).newBuilder().addQueryParameter("token",capability).addQueryParameter("aud",ACCESS_AUD).build();
   browserUrl=HttpUrl.get(ORIGIN+"/cdn-cgi/access/cli").newBuilder().addQueryParameter("token",capability).addQueryParameter("aud",ACCESS_AUD).addQueryParameter("redirect_url",redirect.toString()).addQueryParameter("send_org_token","true").addQueryParameter("edge_token_transfer","true").build().toString();
   relayUrl=HttpUrl.get("https://login.cloudflareaccess.org/transfer/").newBuilder().addPathSegment(capability).build().toString();
  }
 }
 String sessionKey(){return ORIGIN.equals(BuildConfig.IRIN_ORIGIN)?"access_session_v3":"access:"+ORIGIN;}
 static String server(String input){
  HttpUrl u=HttpUrl.parse(input.trim());
  if(u==null||!u.isHttps()||!u.username().isEmpty()||!u.password().isEmpty()||!u.encodedPath().equals("/")||u.query()!=null||u.fragment()!=null)throw new IllegalArgumentException("请输入 HTTPS 服务器根地址");
  return u.toString().substring(0,u.toString().length()-1);
 }
 AccessLogin beginAccess()throws Exception{
  if(!ORIGIN.equals(BuildConfig.IRIN_ORIGIN)){
   try(Response res=http.newCall(new Request.Builder().url(ORIGIN+"/").header("cf-access-metadata-request","true").head().build()).execute()){
    String meta=res.header("cf-access-metadata","");
    if(meta.split("[.]").length!=3)throw new IOException("服务器未提供 Cloudflare Access 元数据");
    JSONObject c=new JSONObject(new String(java.util.Base64.getUrlDecoder().decode(meta.split("[.]")[1]),StandardCharsets.UTF_8));
    String aud=str(c,"aud"),iss=str(c,"iss");
    if(!str(c,"hostname").equals(HttpUrl.get(ORIGIN).host())||!aud.matches("[a-fA-F0-9]{64}")||!iss.matches("https://[a-zA-Z0-9-]+[.]cloudflareaccess[.]com"))throw new IOException("服务器 Access 配置不匹配");
    ACCESS_AUD=aud;ACCESS_ISSUER=iss;
   }
  }
  return new AccessLogin();
 }
 private long tokenExpiry(String jwt)throws Exception{
  String[] seg=jwt.split("\\.",-1);
  if(seg.length!=3||seg[0].isEmpty()||seg[1].isEmpty()||seg[2].isEmpty()||jwt.length()>32768)throw new IOException("Access 返回无效凭据");
  JSONObject header=new JSONObject(new String(java.util.Base64.getUrlDecoder().decode(seg[0]),StandardCharsets.UTF_8));
  JSONObject claims=new JSONObject(new String(java.util.Base64.getUrlDecoder().decode(seg[1]),StandardCharsets.UTF_8));
  if(!"RS256".equals(str(header,"alg"))||!ACCESS_ISSUER.equals(str(claims,"iss")))throw new IOException("Access 签发方不匹配");
  boolean aud=ACCESS_AUD.equals(str(claims,"aud"));JSONArray arr=claims.optJSONArray("aud");
  if(arr!=null)for(int i=0;i<arr.length();i++)aud|=ACCESS_AUD.equals(arr.optString(i));
  long seconds=claims.optLong("exp",0);
  if(!aud||seconds<=System.currentTimeMillis()/1000L||seconds>Long.MAX_VALUE/1000L)throw new IOException("Access 凭据受众错误或已过期");
  return seconds*1000L;
 }
 boolean pollAccess(AccessLogin login,java.util.concurrent.atomic.AtomicBoolean cancelled)throws Exception{
  while(!cancelled.get()&&android.os.SystemClock.elapsedRealtime()<login.expires){
   long began=android.os.SystemClock.elapsedRealtime();
   try(Response response=relayHttp.newCall(new Request.Builder().url(login.relayUrl).header("User-Agent","Irin-Android/2.0.2").get().build()).execute()){
    if(cancelled.get())return false;
    if(response.code()>=500)throw new IOException("Cloudflare 登录中转暂不可用（"+response.code()+"）");
    if(response.isRedirect())throw new IOException("Cloudflare 登录中转连接异常");
    if(response.code()==200&&response.body()!=null){
     String encrypted=response.body().string().trim();
     if(!encrypted.isEmpty()){
      String peer=response.header("service-public-key","");
      byte[] decoded;
      try{decoded=login.box.open(java.util.Base64.getDecoder().decode(encrypted),peer);}
      catch(Exception e){throw new IOException("Cloudflare 加密凭据校验失败");}
      try{
       String jwt=str(new JSONObject(new String(decoded,StandardCharsets.UTF_8)),"app_token"); // Never retain org_token.
       long expires=tokenExpiry(jwt);
       if(cancelled.get())return false;
       // Cloudflare Access and the app's own JWT verifier must both accept the
       // credential. Store it only after the protected session endpoint succeeds.
       JSONObject session=unwrap(raw(new Request.Builder().url(ORIGIN+"/api/v1/session").header("CF-Access-Token",jwt).header("Accept","application/json").get().build()));
       if(!session.optBoolean("authenticated"))throw new IOException("Access 账号授权未通过");
       synchronized(this){if(cancelled.get())return false;JSONObject t=obj("access_token",jwt,"expires_at",expires);vault.put(sessionKey(),t);invalidate();token=t;}
       return true;
      }finally{java.util.Arrays.fill(decoded,(byte)0);}
     }
    }
   }catch(java.io.InterruptedIOException e){
    if(cancelled.get()||Thread.currentThread().isInterrupted())return false;
   }
   long pause=Math.max(0,2000L-(android.os.SystemClock.elapsedRealtime()-began));
   if(pause>0)Thread.sleep(pause);
  }
  if(cancelled.get())return false;
  throw new IOException("登录请求已超时，请重新开始登录");
 }
 synchronized String bearer()throws Exception{
  if(!loggedIn())throw new Failure(401,"会话已过期，请重新登录");return str(token,"access_token");
 }
 synchronized boolean expire(JSONObject expected){
  if(expected==null||token!=expected)return false;
  clear();return true;
 }
 synchronized void logout(){clear();}
 Request request(String method,String path,RequestBody body)throws Exception{
  if(!path.startsWith("/")||path.startsWith("//"))throw new IOException("无效接口地址");
  return new Request.Builder().url(ORIGIN+"/api/v1"+path).header("CF-Access-Token",bearer()).header("Accept","application/json").method(method,body).build();
 }
 JSONObject call(String method,String path,JSONObject body)throws Exception{
  RequestBody b=body==null?((method.equals("POST")||method.equals("PUT")||method.equals("PATCH"))?RequestBody.create("{}",JSON):null):RequestBody.create(body.toString(),JSON);
  JSONObject result=unwrap(raw(request(method,path,b)));if(!method.equals("GET")){
   invalidate();
   if(path.startsWith("/notes/")||path.startsWith("/diary/")||path.startsWith("/ledger/")||path.startsWith("/subscriptions/")||path.startsWith("/countdown/")||path.startsWith("/pomodoro/"))
    OfflineStore.clear(context,scope());
  }
  return result;
 }
 final android.util.LruCache<String,JSONObject> recent=new android.util.LruCache<>(32);
 final java.util.concurrent.ConcurrentHashMap<String,java.util.concurrent.FutureTask<JSONObject>> active=new java.util.concurrent.ConcurrentHashMap<>();
 volatile long generation;
 synchronized void invalidate(){generation++;recent.evictAll();}
 JSONObject cached(String p){
  if(!loggedIn())return null;
  JSONObject hit=recent.get(generation+" "+p);
  return hit!=null&&android.os.SystemClock.elapsedRealtime()-hit.optLong("time")<90000?hit.optJSONObject("value"):null;
 }
 JSONObject get(String p)throws Exception{
  if(!loggedIn())throw new Failure(401,"会话已过期");
  long gen=generation;String key=gen+" "+p;
  JSONObject hit=recent.get(key);
  if(hit!=null&&android.os.SystemClock.elapsedRealtime()-hit.optLong("time")<90000)return hit.getJSONObject("value");
  java.util.concurrent.FutureTask<JSONObject> task=new java.util.concurrent.FutureTask<>(()->{
   JSONObject r=call("GET",p,null);
   synchronized(this){if(gen==generation){recent.put(key,obj("time",android.os.SystemClock.elapsedRealtime(),"value",r));OfflineStore.save(this,p,r);}}
   return r;
  });
  var prior=active.putIfAbsent(key,task);
  try{if(prior==null)task.run();return (prior==null?task:prior).get();}
  catch(java.util.concurrent.ExecutionException e){if(e.getCause() instanceof Exception)throw (Exception)e.getCause();throw e;}
  finally{if(prior==null)active.remove(key,task);}
 }
 JSONObject post(String p,JSONObject o)throws Exception{return call("POST",p,o);}
 JSONObject put(String p,JSONObject o)throws Exception{return call("PUT",p,o);}
 JSONObject patch(String p,JSONObject o)throws Exception{return call("PATCH",p,o);}
 JSONObject delete(String p,JSONObject o)throws Exception{return call("DELETE",p,o);}
 JSONObject binary(String method,String path,RequestBody body)throws Exception{JSONObject result=unwrap(raw(request(method,path,body)));invalidate();return result;}
 private JSONObject unwrap(JSONObject o)throws Exception{
  if(!o.optBoolean("ok"))throw new IOException(str(item(o,"error"),"message"));
  JSONObject d=o.optJSONObject("data");if(d!=null)return d;JSONArray a=o.optJSONArray("data");return a==null?new JSONObject():obj("items",a);
 }
 void download(String path,OutputStream out)throws Exception{
  try(Response res=http.newCall(request("GET",path,null)).execute()){
   if(!res.isSuccessful()||res.body()==null)throw new Failure(res.code(),"下载失败 ("+res.code()+")");
   try(InputStream in=res.body().byteStream()){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
  }
 }
 static class Vault{
  final SharedPreferences prefs; final String alias="irin_native_oauth_v2";
  Vault(Context c){prefs=c.getSharedPreferences("irin_oauth_secure",Context.MODE_PRIVATE);}
  SecretKey key()throws Exception{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(!ks.containsAlias(alias)){KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");kg.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());kg.generateKey();}return (SecretKey)ks.getKey(alias,null);}
  synchronized JSONObject get(String n){try{String s=prefs.getString(n,null);if(s==null)return null;String[] v=s.split(":",2);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(v[0],Base64.NO_WRAP)));return new JSONObject(new String(c.doFinal(Base64.decode(v[1],Base64.NO_WRAP)),StandardCharsets.UTF_8));}catch(Exception e){delete(n);return null;}}
  synchronized void put(String n,JSONObject o)throws Exception{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());String s=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(o.toString().getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);if(!prefs.edit().putString(n,s).commit())throw new IOException("无法安全保存登录");}
  synchronized void delete(String n){prefs.edit().remove(n).apply();}
 }
}
