package im.irin.app;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import java.io.*;
import androidx.core.content.FileProvider;

/** A private JPEG copy avoids uploading embedded video, sound or a previously paired file hash. */
public final class StillProvider extends FileProvider {
 static final String AUTH="im.irin.app.stills";
 static boolean owns(Uri uri){return AUTH.equals(uri.getAuthority());}
 static void discard(Context c,Uri uri){
  if(owns(uri))try{c.getContentResolver().delete(uri,null,null);}catch(RuntimeException ignored){}
 }
 static Uri make(Context c,Uri uri)throws IOException{
  File dir=new File(c.getCacheDir(),"static-photos");
  if(!dir.isDirectory()&&!dir.mkdirs()&&!dir.isDirectory())throw new IOException("无法创建静态图缓存");
  File[] files=dir.listFiles();
  if(files!=null)for(File f:files)if(f.lastModified()<System.currentTimeMillis()-86400000L)f.delete();
  File file=File.createTempFile("still-",".jpg",dir);
  Bitmap image=null;boolean ok=false;
  try{
   image=ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(),uri),(decoder,info,src)->{
    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
    int w=info.getSize().getWidth(),h=info.getSize().getHeight();
    double scale=Math.sqrt(Math.min(20000000L,Runtime.getRuntime().maxMemory()/12)/(double)((long)w*h));
    if(scale<1)decoder.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
   });
   if(image.hasGainmap())image.setGainmap(null);
   try(OutputStream out=new BufferedOutputStream(new FileOutputStream(file))){
    if(!image.compress(Bitmap.CompressFormat.JPEG,97,out))throw new IOException("静态图片转换失败");
   }
   Uri result=getUriForFile(c,AUTH,file);ok=true;return result;
  }finally{if(image!=null)image.recycle();if(!ok)file.delete();}
 }
}
