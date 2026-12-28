package im.irin.app;

import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;

import java.io.*;
import java.util.*;

final class ImportMedia {
 static final long LIMIT=50L*1024*1024;
 static final Set<String> IMAGES=Set.of("image/jpeg","image/png","image/webp","image/gif","image/bmp","image/heif","image/heic","image/avif","image/x-icon","image/vnd.microsoft.icon");
 static final Set<String> VIDEOS=Set.of("video/mp4","video/quicktime","video/3gpp","video/3gpp2","video/x-matroska","video/webm","video/ogg","video/x-msvideo","video/avi");
 static boolean eligible(long size,String detected){
  return size>0&&size<=LIMIT&&detected!=null&&(IMAGES.contains(detected)||VIDEOS.contains(detected));
 }
 // Never trust a share provider's display name, extension or declared MIME for public uploads.
 static String inspect(File file){
  if(file.length()==0||file.length()>LIMIT)return "";
  try{
   BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
   BitmapFactory.decodeFile(file.getAbsolutePath(),opts);
   if(opts.outWidth>0&&opts.outHeight>0&&opts.outMimeType!=null&&IMAGES.contains(opts.outMimeType))return opts.outMimeType;
   try(FileInputStream in=new FileInputStream(file);MediaMetadataRetriever meta=new MediaMetadataRetriever()){
    meta.setDataSource(in.getFD());
    String type=meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
    if("yes".equals(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))&&type!=null&&VIDEOS.contains(type))return type;
   }
  }catch(Exception ignored){}
  return "";
 }
}
