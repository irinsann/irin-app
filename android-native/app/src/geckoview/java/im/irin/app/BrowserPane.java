package im.irin.app;
import android.widget.FrameLayout;
import org.mozilla.geckoview.*;

final class BrowserPane extends FrameLayout {
 private static GeckoRuntime runtime;
 private final GeckoView view;
 private final GeckoSession session;
 private boolean canBack;
 static void clearResources(MainActivity a){if(runtime==null)runtime=GeckoRuntime.create(a.getApplicationContext());runtime.getStorageController().clearData(StorageController.ClearFlags.ALL_CACHES);}
 BrowserPane(MainActivity a,boolean login){
  super(a);
  if(runtime==null)runtime=GeckoRuntime.create(a.getApplicationContext());
  view=new GeckoView(a);addView(view,-1,-1);
  session=new GeckoSession(new GeckoSessionSettings.Builder().allowJavascript(login).build());
  session.setNavigationDelegate(new GeckoSession.NavigationDelegate(){
   public void onCanGoBack(GeckoSession s,boolean b){canBack=b;}
   public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s,LoadRequest r){
    if(!login&&r.isDirectNavigation&&r.uri.startsWith("data:text/html"))return GeckoResult.fromValue(AllowOrDeny.ALLOW);
    if(!r.uri.startsWith("https://"))return GeckoResult.fromValue(AllowOrDeny.DENY);
    if(!login){if(r.hasUserGesture)a.confirm("打开链接？",()->a.openBrowser(r.uri));return GeckoResult.fromValue(AllowOrDeny.DENY);}
    if(r.target==TARGET_WINDOW_NEW){s.loadUri(r.uri);return GeckoResult.fromValue(AllowOrDeny.DENY);}
    return GeckoResult.fromValue(AllowOrDeny.ALLOW);
   }
  });
  session.setContentDelegate(new GeckoSession.ContentDelegate(){
   public void onExternalResponse(GeckoSession s,WebResponse response){
    if(response.body!=null)a.pool.execute(()->{try{response.body.close();}catch(Exception ignored){}});
    a.toast("授权窗口不允许下载文件");
   }
  });
  session.setPermissionDelegate(new GeckoSession.PermissionDelegate(){});
  session.open(runtime);view.setSession(session);
 }
 void active(boolean yes){if(session.isOpen())session.setActive(yes);}
 boolean back(){if(!canBack)return false;session.goBack();return true;}
 void load(String url){session.loadUri(url);}
 void html(String h){session.load(new GeckoSession.Loader().data(h.replace("src:url('/song.ttf')","src:local(serif)"),"text/html"));}
 void destroy(){view.releaseSession();session.close();}
}
