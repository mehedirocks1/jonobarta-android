package com.jonobarta.app;
import android.animation.*;import android.content.*;import android.graphics.*;import android.view.*;
import android.view.animation.*;

/** v18 loading indicator (Mehedi, 2026-12-22): dashed segments rotating in
 *  a circle around the Jonobarta icon, replacing the top loading bar and
 *  the old splash dots/progress bar. Canvas arcs with a fading alpha trail
 *  so the rotation direction reads clearly; brand red. */
public class DashedRingView extends View{
 static final int RED=0xFFC62828;
 static final int DASHES=12;
 final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 final RectF oval=new RectF();
 ValueAnimator anim;float angle=0f;
 public DashedRingView(Context c){super(c);
  paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);
  setContentDescription("Loading");}
 int dp(int v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}
 public void start(){if(anim!=null&&anim.isRunning())return;
  anim=ValueAnimator.ofFloat(angle,angle+360f); // resume, never restart (reattach during cfg rebuild)
  anim.setDuration(1100);anim.setRepeatCount(ValueAnimator.INFINITE);
  anim.setInterpolator(new LinearInterpolator());
  anim.addUpdateListener(a->{angle=(Float)a.getAnimatedValue();invalidate();});
  anim.start();}
 public void stop(){if(anim!=null){anim.cancel();anim=null;}}
 protected void onAttachedToWindow(){super.onAttachedToWindow();start();}
 protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
 protected void onDraw(Canvas cv){super.onDraw(cv);
  float w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
  float stroke=dp(5);paint.setStrokeWidth(stroke);
  float inset=stroke/2f+dp(2);
  oval.set(inset,inset,w-inset,h-inset);
  float step=360f/DASHES,sweep=step*0.58f;
  for(int i=0;i<DASHES;i++){
   // Alpha trail: brightest dash leads, fading behind it.
   float f=1f-(float)i/DASHES;
   int alpha=(int)(45+210*f*f);
   paint.setColor(Color.argb(alpha,Color.red(RED),Color.green(RED),Color.blue(RED)));
   cv.drawArc(oval,angle-i*step,sweep,false,paint);}}
}
