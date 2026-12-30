package im.irin.app;

import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.widget.*;
import java.util.*;
import java.io.*;
import okhttp3.*;
import org.json.*;
import static im.irin.app.Api.*;

final class SiteLibrary {
 static final int TREE=847;
 static final int MAX=20*1024*1024;
 final MainActivity a;
 final Modules m;
 final List<Entry> files=new ArrayList<>();
 final Set<String> visited=new HashSet<>();
 long total;
 record Entry(String path,Uri uri,long size){}
 SiteLibrary(MainActivity host){a=host;m=a.modules;}
 void open(){
  a.page("HTML 托管");a.heading(a.body,"HTML 托管");
  a.actions(a.body,"HTML 文件",()->a.pick("*/*",false,list->{if(!list.isEmpty())new SiteLibrary(a).inspect(list.get(0),false);}),
   "网站文件夹",()->a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),TREE));
  a.line(a.body,"静态网站 · 根目录放 index.html，资源使用相对路径。最多 200 个文件、20 MiB。",14,false);
  load("");
 }
 void load(String cursor){
  int generation=a.epoch;
  a.run(()->a.api.call("GET","/sites"+(cursor.isEmpty()?"":"?cursor="+path(cursor)),null),r->{
   if(generation!=a.epoch)return;
   JSONArray items=array(r,"items");
   if(items.length()==0&&cursor.isEmpty())a.empty(a.body,"暂无托管网站");
   for(int i=0;i<items.length();i++){
    JSONObject site=items.getJSONObject(i);String url=str(site,"url");
    LinearLayout c=a.card(a.body);a.line(c,str(site,"name"),18,true);
    a.line(c,site.optInt("count")+" 个文件 · "+MainActivity.bytes(site.optLong("size")),14,false);
    a.actions(c,"复制链接",()->a.copy(url),"打开网站",()->a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url))));
    a.actions(c,"分享",()->a.shareText(url),"下线",()->a.confirm("下线并删除此网站的所有文件？",()->a.run(()->a.api.delete("/sites?id="+path(str(site,"id")),null),d->open())));
   }
   String next=str(r,"cursor");if(!next.isEmpty())a.action(a.body,"加载更多",false,()->load(next));
  });
 }
 void add(String name,Uri uri,long size)throws IOException{
  if(files.size()>=200||(total+=Math.max(0,size))>MAX)throw new IOException("超过 200 个文件或 20 MiB");
  if(name.length()>400||!name.toLowerCase(Locale.ROOT).matches(".+\\.(html?|js|mjs|css|json|txt|svg|png|jpe?g|gif|ico|webp|avif|woff2?|ttf|otf|mp3|mp4|webm|wav|wasm)"))throw new IOException("不支持此文件，请先移出网站目录："+name);
  files.add(new Entry(name,uri,size));
 }
 void walk(Uri tree,String id,String prefix,int depth)throws Exception{
  if(depth>16||visited.size()>300||!visited.add(id))throw new IOException("文件夹层级或数量超出限制");
  try(var c=a.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,id),new String[]{Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_SIZE},null,null,null)){
   if(c==null)throw new IOException("无法列出文件夹");
   while(c.moveToNext()){
    String child=c.getString(0),name=c.getString(1);if(name.startsWith("."))continue;
    if(name.matches(".*[/\\\\%?#].*"))throw new IOException("文件名不能包含 /、反斜线、%、? 或 #");
    if(Document.MIME_TYPE_DIR.equals(c.getString(2)))walk(tree,child,prefix+name+"/",depth+1);
    else add(prefix+name,DocumentsContract.buildDocumentUriUsingTree(tree,child),c.getLong(3));
   }
  }
 }
 void inspect(Uri uri,boolean tree){
  int gen=a.epoch;
  a.run(()->{
   files.clear();visited.clear();total=0;
   if(tree){
    String id=DocumentsContract.getTreeDocumentId(uri);
    walk(uri,id,"",0);
    if(files.stream().noneMatch(f->f.path().equals("index.html")||f.path().equals("index.htm")))throw new IOException("请在文件夹根目录放置 index.html");
    return id.substring(Math.max(id.lastIndexOf(':'),id.lastIndexOf('/'))+1);
   }
   String name=m.fileName(uri);if(!name.toLowerCase(Locale.ROOT).matches(".+\\.html?"))throw new IOException("请选择 HTML 文件");
   try(var fd=a.getContentResolver().openFileDescriptor(uri,"r")){add(name,uri,fd.getStatSize());}
   return name;
  },name->{
   if(gen!=a.epoch)return;
   MainActivity.Form f=a.new Form();EditText label=f.field("网站名称",name,false);
   a.line(f.content,"链接公开访问，任何持有链接的人均可查看以下文件。请确认不含个人资料或密钥。隐藏文件已跳过。",15,true);
   for(Entry x:files)a.line(f.content,x.path(),13,false);
   f.show("发布 "+files.size()+" 个文件","确认发布",()->{
    String title=m.value(label);if(title.isEmpty()||title.length()>100)throw new IOException("网站名称为 1–100 字");
    return obj("title",title);
   },data->{
    a.toast("正在上传网站…");a.run(()->publish(str(data,"title")),site->{
     if(a.epoch==gen)open();a.copy(site.getString("url"));
    });
   });
  });
 }
 JSONObject publish(String name)throws Exception{
  MultipartBody.Builder form=new MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("name",name);
  JSONArray paths=new JSONArray();long bytes=0;
  for(Entry f:files){
   ByteArrayOutputStream out=new ByteArrayOutputStream();
   try(InputStream in=a.getContentResolver().openInputStream(f.uri())){
    if(in==null)throw new IOException("读取失败："+f.path());
    byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){if((bytes+=n)>MAX)throw new IOException("站点超过 20 MiB");out.write(b,0,n);}
   }
   form.addFormDataPart("file"+paths.length(),"part",RequestBody.create(out.toByteArray(),Api.BIN));paths.put(f.path());
  }
  return a.api.binary("POST","/sites",form.addFormDataPart("paths",paths.toString()).build());
 }
}
