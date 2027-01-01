package im.irin.app;
import java.util.Locale;
import org.json.JSONObject;

final class FileKind {
 static String extension(JSONObject j){
  String name=Api.str(j,"name").toLowerCase(Locale.ROOT);
  int dot=name.lastIndexOf('.');
  return dot>0?name.substring(dot+1):"";
 }
 static boolean photo(JSONObject j){
  String mime=Api.str(j,"mime").toLowerCase(Locale.ROOT);
  return !"folder".equals(Api.str(j,"kind"))&&(mime.matches("image/(jpeg|png|gif|webp|bmp|heif|heic|avif)")||extension(j).matches("jpe?g|png|gif|webp|bmp|heic|heif|avif"));
 }
}
