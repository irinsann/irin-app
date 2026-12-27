package im.irin.app;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.PathInterpolator;

final class Motion {
 static final PathInterpolator EASE=new PathInterpolator(.18f,.76f,.2f,1f);
 static final PathInterpolator EXIT=new PathInterpolator(.4f,0f,.9f,.55f);
 static final int ARRIVE=235, FADE=175, LEAVE=145;
 static void reveal(View view,float dy,float start){
  view.animate().cancel();view.setAlpha(1);view.setTranslationY(0);
  if(!ValueAnimator.areAnimatorsEnabled())return;
  view.setTranslationY(dy);view.setAlpha(start);
  view.animate().alpha(1).translationY(0).setDuration(dy==0?FADE:ARRIVE).setInterpolator(EASE).start();
 }
}
