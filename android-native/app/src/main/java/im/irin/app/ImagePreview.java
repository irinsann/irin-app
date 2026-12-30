package im.irin.app;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Decode only the still for inference, never re-encode the stored original. */
final class ImagePreview {
 static byte[] jpeg(MainActivity a,Uri photo)throws IOException{
  if(!"content".equals(photo.getScheme()))throw new IOException("请选择本机图片");
  Bitmap b=ImageDecoder.decodeBitmap(ImageDecoder.createSource(a.getContentResolver(),photo),(decoder,info,source)->{
   int w=info.getSize().getWidth(),h=info.getSize().getHeight();
   double ratio=Math.min(1d,1800d/Math.max(w,h));
   decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
   decoder.setTargetSize(Math.max(1,(int)(w*ratio)),Math.max(1,(int)(h*ratio)));
  });
  try{
   ByteArrayOutputStream out=new ByteArrayOutputStream();
   for(int q:new int[]{88,72,56,40}){
    out.reset();
    if(b.compress(Bitmap.CompressFormat.JPEG,q,out)&&out.size()<=1100000)return out.toByteArray();
   }
   throw new IOException("图片过于复杂，请裁剪后重试");
  }finally{b.recycle();}
 }
}
