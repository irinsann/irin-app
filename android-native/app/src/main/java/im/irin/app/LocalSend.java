package im.irin.app;

import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.net.Uri;
import android.os.SystemClock;
import android.os.Environment;
import android.provider.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.net.ssl.*;
import org.json.*;
import okhttp3.*;
import okio.BufferedSink;
import static im.irin.app.Api.obj;
import static im.irin.app.LanWire.*;

final class LocalSend {
 private static LanTls identityForProcess;
 private static synchronized LanTls identity()throws Exception{
  if(identityForProcess==null||identityForProcess.self.certificate().getNotAfter().getTime()<System.currentTimeMillis()+3600000)identityForProcess=new LanTls();
  return identityForProcess;
 }
 final MainActivity a;
 final ExecutorService work=Executors.newFixedThreadPool(4);
 final ThreadPoolExecutor incoming=new ThreadPoolExecutor(0,8,15,TimeUnit.SECONDS,new SynchronousQueue<>());
 final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
 final Map<String,Peer> peers=new LinkedHashMap<>();
 final AtomicReference<Batch> receiving=new AtomicReference<>();
 final AtomicBoolean asking=new AtomicBoolean();
 final AtomicBoolean sending=new AtomicBoolean();
 final List<Uri> selected=new ArrayList<>();
 volatile boolean closed,ready,stopped;
 volatile Call current;
 volatile SSLServerSocket server;
 volatile MulticastSocket udp;
 WifiManager.MulticastLock lock;
 LanTls tls;
 InetAddress address,group;
 int prefix;
 String alias;
 AlertDialog prompt;
 final LinearLayout list;
 final TextView state,selection,identity;
 final ProgressBar bar;
 record Peer(String alias,String host,int port,String pin){}
 record Part(String name,long size,String hash,String token){}
 record Source(Uri uri,String name,long size,String type,Inbox.Item staged){}
 static final class Batch{
  final String id=UUID.randomUUID().toString(),host;
  final ConcurrentMap<String,Part> files=new ConcurrentHashMap<>();
  final Set<String> used=ConcurrentHashMap.newKeySet();
  volatile long last=SystemClock.elapsedRealtime();
  Batch(String host){this.host=host;}
 }
 LocalSend(MainActivity host){
  a=host;
  LinearLayout banner=a.banner("LocalSend · 局域网传输","Rinvo");
  identity=a.text("正在连接 Wi-Fi…",14,0xffffffff,false);banner.addView(identity);a.body.addView(banner);a.gap(a.body,Design.GAP);
  LinearLayout box=a.card(a.body);
  state=a.text("正在准备加密连接…",15,a.ink,true);box.addView(state);
  bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(1000);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(a.accent));box.addView(bar,-1,a.dp(12));
  selection=a.text("等待接收，或选择文件发送",14,a.muted,false);box.addView(selection);
  if(!a.imports.lanFiles.isEmpty()){
   selection.setText("已导入 "+a.imports.lanFiles.size()+" 个文件 · 点选接收设备");
   a.action(a.body,"返回导入队列",false,a::sharePage);
  }
  a.actions(a.body,"选择文件",this::pick,"刷新设备",this::refresh);
  a.action(a.body,"取消传输",false,this::cancel);
  a.heading(a.body,"附近设备");list=a.col();a.body.addView(list);
  a.line(a.body,"两端连接同一 Wi-Fi，开启 LocalSend 加密传输。接收前请核对设备与文件。请保持本页在前台。",14,false);
  a.line(a.body,"接收目录 · 下载 / Rinvo",13,false);
  a.handler.post(()->{if(!closed)work.execute(this::start);});
 }
 void ui(Runnable r){a.handler.post(()->{if(!closed&&a.lan==this&&!a.isDestroyed())r.run();});}
 void message(String text){ui(()->state.setText(text));}
 void pick(){
  if(sending.get()||receiving.get()!=null){a.toast("请先完成当前传输");return;}
  a.pick("*/*",true,uris->{
   if(!"localsend".equals(a.current))return;
   if(a.lan==null)a.navigate("localsend");if(a.lan==null)return;
   LocalSend page=a.lan;
   if(uris.size()>50){a.toast("单次最多选择 50 个文件");return;}
   a.imports.lanFiles=Collections.emptyList();page.selected.clear();page.selected.addAll(uris);page.selection.setText("已选 "+uris.size()+" 个文件 · 点选接收设备");
  });
 }
 void start(){
  try{
   ConnectivityManager cm=a.getSystemService(ConnectivityManager.class);
   for(android.net.Network net:cm.getAllNetworks()){
    var caps=cm.getNetworkCapabilities(net);var props=cm.getLinkProperties(net);
    if(caps==null||props==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))continue;
    for(LinkAddress link:props.getLinkAddresses())if(link.getAddress() instanceof Inet4Address&&link.getAddress().isSiteLocalAddress()){
     address=link.getAddress();prefix=link.getPrefixLength();break;
    }
    if(address!=null)break;
   }
   if(address==null)throw new IOException("请连接 Wi-Fi 后刷新");
   NetworkInterface nic=NetworkInterface.getByInetAddress(address);
   group=InetAddress.getByName("224.0.0.167");
   tls=identity();alias="Rinvo "+tls.id.substring(0,4);
   synchronized(this){
    if(closed)return;
    lock=a.getApplicationContext().getSystemService(WifiManager.class).createMulticastLock("Rinvo:LocalSend");
    lock.setReferenceCounted(false);lock.acquire();
    server=(SSLServerSocket)tls.credentials.sslContext().getServerSocketFactory().createServerSocket();
    server.setReuseAddress(true);server.bind(new InetSocketAddress(address,PORT),10);
    udp=new MulticastSocket(null);udp.setReuseAddress(true);udp.bind(new InetSocketAddress(PORT));udp.setNetworkInterface(nic);
    udp.setTimeToLive(1);udp.joinGroup(new InetSocketAddress(group,PORT),nic);
    ready=true;
   }
   ui(()->{identity.setText(alias+"  ·  "+address.getHostAddress()+"\n指纹 "+tls.id.substring(0,16));state.setText("可接收文件");});
   work.execute(this::accept);work.execute(this::listen);announce(true);
  }catch(Exception e){
   cleanup();message(e instanceof BindException?"53317 端口被占用，请关闭其他互传应用后刷新":e instanceof IOException?MainActivity.message(e):"启动失败，请检查局域网权限后刷新");
  }
 }
 boolean local(InetAddress peer){
  if(!(peer instanceof Inet4Address)||!peer.isSiteLocalAddress()||peer.equals(address)||prefix<1)return false;
  byte[] x=address.getAddress(),y=peer.getAddress();
  for(int n=0;n<prefix;n++)if(((x[n/8]^y[n/8])&(128>>(n%8)))!=0)return false;
  return true;
 }
 JSONObject info(){
  return obj("alias",alias,"version","2.1","deviceModel","Android","deviceType","mobile","fingerprint",tls.id,"port",PORT,"protocol","https","download",false);
 }
 void announce(boolean first)throws Exception{
  byte[] bytes=info().put("announce",first).toString().getBytes(StandardCharsets.UTF_8);
  udp.send(new DatagramPacket(bytes,bytes.length,group,PORT));
 }
 void refresh(){
  if(!ready){a.navigate("localsend");return;}
  peers.clear();list.removeAllViews();
  work.execute(()->{try{announce(true);message("已刷新，等待设备响应");}catch(Exception e){message("刷新失败，请检查 Wi-Fi");}});
 }
 void remember(InetAddress addr,JSONObject data){
  String pin=data.optString("fingerprint").replace(":","").toUpperCase(Locale.ROOT);
  int port=data.optInt("port",PORT);
  if(!pin.matches("[A-F0-9]{64}")||pin.equals(tls.id)||port<1024||port>65535||!"https".equals(data.optString("protocol","https")))return;
  String name=data.optString("alias","LocalSend").replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim();
  if(name.isEmpty()||name.length()>80)return;
  Peer peer=new Peer(name,addr.getHostAddress(),port,pin);
  ui(()->{
   String key=peer.host()+":"+port;
   if(peer.equals(peers.get(key))||peers.size()>=64)return;
   if(peers.containsKey(key)){message("附近设备信息变化，请刷新后核对指纹");return;}
   peers.put(key,peer);
   a.listItem(list,name,peer.host()+"  ·  "+pin.substring(0,12),()->choose(peer));
  });
 }
 void listen(){
  long last=0;
  while(!closed&&ready){
   try{
    DatagramPacket packet=new DatagramPacket(new byte[4096],4096);udp.receive(packet);
    if(!local(packet.getAddress()))continue;
    JSONObject meta=new JSONObject(new String(packet.getData(),0,packet.getLength(),StandardCharsets.UTF_8));
    remember(packet.getAddress(),meta);
    long now=SystemClock.elapsedRealtime();
    if(meta.optBoolean("announce")&&now-last>500){last=now;announce(false);}
   }catch(SocketException e){break;}catch(Exception ignored){}
  }
 }
 void accept(){
  while(!closed&&ready){
   try{
    Socket socket=server.accept();
    if(!local(socket.getInetAddress())||closed){socket.close();continue;}
    sockets.add(socket);
    try{incoming.execute(()->serve(socket));}catch(RejectedExecutionException e){sockets.remove(socket);socket.close();}
   }catch(IOException e){break;}
  }
 }
 void serve(Socket socket){
  try(socket){
   socket.setSoTimeout(20000);
   OutputStream out=socket.getOutputStream();
   try{
    LanWire req=new LanWire(socket.getInputStream());String host=socket.getInetAddress().getHostAddress();
    if(req.expect){out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.US_ASCII));out.flush();}
    if("GET".equals(req.method)&&"info".equals(req.path)){respond(out,200,info());return;}
    if(!"POST".equals(req.method)){respond(out,405,null);return;}
    switch(req.path){
     case "register"->{remember(socket.getInetAddress(),req.json());respond(out,200,info());}
     case "prepare-upload"->prepare(host,req.json(),out);
     case "upload"->receive(host,req,out);
     case "cancel"->{Batch b=receiving.get();if(b!=null&&host.equals(b.host)&&b.id.equals(req.params.get("sessionId")))receiving.compareAndSet(b,null);respond(out,200,null);}
     default->respond(out,404,null);
    }
   }catch(Exception e){respond(out,400,null);}
  }catch(Exception ignored){}finally{sockets.remove(socket);}
 }
 void prepare(String host,JSONObject body,OutputStream out)throws Exception{
  Batch old=receiving.get();
  if(old!=null&&SystemClock.elapsedRealtime()-old.last>120000)receiving.compareAndSet(old,null);
  if(receiving.get()!=null||!asking.compareAndSet(false,true)){respond(out,409,null);return;}
  CompletableFuture<Boolean> decision=new CompletableFuture<>();
  try{
   JSONObject files=body.getJSONObject("files"),tokens=new JSONObject();
   if(files.length()<1||files.length()>50){respond(out,400,null);return;}
   Batch batch=new Batch(host);long total=0;
   StringBuilder names=new StringBuilder();Set<String> unique=new HashSet<>();
   Iterator<String> keys=files.keys();
   while(keys.hasNext()){
    String key=keys.next();JSONObject item=files.getJSONObject(key);
    long size=item.getLong("size");String file=name(item.getString("fileName"));
    String hash=item.isNull("sha256")?"":item.optString("sha256");
    if(key.isEmpty()||key.length()>128||size<0||size>MAX-total||!unique.add(file)||(!hash.isEmpty()&&!hash.matches("[a-fA-F0-9]{64}"))){respond(out,400,null);return;}
    String token=UUID.randomUUID().toString();
    batch.files.put(key,new Part(file,size,hash,token));tokens.put(key,token);total+=size;
    names.append("\n").append(file).append("  ·  ").append(MainActivity.bytes(size));
   }
   String detail=host+" 发来 "+files.length()+" 个文件，共 "+MainActivity.bytes(total)+"\n"+names;
   ui(()->{
    if(decision.isDone()||!a.hasWindowFocus()){decision.complete(false);return;}
    prompt=new AlertDialog.Builder(a).setTitle("接收局域网文件？").setMessage(detail)
     .setPositiveButton("接收",(d,i)->decision.complete(true)).setNegativeButton("拒绝",(d,i)->decision.complete(false))
     .setOnCancelListener(d->decision.complete(false)).show();
   });
   boolean ok;
   try{ok=decision.get(60,TimeUnit.SECONDS);}catch(TimeoutException e){ok=false;}
   if(closed||!ok){respond(out,403,null);return;}
   batch.last=SystemClock.elapsedRealtime();receiving.set(batch);
   message("已接受，等待传输");respond(out,200,obj("sessionId",batch.id,"files",tokens));
  }finally{
   decision.complete(false);ui(()->{if(prompt!=null){prompt.dismiss();prompt=null;}});asking.set(false);
  }
 }
 void progress(String verb,String file,long bytes,long total){
  ui(()->{state.setText(verb+" · "+file+"\n"+MainActivity.bytes(bytes)+" / "+MainActivity.bytes(total));bar.setProgress(total==0?1000:(int)(bytes*1000/total));});
 }
 void receive(String host,LanWire req,OutputStream out)throws Exception{
  Batch b=receiving.get();String key=req.params.getOrDefault("fileId","");
  Part f=b==null?null:b.files.get(key);
  if(b==null||f==null||!b.host.equals(host)||!b.id.equals(req.params.get("sessionId"))||
     !f.token().equals(req.params.get("token"))||SystemClock.elapsedRealtime()-b.last>120000||!b.used.add(key)){
   respond(out,403,null);return;
  }
  ContentResolver cr=a.getContentResolver();Uri uri=null;
  try{
   ContentValues data=new ContentValues();
   data.put(MediaStore.MediaColumns.DISPLAY_NAME,f.name());
   data.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Rinvo");
   data.put(MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream");data.put(MediaStore.MediaColumns.IS_PENDING,1);
   uri=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,data);
   if(uri==null)throw new IOException();
   MessageDigest md=MessageDigest.getInstance("SHA-256");long[] last={0};
   long size;
   try(OutputStream target=new DigestOutputStream(Objects.requireNonNull(cr.openOutputStream(uri,"w")),md)){
    size=req.transfer(target,f.size(),n->{
     if(closed||receiving.get()!=b)throw new InterruptedIOException();
     long now=SystemClock.elapsedRealtime();b.last=now;
     if(now-last[0]>=250){last[0]=now;progress("接收",f.name(),n,f.size());}
    });
   }
   if(closed||receiving.get()!=b||size!=f.size()||(!f.hash().isEmpty()&&!hex(md.digest()).equalsIgnoreCase(f.hash()))){
    message("文件未完成或校验失败");respond(out,422,null);return;
   }
   data.clear();data.put(MediaStore.MediaColumns.IS_PENDING,0);
   if(cr.update(uri,data,null,null)!=1)throw new IOException();
   uri=null;progress("已保存至下载 / Rinvo",f.name(),size,size);respond(out,200,null);
  }catch(Exception e){message("接收未完成 · "+f.name());throw e;}
  finally{
   b.files.remove(key);if(b.files.isEmpty())receiving.compareAndSet(b,null);
   if(uri!=null)cr.delete(uri,null,null);
  }
 }
 static String uniqueName(String raw,Set<String> names){
  String base=raw.replaceAll("[\\p{Cntrl}\\p{Cf}/\\\\]","_").trim();
  if(base.isEmpty()||base.startsWith("."))base="文件"+base;
  int dot=base.lastIndexOf('.');
  String extension=dot>0&&base.length()-dot<=15?base.substring(dot):"";
  String stem=base.substring(0,base.length()-extension.length());
  for(int n=1;;n++){
   String tail=(n==1?"":" ("+n+")")+extension;
   while((stem+tail).getBytes(StandardCharsets.UTF_8).length>220)stem=stem.substring(0,stem.offsetByCodePoints(stem.length(),-1));
   String result=name(stem+tail);
   if(names.add(result.toLowerCase(Locale.ROOT)))return result;
  }
 }
 void choose(Peer p){
  List<Inbox.Item> staged=a.imports.lanFiles;
  if(selected.isEmpty()&&staged.isEmpty()){pick();return;}
  if(sending.get())return;
  List<Uri> uris=new ArrayList<>(selected);
  a.run(()->{
   Set<String> names=new HashSet<>();List<Source> files=new ArrayList<>();ContentResolver cr=a.getContentResolver();long total=0;
   for(Inbox.Item item:staged){
    if(!item.file.isFile()||item.file.length()!=item.size)throw new IOException("请重新导入文件");
    if(item.size>MAX-total)throw new IOException("一次最多传输 32 GiB");
    total+=item.size;files.add(new Source(null,uniqueName(item.name,names),item.size,item.mime,item));
   }
   for(Uri uri:uris){
    try(Cursor c=cr.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
     if(c==null||!c.moveToFirst()||c.isNull(1))throw new IOException("请先将文件保存到本机");
     long n=c.getLong(1);
     if(n<0||n>MAX-total)throw new IOException("一次最多传输 32 GiB");total+=n;
     files.add(new Source(uri,uniqueName(Inbox.safeName(c.getString(0)),names),n,Objects.toString(cr.getType(uri),"application/octet-stream"),null));
    }
   }return files;
  },files->{
   if(closed)return;
   StringBuilder details=new StringBuilder(p.host()+"\n指纹 "+p.pin()+"\n");
   for(Source f:files)details.append("\n").append(f.name()).append(" · ").append(MainActivity.bytes(f.size()));
   new AlertDialog.Builder(a).setTitle("发送至 "+p.alias()+"？").setMessage(details)
    .setNegativeButton("取消",null).setPositiveButton("发送",(d,i)->send(p,files,"")).show();
  });
 }
 void send(Peer p,List<Source> files,String pin){
  if(closed||!sending.compareAndSet(false,true))return;
  stopped=false;message("等待对方确认…");
  work.execute(()->{
   OkHttpClient client=null;String session=null;
   String base="https://"+p.host()+":"+p.port()+API;
   boolean needPin=false;
   try{
    client=tls.client(p.host(),p.pin());
    JSONObject meta=new JSONObject();Map<String,Source> sources=new LinkedHashMap<>();
    for(Source file:files){
     String key=UUID.randomUUID().toString();sources.put(key,file);
     meta.put(key,obj("id",key,"fileName",file.name(),"fileType",file.type(),"size",file.size()));
    }
    RequestBody body=RequestBody.create(obj("info",info(),"files",meta).toString(),MediaType.get("application/json"));
    HttpUrl.Builder prepare=HttpUrl.get(base+"prepare-upload").newBuilder();
    if(!pin.isEmpty())prepare.addQueryParameter("pin",pin);
    current=client.newCall(new Request.Builder().url(prepare.build()).post(body).build());
    if(stopped||closed)throw new InterruptedIOException();
    JSONObject tokens;
    try(Response response=current.execute()){
     if(response.code()==401){needPin=true;return;}
     if(response.code()==204){message("对方已处理请求");return;}
     if(!response.isSuccessful())throw new IOException("对方拒绝或正忙（"+response.code()+"）");
     JSONObject data=new JSONObject(response.peekBody(262144).string());
     session=data.getString("sessionId");tokens=data.getJSONObject("files");
    }
    int sent=0;
    for(String key:sources.keySet()){
     if(!tokens.has(key)||tokens.isNull(key))continue;
     Source f=sources.get(key);
     HttpUrl url=HttpUrl.get(base+"upload").newBuilder().addQueryParameter("sessionId",session)
      .addQueryParameter("fileId",key).addQueryParameter("token",tokens.getString(key)).build();
     RequestBody upload=new RequestBody(){
      public MediaType contentType(){return MediaType.get("application/octet-stream");}
      public long contentLength(){return f.size();}
      public void writeTo(BufferedSink sink)throws IOException{
       try(InputStream in=f.staged()!=null?new FileInputStream(f.staged().file):a.getContentResolver().openInputStream(f.uri())){
        if(in==null)throw new IOException("文件无法读取");
        byte[] buf=new byte[65536];int n;long written=0,last=0;
        while((n=in.read(buf))!=-1){
         if(closed||stopped||n>f.size()-written)throw new InterruptedIOException();
         sink.write(buf,0,n);written+=n;long now=SystemClock.elapsedRealtime();
         if(now-last>250){last=now;progress("发送",f.name(),written,f.size());}
        }
        if(written!=f.size())throw new IOException("文件大小已变化");
       }
      }
     };
     current=client.newCall(new Request.Builder().url(url).post(upload).build());
     if(stopped||closed)throw new InterruptedIOException();
     try(Response res=current.execute()){if(!res.isSuccessful())throw new IOException("接收失败（"+res.code()+"）");}
     if(f.staged()!=null){
      a.inbox.remove(f.staged());
      ui(()->a.imports.sent(f.staged(),this));
     }
     sent++;progress("已发送",f.name(),f.size(),f.size());
    }
    session=null;message("已发送 "+sent+" / "+files.size()+" 个文件");
   }catch(Exception e){message(stopped?"已取消":"发送失败，请刷新设备并检查加密设置");}
   finally{
    if(session!=null&&client!=null&&!closed){
     try(Response ignored=client.newCall(new Request.Builder().url(HttpUrl.get(base+"cancel").newBuilder()
      .addQueryParameter("sessionId",session).build()).post(RequestBody.create(new byte[0],null)).build()).execute()){}catch(Exception ignored){}
    }
    if(client!=null)client.connectionPool().evictAll();
    current=null;sending.set(false);
    if(needPin&&!stopped)ui(()->{
     MainActivity.Form form=a.new Form();EditText input=form.field("接收设备显示的 PIN","",false);
     input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
     form.show("输入接收码","继续",()->obj("pin",input.getText().toString()),j->send(p,files,j.optString("pin")));
    });
   }
  });
 }
 void cancel(){
  stopped=true;Call c=current;if(c!=null)c.cancel();receiving.set(null);
  if(prompt!=null)prompt.cancel();message("已取消");
 }
 synchronized void cleanup(){
  ready=false;
  if(udp!=null)udp.close();
  try{if(server!=null)server.close();}catch(IOException ignored){}
  for(Socket s:sockets)try{s.close();}catch(Exception ignored){}
  if(lock!=null&&lock.isHeld())lock.release();
 }
 void close(){
  closed=true;cancel();cleanup();work.shutdownNow();incoming.shutdownNow();
 }
}
