package com.jonobarta.app;import android.content.*;
public class BootReceiver extends BroadcastReceiver{public void onReceive(Context c,Intent i){NewsReceiver.schedule(c);}}
