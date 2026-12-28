package im.irin.app;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import org.json.*;
import okhttp3.*;
import okio.BufferedSink;
import java.io.*;
import java.util.*;
import java.security.*;
import java.nio.charset.StandardCharsets;

final class Inbox {
 static final long MAX=20L*1024*1024*1024;
 final Context context;final File directory;
 Inbox(Context c){context=c;directory=new File(c.getFilesDir(),"share-inbox-v2");directory.mkdirs();}
 interface Progress {void update(String label,long n,long total);}
 static class Item{
  final File file,metadata;final String name,mime,sha,media;final long size;
  Item(File f,File meta,JSONObject j){file=f;metadata=meta;name=Api.str(j,"name");mime=Api.str(j,"mime");sha=Api.str(j,"sha");media=Api.str(j,"media");size=j.optLong("size");}
 }
 static String safeName(String s){if(s==null)s="文件";StringBuilder clean=new StringBuilder();for(char c:s.toCharArray())clean.append(c<32||c==127||c=='/'||c==92?'_':c);s=clean.toString().trim();if(s.isEmpty()||s.equals(".")||s.equals(".."))s="文件";return s.length()>240?s.substring(0,240):s;}
 static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();}
 synchronized List<Item> items(){ArrayList<Item> out=new ArrayList<>();File[] fs=directory.listFiles((d,n)->n.endsWith(".json"));if(fs!=null)for(File meta:fs)try{JSONObject j=new JSONObject(read(meta));File f=new File(directory,meta.getName().replace(".json",".bin"));if(f.isFile()&&f.length()==j.optLong("size"))out.add(new Item(f,meta,j));}catch(Exception ignored){}out.sort(Comparator.comparingLong(x->x.metadata.lastModified()));return out;}
 static String read(File f)throws IOException{try(InputStream in=new FileInputStream(f);ByteArrayOutputStream o=new ByteArrayOutputStream()){byte[] b=new byte[4096];int r;while((r=in.read(b))!=-1){if(o.size()+r>100000)throw new IOException("Invalid metadata");o.write(b,0,r);}return o.toString("UTF-8");}}
 Item stage(Uri uri,Progress progress)throws Exception{
  if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null||uri.getAuthority().equals(context.getPackageName()+".updates"))throw new IOException("仅接受 Android 授权的文件 URI");
  ContentResolver cr=context.getContentResolver();String name="文件",mime=null;long expected=-1;
  try{mime=cr.getType(uri);}catch(RuntimeException ignored){}
  try(Cursor c=cr.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){if(c!=null&&c.moveToFirst()){if(!c.isNull(0))name=c.getString(0);if(!c.isNull(1))expected=c.getLong(1);}}catch(Exception ignored){}
  if((mime==null||mime.equals("application/octet-stream"))&&name!=null){
   int dot=name.lastIndexOf('.');
   if(dot>=0)mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot+1).toLowerCase(Locale.ROOT));
  }
  if(expected>MAX)throw new IOException("单个文件超过云盘 20 GiB 上限");
  try(InputStream in=cr.openInputStream(uri)){if(in==null)throw new IOException("无法读取分享的文件");return stageStream(in,safeName(name),mime,expected,progress);}
 }
 Item stageText(String s,Progress p)throws Exception{byte[] bytes=s.getBytes(StandardCharsets.UTF_8);return stageStream(new ByteArrayInputStream(bytes),"分享文本.txt","text/plain",bytes.length,p);}
 private Item stageStream(InputStream in,String name,String mime,long expected,Progress p)throws Exception{
  if(items().size()>=50)throw new IOException("待上传队列最多50个文件");
  String id=UUID.randomUUID().toString();File f=new File(directory,id+".bin"),meta=new File(directory,id+".json");MessageDigest digest=MessageDigest.getInstance("SHA-256");long n=0;
  try{try(OutputStream out=new FileOutputStream(f)){byte[] b=new byte[65536];int r;while((r=in.read(b))!=-1){n+=r;if(n>MAX)throw new IOException("文件超过20 GiB");out.write(b,0,r);digest.update(b,0,r);if(p!=null)p.update("正在读取 "+name,n,expected);}}
   if(expected>0&&n!=expected)throw new IOException("文件读取大小不一致");
   String t=mime!=null&&mime.matches("[a-zA-Z0-9.+-]+/[a-zA-Z0-9.+-]+")?mime:"application/octet-stream";
   String media=ImportMedia.inspect(f);
   if(!media.isEmpty()&&t.equals("application/octet-stream"))t=media;
   JSONObject j=Api.obj("name",name,"mime",t,"size",n,"media",media,"sha",hex(digest.digest()));try(FileOutputStream out=new FileOutputStream(meta)){out.write(j.toString().getBytes(StandardCharsets.UTF_8));}
   return new Item(f,meta,j);
  }catch(Exception e){f.delete();meta.delete();throw e;}
 }
 void classifyLegacy()throws Exception{
  for(Item i:items()){
   JSONObject j=new JSONObject(read(i.metadata));
   if(j.has("media"))continue;
   j.put("media",ImportMedia.inspect(i.file));
   File tmp=new File(directory,i.metadata.getName()+".tmp");
   try{
    try(FileOutputStream out=new FileOutputStream(tmp)){out.write(j.toString().getBytes(StandardCharsets.UTF_8));}
    synchronized(this){if(i.metadata.exists())tmp.renameTo(i.metadata);}
   }finally{tmp.delete();}
  }
 }
 synchronized void remove(Item i){i.metadata.delete();i.file.delete();}
 static JSONObject upload(Api api,Item i,String parent,Progress progress)throws Exception{
  JSONObject start=api.post("/drive/uploads",Api.obj("name",i.name,"size",i.size,"mime",i.mime,"parent_id",parent==null||parent.isEmpty()?null:parent,"fingerprint","sha256:"+i.sha));
  JSONObject upload=Api.item(start,"upload");String id=Api.str(upload,"id");if(id.isEmpty())throw new IOException("未收到上传任务");
  long partSize=upload.optLong("part_size",32L*1024*1024);if(partSize<=0)throw new IOException("无效分片大小");
  int count="single".equals(Api.str(upload,"mode"))?1:(int)((i.size+partSize-1)/partSize);
  Set<Integer> complete=new HashSet<>();JSONArray done=Api.array(start,"parts");
  for(int x=0;x<done.length();x++){JSONObject part=done.optJSONObject(x);if(part!=null)complete.add(part.optInt("part_number"));}
  for(int p=1;p<=count;p++){
   long offset=(p-1)*partSize,len=Math.min(partSize,i.size-offset);if(complete.contains(p)){if(progress!=null)progress.update(i.name,offset+len,i.size);continue;}
   final long from=offset,length=len;RequestBody body=new RequestBody(){
    @Override public MediaType contentType(){return Api.BIN;}
    @Override public long contentLength(){return length;}
    @Override public void writeTo(BufferedSink sink)throws IOException{try(RandomAccessFile r=new RandomAccessFile(i.file,"r")){r.seek(from);byte[] b=new byte[65536];long n=0;while(n<length){int read=r.read(b,0,(int)Math.min(b.length,length-n));if(read<0)throw new EOFException("文件内容不完整");sink.write(b,0,read);n+=read;if(progress!=null)progress.update(i.name,from+n,i.size);}}}
   };
   api.binary("PUT","/drive/uploads/"+Api.path(id)+"/parts/"+p,body);
  }
  JSONObject result=api.post("/drive/uploads/"+Api.path(id)+"/complete",Api.obj());
  if(Api.str(Api.item(result,"item"),"id").isEmpty())throw new IOException("上传未完成");
  return result;
 }
}
