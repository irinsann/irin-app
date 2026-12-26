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
 static final String ORIGIN=BuildConfig.IRIN_ORIGIN, CALLBACK=ORIGIN+"/oauth/native-callback";
 static final MediaType JSON=MediaType.parse("application/json; charset=utf-8"), BIN=MediaType.parse("application/octet-stream");
 final OkHttpClient http=new OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(100,TimeUnit.SECONDS).writeTimeout(180,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
 final Vault vault;
 volatile JSONObject token; JSONObject pending;
 private JSONObject metadata;
 Api(Context c){vault=new Vault(c);token=vault.get("token");pending=vault.get("pending");}
 static JSONObject obj(Object... a){JSONObject o=new JSONObject();try{for(int i=0;i<a.length;i+=2)o.put((String)a[i],a[i+1]==null?JSONObject.NULL:a[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}return o;}
 static JSONArray array(JSONObject o,String k){JSONArray a=o.optJSONArray(k);return a==null?new JSONArray():a;}
 static JSONObject item(JSONObject o,String k){JSONObject a=o.optJSONObject(k);return a==null?new JSONObject():a;}
 static String str(JSONObject o,String k){return o.isNull(k)?"":o.optString(k,"");}
 static String path(String s){return Uri.encode(s);}
 static String random(){byte[] b=new byte[32];new SecureRandom().nextBytes(b);return Base64.encodeToString(b,Base64.URL_SAFE|Base64.NO_PADDING|Base64.NO_WRAP);}
 static String hash(String s)throws Exception{return Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.US_ASCII)),Base64.URL_SAFE|Base64.NO_PADDING|Base64.NO_WRAP);}
 static class Failure extends IOException{final int status;final String oauthError;Failure(int s,String m){this(s,m,"");}Failure(int s,String m,String code){super(m);status=s;oauthError=code;}}
 boolean loggedIn(){return token!=null&&!str(token,"access_token").isEmpty();}
 synchronized void clear(){token=null;pending=null;vault.delete("token");vault.delete("pending");}
 private JSONObject raw(Request r)throws Exception {
  try(Response res=http.newCall(r).execute()){
   String body=res.body()==null?"":res.body().string(); JSONObject o;
   try{o=new JSONObject(body);}catch(Exception e){throw new Failure(res.code(),res.code()==401||res.code()==302?"请先登录":"服务器返回异常 ("+res.code()+")");}
   if(!res.isSuccessful()){JSONObject err=o.optJSONObject("error");String msg=err==null?o.optString("error_description",str(o,"error")):str(err,"message");throw new Failure(res.code(),msg.isEmpty()?"请求失败 ("+res.code()+")":msg,err==null?str(o,"error"):"");}
   return o;
  }
 }
 private JSONObject discover()throws Exception{
  if(metadata!=null)return metadata;
  JSONObject m=raw(new Request.Builder().url(ORIGIN+"/.well-known/oauth-authorization-server").header("Accept","application/json").build());
  URI issuer=URI.create(str(m,"issuer"));if(!"https".equals(issuer.getScheme())||issuer.getHost()==null||!issuer.getHost().endsWith(".cloudflareaccess.com")||issuer.getUserInfo()!=null||issuer.getPort()!=-1)throw new IOException("OAuth 签发方不可信");
  for(String key:new String[]{"authorization_endpoint","token_endpoint","registration_endpoint","revocation_endpoint","device_authorization_endpoint"}){
   URI u=URI.create(str(m,key));if(!"https".equals(u.getScheme())||!issuer.getHost().equals(u.getHost())||u.getUserInfo()!=null||u.getPort()!=-1)throw new IOException("OAuth 端点不可信");
  }
  metadata=m;return m;
 }
 private synchronized String clientId()throws Exception{
  JSONObject m=discover();
  JSONObject reg=vault.get("client");String client=!BuildConfig.OAUTH_CLIENT_ID.isEmpty()?BuildConfig.OAUTH_CLIENT_ID:(reg==null?"":str(reg,"client_id"));
  if(client.isEmpty()){
   JSONObject payload=obj("client_name","Irin Android","redirect_uris",new JSONArray().put(CALLBACK),"grant_types",new JSONArray().put("authorization_code").put("refresh_token").put(DEVICE_GRANT),"response_types",new JSONArray().put("code"),"token_endpoint_auth_method","none");
   HttpUrl url=HttpUrl.get(str(m,"registration_endpoint")).newBuilder().addQueryParameter("resource",ORIGIN).build();
   JSONObject registration=raw(new Request.Builder().url(url).post(RequestBody.create(payload.toString(),JSON)).header("Accept","application/json").build());
   client=str(registration,"client_id");if(client.isEmpty())throw new IOException("OAuth 客户端注册失败");
   vault.put("client",obj("client_id",client));
  }
  return client;
 }
 synchronized String authorize()throws Exception{
  JSONObject m=discover();String client=clientId();
  String verifier=random(),state=random();pending=obj("verifier",verifier,"state",state,"client_id",client,"created",System.currentTimeMillis());vault.put("pending",pending);
  return HttpUrl.get(str(m,"authorization_endpoint")).newBuilder().addQueryParameter("response_type","code").addQueryParameter("client_id",client).addQueryParameter("redirect_uri",CALLBACK).addQueryParameter("resource",ORIGIN).addQueryParameter("code_challenge",hash(verifier)).addQueryParameter("code_challenge_method","S256").addQueryParameter("state",state).build().toString();
 }
 static final String DEVICE_GRANT="urn:ietf:params:oauth:grant-type:device_code";
 static final class DeviceLogin{
  final String client,deviceCode,userCode,verification,tokenEndpoint;final long expires;int interval;
  DeviceLogin(String client,String tokenEndpoint,JSONObject o)throws Exception{
   this.client=client;this.tokenEndpoint=tokenEndpoint;
   deviceCode=str(o,"device_code");userCode=str(o,"user_code");
   String uri=str(o,"verification_uri_complete");verification=uri.isEmpty()?str(o,"verification_uri"):uri;
   URI u=URI.create(verification), issuer=URI.create(tokenEndpoint);
   if(deviceCode.isEmpty()||userCode.isEmpty()||!"https".equals(u.getScheme())||!issuer.getHost().equals(u.getHost())||u.getUserInfo()!=null||u.getPort()!=-1)throw new IOException("无效的验证码登录响应");
   interval=Math.max(5,o.optInt("interval",5));expires=android.os.SystemClock.elapsedRealtime()+1000L*Math.min(1800,Math.max(1,o.optLong("expires_in",300)));
  }
 }
 synchronized DeviceLogin beginDevice()throws Exception{
  JSONObject m=discover();String client=clientId();
  JSONObject o=raw(new Request.Builder().url(str(m,"device_authorization_endpoint")).post(new FormBody.Builder().add("client_id",client).add("resource",ORIGIN).build()).build());
  return new DeviceLogin(client,str(m,"token_endpoint"),o);
 }
 boolean pollDevice(DeviceLogin d,java.util.concurrent.atomic.AtomicBoolean cancelled)throws Exception{
  while(!cancelled.get()&&android.os.SystemClock.elapsedRealtime()<d.expires){
   Thread.sleep(1000L*d.interval);
   if(cancelled.get()||android.os.SystemClock.elapsedRealtime()>=d.expires)break;
   try{
    JSONObject t=raw(new Request.Builder().url(d.tokenEndpoint).post(new FormBody.Builder().add("client_id",d.client).add("grant_type",DEVICE_GRANT).add("device_code",d.deviceCode).build()).build());
    if(cancelled.get())return false;
    synchronized(this){if(cancelled.get())return false;save(t,d.client,"");}
    try{get("/session");}catch(Exception e){clear();throw e;}
    return !cancelled.get();
   }catch(Failure e){
    if("authorization_pending".equals(e.oauthError))continue;
    if("slow_down".equals(e.oauthError)){d.interval+=5;continue;}
    if("access_denied".equals(e.oauthError))throw new IOException("授权已拒绝，请重新登录");
    if("expired_token".equals(e.oauthError))break;
    throw e;
   }
  }
  if(cancelled.get())return false;
  throw new IOException("验证码已过期，请重新开始登录");
 }
 synchronized void finish(Uri callback)throws Exception{
  if(!CALLBACK.equals(callback.buildUpon().clearQuery().fragment(null).build().toString())||pending==null||System.currentTimeMillis()-pending.optLong("created")>900000||!str(pending,"state").equals(callback.getQueryParameter("state")))throw new IOException("登录请求已失效，请重新授权");
  String code=callback.getQueryParameter("code");if(code==null||code.isEmpty())throw new IOException("授权未完成");
  JSONObject p=pending;pending=null;vault.delete("pending");
  JSONObject t=raw(new Request.Builder().url(str(discover(),"token_endpoint")).post(new FormBody.Builder().add("grant_type","authorization_code").add("client_id",str(p,"client_id")).add("code",code).add("redirect_uri",CALLBACK).add("code_verifier",str(p,"verifier")).add("resource",ORIGIN).build()).build());
  save(t,str(p,"client_id"),"");
 }
 private void save(JSONObject t,String client,String previous)throws Exception{
  if(str(t,"access_token").isEmpty()||!"bearer".equalsIgnoreCase(t.optString("token_type","Bearer")))throw new IOException("OAuth 返回无效令牌");
  if(str(t,"refresh_token").isEmpty()&&!previous.isEmpty())t.put("refresh_token",previous);
  t.put("client_id",client);t.put("expires_at",System.currentTimeMillis()+1000L*Math.max(1,t.optLong("expires_in",900)));
  token=t;vault.put("token",t);
 }
 synchronized String bearer()throws Exception{
  if(!loggedIn())throw new Failure(401,"请先登录");
  if(token.optLong("expires_at")>System.currentTimeMillis()+30000)return str(token,"access_token");
  String refresh=str(token,"refresh_token"),client=str(token,"client_id");
  if(refresh.isEmpty())throw new Failure(401,"会话已过期，请重新登录");
  JSONObject t=raw(new Request.Builder().url(str(discover(),"token_endpoint")).post(new FormBody.Builder().add("grant_type","refresh_token").add("client_id",client).add("refresh_token",refresh).add("resource",ORIGIN).build()).build());save(t,client,refresh);return str(token,"access_token");
 }
 synchronized void logout(){
  try{if(token!=null){String rt=str(token,"refresh_token");String value=rt.isEmpty()?str(token,"access_token"):rt;raw(new Request.Builder().url(str(discover(),"revocation_endpoint")).post(new FormBody.Builder().add("client_id",str(token,"client_id")).add("token",value).build()).build());}}catch(Exception ignored){}finally{clear();}
 }
 Request request(String method,String path,RequestBody body)throws Exception{
  if(!path.startsWith("/")||path.startsWith("//"))throw new IOException("无效接口地址");
  return new Request.Builder().url(ORIGIN+"/api/v1"+path).header("Authorization","Bearer "+bearer()).header("Accept","application/json").method(method,body).build();
 }
 JSONObject call(String method,String path,JSONObject body)throws Exception{
  RequestBody b=body==null?((method.equals("POST")||method.equals("PUT")||method.equals("PATCH"))?RequestBody.create("{}",JSON):null):RequestBody.create(body.toString(),JSON);
  return unwrap(raw(request(method,path,b)));
 }
 JSONObject get(String p)throws Exception{return call("GET",p,null);}
 JSONObject post(String p,JSONObject o)throws Exception{return call("POST",p,o);}
 JSONObject put(String p,JSONObject o)throws Exception{return call("PUT",p,o);}
 JSONObject patch(String p,JSONObject o)throws Exception{return call("PATCH",p,o);}
 JSONObject delete(String p,JSONObject o)throws Exception{return call("DELETE",p,o);}
 JSONObject binary(String method,String path,RequestBody body)throws Exception{return unwrap(raw(request(method,path,body)));}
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
  private SecretKey key()throws Exception{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(!ks.containsAlias(alias)){KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");kg.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());kg.generateKey();}return (SecretKey)ks.getKey(alias,null);}
  synchronized JSONObject get(String n){try{String s=prefs.getString(n,null);if(s==null)return null;String[] v=s.split(":",2);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(v[0],Base64.NO_WRAP)));return new JSONObject(new String(c.doFinal(Base64.decode(v[1],Base64.NO_WRAP)),StandardCharsets.UTF_8));}catch(Exception e){delete(n);return null;}}
  synchronized void put(String n,JSONObject o)throws Exception{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());String s=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(o.toString().getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);if(!prefs.edit().putString(n,s).commit())throw new IOException("无法安全保存登录");}
  synchronized void delete(String n){prefs.edit().remove(n).apply();}
 }
}
