package im.irin.app;
final class TransferRange {
 static boolean valid(long start,long size,String tag,int status,String received,String range){
  return status==206&&start>0&&start<size&&tag!=null&&tag.startsWith("\"")&&tag.equals(received)
   &&("bytes "+start+"-"+(size-1)+"/"+size).equals(range);
 }
}
