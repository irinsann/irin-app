package im.irin.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.concurrent.*;
import java.io.*;

final class MediaShelf {
 static final int REQUEST=406;
 final MainActivity a;
 final boolean multi,video,live;
 final Consumer<List<Uri>> callback;
 final EditorialDialog dialog;
 final GalleryState screen=new GalleryState();
 final LinkedHashSet<Uri> selected=new LinkedHashSet<>();
 final List<Asset> all=new ArrayList<>(),visible=new ArrayList<>();
 final Map<Uri,Uri> links=new HashMap<>();
 final Set<Uri> clips=ConcurrentHashMap.newKeySet(),checked=ConcurrentHashMap.newKeySet();
 final ExecutorService executor=Executors.newFixedThreadPool(3);
 final LruCache<Uri,Bitmap> cache=new LruCache<>(48);
 record Asset(Uri uri,String name,String folder,boolean video,long size){}
 String folder="";
 volatile int generation;
 MediaShelf(MainActivity host,boolean videos,boolean multiple,boolean liveMode,Consumer<List<Uri>> consumer){
  a=host;video=videos;multi=multiple;live=liveMode;callback=consumer;
  dialog=new EditorialDialog(a);dialog.setActionEnabled(false);dialog.media(this);
  dialog.setOnDismissListener(x->{generation++;executor.shutdownNow();cache.evictAll();if(a.shelf==this)a.shelf=null;});
 }
 void preview(Asset item){
   if(item.video()){
    Dialog player=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);VideoView view=new VideoView(a);
    player.setContentView(view);view.setMediaController(new MediaController(a));view.setVideoURI(item.uri());player.setOnDismissListener(x->view.stopPlayback());player.show();view.start();
   }else{
    if(!live){StillPreview.open(a,item.uri());return;}
    List<Uri> parts=new ArrayList<>();parts.add(item.uri());if(links.containsKey(item.uri()))parts.add(links.get(item.uri()));
    PhotoViewer.draft(a,List.of(item.uri()),0,parts,live);
   }
 }
 void open(){
  dialog.show();
  if(has(Manifest.permission.READ_MEDIA_IMAGES)||has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)||video&&has(Manifest.permission.READ_MEDIA_VIDEO))load();else request();
 }
 boolean has(String name){return a.checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED;}
 void request(){
  ArrayList<String> permissions=new ArrayList<>(List.of(Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED));
  if(video)permissions.add(Manifest.permission.READ_MEDIA_VIDEO);
  a.requestPermissions(permissions.toArray(new String[0]),REQUEST);
 }
 void load(){
  if(!dialog.isShowing())return;
  int g=++generation;
  all.clear();visible.clear();links.clear();clips.clear();checked.clear();cache.evictAll();
  screen.setAlbum("全部相册 ▾");
  selected.clear();screen.setSelection(List.of());screen.setVisible(List.of());screen.getDynamic().clear();dialog.setActionEnabled(false);dialog.setButtonLabel(Ui.t("完成"));screen.setStatus(Ui.t("正在加载…"));
  a.run(()->{
   ArrayList<Asset> rows=new ArrayList<>();
   Uri source=MediaStore.Files.getContentUri("external");
   String selection="is_pending=0 AND is_trashed=0 AND _size>0 AND "+(video?"media_type IN (1,3)":"media_type=1");
   try(Cursor c=a.getContentResolver().query(source,new String[]{"_id","_display_name","relative_path","media_type","_size","volume_name"},selection,null,"date_added DESC, _id DESC")){
    if(c!=null)while(c.moveToNext()){
     boolean movie=c.getInt(3)==3;
     Uri uri=ContentUris.withAppendedId(movie?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:MediaStore.Images.Media.EXTERNAL_CONTENT_URI,c.getLong(0));
     rows.add(new Asset(uri,c.getString(1),c.getString(5)+"/"+c.getString(2),movie,c.getLong(4)));
    }
   }
   Map<Asset,Asset> pairs=live?LivePhoto.pairs(rows,x->x.folder()+x.name()):Collections.emptyMap();
   return new Result(rows,pairs);
  },data->{
   if(g!=generation||!dialog.isShowing())return;
   all.clear();links.clear();Set<Asset> hidden=new HashSet<>(data.pairs.values());
   data.pairs.forEach((still,movie)->links.put(still.uri(),movie.uri()));
   for(Asset item:data.rows)if(!hidden.contains(item))all.add(item);
   filter("");
  },()->{if(g==generation&&dialog.isShowing())screen.setStatus("无法读取媒体，请检查授权");});
 }
 record Result(List<Asset> rows,Map<Asset,Asset> pairs){}
 void albums(){
  LinkedHashSet<String> dirs=new LinkedHashSet<>();dirs.add("");for(Asset x:all)dirs.add(x.folder());
  String[] keys=dirs.toArray(new String[0]),labels=keys.clone();labels[0]=Ui.t("全部相册");
  a.sheet("相册",labels,i->filter(keys[i]));
 }
 void filter(String dir){
  folder=dir;visible.clear();for(Asset x:all)if(dir.isEmpty()||dir.equals(x.folder()))visible.add(x);
  screen.setAlbum(dir.isEmpty()?"全部相册 ▾":dir.substring(0,Math.max(0,dir.length()-1)).replaceFirst("^.*/","")+" ▾");
  screen.setStatus(visible.isEmpty()?"没有可用媒体，请检查访问权限":"长按预览"+(live?" · 完成时可选 Live 或静态":""));
  screen.setVisible(new ArrayList<>(visible));
 }
 void toggle(Asset x){
  if(!selected.remove(x.uri())){
   if(!multi)selected.clear();
   if(selected.size()>=50){a.toast("最多选择 50 项");return;}
   selected.add(x.uri());
  }
  screen.setSelection(new ArrayList<>(selected));dialog.setButtonLabel("完成 · "+selected.size());dialog.setActionEnabled(!selected.isEmpty());
 }
 void lockSelection(boolean lock){
  dialog.setEnabled(!lock);dialog.setActionEnabled(!lock&&!selected.isEmpty());
  dialog.setButtonLabel(lock?Ui.t("处理中…"):"完成 · "+selected.size());
 }
 void finish(){
  if(selected.isEmpty())return;
  List<Uri> chosen=new ArrayList<>(selected);
  if(!live){dialog.dismiss();callback.accept(chosen);return;}
  int g=generation;
  Map<Uri,Uri> paired=new HashMap<>(links);
  Map<Uri,Asset> photos=new HashMap<>();
  for(Asset item:all)if(!item.video()&&selected.contains(item.uri()))photos.put(item.uri(),item);
  lockSelection(true);
  a.run(()->{
   List<Uri> dynamic=new ArrayList<>();
   for(Uri u:chosen){
    if(g!=generation)break;
    Asset item=photos.get(u);if(item==null)continue;
    if(paired.containsKey(u)||clips.contains(u)){dynamic.add(u);continue;}
    // Scan selected originals independently of asynchronous grid thumbnail detection.
    try(var in=new android.os.ParcelFileDescriptor.AutoCloseInputStream(a.getContentResolver().openFileDescriptor(u,"r"))){
     if(LivePhoto.scan(in.getChannel())!=null)dynamic.add(u);
    }
   }
   return dynamic;
  },dynamic->{
   if(g!=generation||!dialog.isShowing())return;
   lockSelection(false);
   if(dynamic.isEmpty()){dialog.dismiss();callback.accept(chosen);return;}
   boolean[] keep=new boolean[dynamic.size()];Arrays.fill(keep,true);
   String[] names=new String[dynamic.size()];
   for(int i=0;i<names.length;i++)names[i]=photos.get(dynamic.get(i)).name();
   AlertDialog modes=a.roundedAlert().setTitle("勾选保留 Live 和原声，取消勾选转静态")
    .setMultiChoiceItems(names,keep,(v,i,on)->keep[i]=on)
    .setNegativeButton(Ui.t("取消"),null)
    .setNeutralButton("全部静态", (v,n)->convert(g,chosen,paired,new HashSet<>(dynamic)))
    .setPositiveButton(Ui.t("确认"), (v,n)->{
     Set<Uri> stills=new HashSet<>();
     for(int i=0;i<keep.length;i++)if(!keep[i])stills.add(dynamic.get(i));
     convert(g,chosen,paired,stills);
    }).show();
   a.styleSheet(modes);
  },()->lockSelection(false));
 }
 void convert(int g,List<Uri> chosen,Map<Uri,Uri> paired,Set<Uri> stills){
  if(g!=generation||!dialog.isShowing())return;
  List<Uri> expanded=MediaSelection.expand(chosen,paired,stills);
  if(expanded.size()>50){a.toast("含配套视频超过 50 个文件，请分批选择");return;}
  lockSelection(true);
  a.run(()->{
   ArrayList<Uri> result=new ArrayList<>();
   try{
    for(Uri u:expanded){
     if(g!=generation)break;
     if(stills.contains(u))result.add(StillProvider.make(a,u));
     else result.add(u);
    }
    return result;
   }catch(Exception e){for(Uri u:result)StillProvider.discard(a,u);throw e;}
  },uris->{
   if(g!=generation||!dialog.isShowing()){for(Uri u:uris)StillProvider.discard(a,u);return;}
   dialog.dismiss();callback.accept(uris);
  },()->lockSelection(false));
 }
 void thumbnail(Asset item,Consumer<Bitmap> callback){
  int g=generation;Uri u=item.uri();Bitmap cached=cache.get(u);
  if(cached!=null){callback.accept(cached);return;}
  boolean paired=links.containsKey(u);
  if(executor.isShutdown()||(!item.video()&&(!live||paired)))return;
  executor.execute(()->{
   if(g!=generation)return;
   try{
    if(item.video()){
    Bitmap b=a.getContentResolver().loadThumbnail(u,new Size(320,320),null);
    a.handler.post(()->{if(g==generation&&dialog.isShowing()){cache.put(u,b);callback.accept(b);}});
    }
   }catch(Exception e){a.handler.post(()->{if(g==generation&&dialog.isShowing())callback.accept(null);});}
   if(live&&!item.video()&&!paired&&item.size()<52428800&&g==generation&&checked.add(u)){
    try(var in=new android.os.ParcelFileDescriptor.AutoCloseInputStream(a.getContentResolver().openFileDescriptor(u,"r"))){
     if(LivePhoto.scan(in.getChannel())!=null)a.handler.post(()->{
      if(g==generation&&dialog.isShowing()){clips.add(u);screen.getDynamic().put(u,true);}
     });
    }catch(Exception ignored){}
   }
  });
 }
}
