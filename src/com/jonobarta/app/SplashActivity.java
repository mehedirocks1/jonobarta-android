package com.jonobarta.app;
import android.app.*;import android.content.*;import android.os.*;

/** Launcher entry (v20 single-splash fix). Previously this activity held
 *  its own animated "Loading latest news" splash for 1.2s, then
 *  MainActivity recreated the identical splash from scratch — Mehedi saw
 *  the opening load twice, restarting. Now this forwards immediately
 *  with no UI, no hold and no transition: the system starting window
 *  (icon+logo, light default / dark alias) hands straight to
 *  MainActivity's ONE continuous dashed-ring loading splash, which
 *  stays until the first feed load completes. */
public class SplashActivity extends Activity{
 protected void onCreate(Bundle b){super.onCreate(b);
  startActivity(new Intent(this,MainActivity.class));
  if(Build.VERSION.SDK_INT>=34)
   overrideActivityTransition(OVERRIDE_TRANSITION_OPEN,0,0);
  else overridePendingTransition(0,0);
  finish();}}
