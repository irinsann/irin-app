package im.irin.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

// Launcher static intents clear their own task. Forward only known, non-mutating actions.
public final class ShortcutActivity extends Activity {
 static String route(Intent intent) {
  String action=intent==null?null:intent.getAction();
  if(action==null)return null;
  return switch(action){
   case "im.irin.app.shortcut.quick" -> "quick";
   case "im.irin.app.shortcut.chat" -> "chat";
   case "im.irin.app.shortcut.countdown" -> "countdown";
   case "im.irin.app.shortcut.pomodoro" -> "pomodoro";
   default -> null;
  };
 }
 @Override protected void onCreate(Bundle state){
  super.onCreate(state);
  if(route(getIntent())!=null)startActivity(new Intent(this,MainActivity.class)
    .setAction(getIntent().getAction()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
  finish();
 }
}
