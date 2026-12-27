package im.irin.app;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import java.io.*;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.*;

final class Updates {
 private final MainActivity a;
 private boolean busy;
 private final OkHttpClient client=new OkHttpClient.Builder().followSslRedirects(false).callTimeout(3,TimeUnit.MINUTES).build();
 Updates(MainActivity activity){a=activity;}
 private static final String REPO="irinsann/irin-app";
 private Response fetch(String url)throws IOException{
  Response r=client.newCall(new Request.Builder().url(url).header("User-Agent","Irin/"+BuildConfig.VERSION_NAME).build()).execute();
  if(!r.isSuccessful()||r.body()==null){r.close();throw new IOException("GitHub 请求失败（"+r.code()+"）");}
  return r;
 }
 static boolean newer(String v,String installed){
  String[] next=v.split("[.]"),old=installed.split("[.]");
  for(int i=0;i<3;i++){int diff=Integer.compare(Integer.parseInt(next[i]),Integer.parseInt(old[i]));if(diff!=0)return diff>0;}
  return false;
 }
 void check(){
  if(busy)return;busy=true;a.toast("正在检查更新…");
  a.run(()->{
   try(Response r=fetch("https://api.github.com/repos/"+REPO+"/releases/latest")){
    JSONObject release=new JSONObject(r.body().string());
    if(release.optBoolean("draft")||release.optBoolean("prerelease"))throw new IOException("没有可用的正式版");
    return release;
   }
  },release->{
   busy=false;String tag=release.getString("tag_name");
   if(!tag.matches("v[0-9]{1,6}[.][0-9]{1,6}[.][0-9]{1,6}"))throw new IOException("无法识别版本号");
   String version=tag.substring(1);
   if(!newer(version,BuildConfig.VERSION_NAME)){a.alert("已是最新版本","Irin "+BuildConfig.VERSION_NAME);return;}
   JSONArray assets=release.getJSONArray("assets");
   for(String abi:new String[]{Build.SUPPORTED_ABIS[0],"universal"}){
    String name="Irin-"+version+"-"+abi+".apk";
    for(int i=0;i<assets.length();i++){
     JSONObject asset=assets.getJSONObject(i);
     if(!name.equals(asset.optString("name")))continue;
     long size=asset.getLong("size");
     if(size<=0||size>200000000)throw new IOException("安装包大小异常");
     String url="https://github.com/"+REPO+"/releases/download/"+tag+"/"+name;
     new AlertDialog.Builder(a).setTitle("更新至 Irin "+version).setMessage(abi+"  ·  "+MainActivity.bytes(size)+"\n\n"+release.optString("body","")).setNegativeButton("稍后",null).setPositiveButton("下载更新",(dialog,n)->download(url,size,version)).show();return;
    }
   }
   throw new IOException("未找到适配此设备的安装包");
  },()->busy=false);
 }
 private void download(String url,long size,String version){
  if(busy)return;busy=true;
  AlertDialog dialog=new AlertDialog.Builder(a).setTitle("下载更新").setMessage("0%").setCancelable(false).setNegativeButton("取消",null).show();
  java.util.concurrent.atomic.AtomicBoolean stop=new java.util.concurrent.atomic.AtomicBoolean();
  dialog.setOnDismissListener(x->stop.set(true));
  a.run(()->{
   File dir=new File(a.getCacheDir(),"updates");dir.mkdirs();
   File file=new File(dir,"Irin-"+version+".apk");boolean verified=false;
   try{
    try(Response r=fetch(url);InputStream in=r.body().byteStream();FileOutputStream out=new FileOutputStream(file)){
     long count=0,last=-1;byte[] buf=new byte[65536];int n;
     while((n=in.read(buf))!=-1){
      if(stop.get())return (File)null;
      count+=n;if(count>size)throw new IOException("安装包大小异常");out.write(buf,0,n);
      long pct=count*100/size;if(pct!=last){last=pct;a.handler.post(()->dialog.setMessage(pct+"%"));}
     }
     if(count!=size)throw new IOException("下载不完整");
    }
    PackageManager pm=a.getPackageManager();
    PackageInfo archive=pm.getPackageArchiveInfo(file.getPath(),PackageManager.GET_SIGNING_CERTIFICATES);
    PackageInfo installed=pm.getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
    if(archive==null||!a.getPackageName().equals(archive.packageName)||!version.equals(archive.versionName)
       ||archive.getLongVersionCode()<=installed.getLongVersionCode()||archive.signingInfo==null||installed.signingInfo==null
       ||!Arrays.equals(archive.signingInfo.getApkContentsSigners(),installed.signingInfo.getApkContentsSigners()))throw new IOException("应用版本或签名校验失败");
    verified=true;return file;
   }finally{if(!verified)file.delete();}
  },file->{busy=false;boolean cancelled=stop.get();dialog.dismiss();if(file!=null&&!cancelled)install(file);},()->{busy=false;dialog.dismiss();});
 }
 private void install(File file){
  if(!a.getPackageManager().canRequestPackageInstalls()){
   a.confirm("允许 Irin 安装更新后，返回此处继续安装",()->{
    a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));
    a.confirm("继续安装已验证的更新？",()->install(file));
   });return;
  }
  Uri uri=FileProvider.getUriForFile(a,"im.irin.app.updates",file);
  a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
 }
}
