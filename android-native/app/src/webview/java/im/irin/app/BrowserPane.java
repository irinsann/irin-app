package im.irin.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import org.json.*;
import static im.irin.app.Api.*;
final class BrowserPane extends FrameLayout {
 private static InputStream editorFont(android.content.res.Resources resources) throws IOException {
  java.nio.ByteBuffer bytes=new android.graphics.fonts.Font.Builder(resources,R.font.irin_song)
    .build().getBuffer().asReadOnlyBuffer();
  bytes.rewind();
  return new InputStream(){
   @Override public int read(){return bytes.hasRemaining()?bytes.get()&255:-1;}
   @Override public int read(byte[] dst,int off,int len){
    if(off<0||len<0||off>dst.length-len)throw new IndexOutOfBoundsException();
    if(len==0)return 0;
    if(!bytes.hasRemaining())return -1;
    int count=Math.min(len,bytes.remaining());
    bytes.get(dst,off,count);
    return count;
   }
   @Override public int available(){return bytes.remaining();}
  };
 }

 final WebView web;
 static void clearResources(MainActivity a){WebView v=new WebView(a);v.clearCache(true);v.destroy();}
 BrowserPane(MainActivity a,boolean login){
  super(a);web=new WebView(a);addView(web,-1,-1);
  if(!login){configure(web,a,a.modules);return;}
  WebSettings prefs=web.getSettings();prefs.setJavaScriptEnabled(true);prefs.setDomStorageEnabled(true);
  prefs.setAllowFileAccess(false);prefs.setAllowContentAccess(false);prefs.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  prefs.setSupportMultipleWindows(false);prefs.setJavaScriptCanOpenWindowsAutomatically(true);
  CookieManager.getInstance().setAcceptCookie(true);
  web.setWebChromeClient(new WebChromeClient(){public void onPermissionRequest(PermissionRequest r){r.deny();}});
  web.setWebViewClient(new WebViewClient(){
   public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return !"https".equals(r.getUrl().getScheme());}
   public void onPageFinished(WebView w,String url){CookieManager.getInstance().flush();}
  });
  web.setDownloadListener((u,agent,content,mime,size)->a.toast("授权窗口不允许下载文件"));
 }
 void html(String h){web.loadDataWithBaseURL("https://notes.invalid/",h,"text/html","UTF-8",null);}
 void load(String url){web.loadUrl(url);}
 boolean back(){if(!web.canGoBack())return false;web.goBack();return true;}
 void active(boolean yes){if(yes)web.onResume();else web.onPause();}
 void destroy(){web.stopLoading();removeAllViews();web.destroy();}
 void configure(WebView preview,MainActivity a,Modules m){
  preview.setVerticalScrollBarEnabled(false);preview.setHorizontalScrollBarEnabled(false);preview.setBackgroundColor(a.paper);
  WebSettings prefs=preview.getSettings();prefs.setJavaScriptEnabled(false);prefs.setAllowContentAccess(false);prefs.setAllowFileAccess(false);prefs.setCacheMode(WebSettings.LOAD_NO_CACHE);
  preview.setWebViewClient(new WebViewClient(){
   @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest req){
    Uri u=req.getUrl();
    if("https".equals(u.getScheme())&&"notes.invalid".equals(u.getHost())&&u.getFragment()!=null)return false;
    if(req.hasGesture()&&"https".equals(u.getScheme()))a.confirm("打开外部链接？\n"+u,()->a.openBrowser(u.toString()));
    return true;
   }
   @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest req){
    String url=req.getUrl().toString();
    try{
     if(url.equals("https://notes.invalid/song.ttf"))return new WebResourceResponse("font/ttf",null,editorFont(a.getResources()));
     if("assets.irin.im".equals(req.getUrl().getHost())){
      m.URIcheck(url);String mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(url).toLowerCase(Locale.ROOT));
      if(mime!=null&&mime.startsWith("image/")&&!mime.contains("svg"))return new WebResourceResponse(mime,null,m.original(url));
     }
    }catch(Exception ignored){}
    return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
   }
  });
 }
}
