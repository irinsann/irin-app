package im.irin.app;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.PathInterpolator;

final class Motion {
 static final PathInterpolator EASE=new PathInterpolator(.18f,.76f,.2f,1f);
 static final PathInterpolator EXIT=new PathInterpolator(.4f,0f,.9f,.55f);
 static final int ARRIVE=185, FADE=125, LEAVE=135;
 static void press(View view){
  if(view.getStateListAnimator()!=null || !ValueAnimator.areAnimatorsEnabled())return;
  android.animation.StateListAnimator states=new android.animation.StateListAnimator();
  states.addState(new int[]{android.R.attr.state_enabled,android.R.attr.state_pressed},scale(view,.968f,75));
  states.addState(new int[0],scale(view,1f,145));
  view.setStateListAnimator(states);
 }
 private static android.animation.ObjectAnimator scale(View view,float to,int duration){
  android.animation.ObjectAnimator anim=android.animation.ObjectAnimator.ofPropertyValuesHolder(view,
   android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X,to),
   android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y,to));
  anim.setDuration(duration);anim.setInterpolator(EASE);return anim;
 }
 static void reveal(View view,float dy,float start){
  view.animate().cancel();view.setAlpha(1);view.setTranslationY(0);
  if(!ValueAnimator.areAnimatorsEnabled())return;
  view.setTranslationY(dy);view.setAlpha(start);
  view.animate().alpha(1).translationY(0).setDuration(dy==0?FADE:ARRIVE).setInterpolator(EASE).start();
 }
}
