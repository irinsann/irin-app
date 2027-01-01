package im.irin.app;

import android.view.View;
import android.view.animation.LinearInterpolator;
import im.irin.app.ui.theme.MotionTokens;

final class Motion {
 static final LinearInterpolator EASE=new LinearInterpolator(), EXIT=EASE;
 static final int FADE=MotionTokens.short3, LEAVE=MotionTokens.short1;
 static void press(View view){view.setStateListAnimator(null);}
 static void reveal(View view,float unusedOffset,float initialAlpha){
  view.animate().cancel();view.setAlpha(1f);
  if(!android.animation.ValueAnimator.areAnimatorsEnabled())return;
  view.setAlpha(initialAlpha);
  view.animate().alpha(1f).setDuration(FADE).setInterpolator(EASE).start();
 }
}
