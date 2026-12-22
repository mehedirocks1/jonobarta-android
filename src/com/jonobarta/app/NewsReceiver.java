package com.jonobarta.app;
import android.app.*;import android.content.*;import android.graphics.*;import android.os.*;
import org.json.*;import java.io.*;import java.net.*;import java.text.*;import java.util.*;

/** Background news + manual-push checker (alarm, min 5 min — Android floor
 *  for inexact repeating work; instant push needs FCM).
 *  v13 fixes:
 *  - First campaign is no longer silently swallowed: on a fresh baseline a
 *    recent campaign (<=48h) notifies; only old campaigns are recorded
 *    silently so new installs are not spammed. Campaign id 1 (the first
 *    test push, swallowed by v12 on every phone) is re-delivered once.
 *  - Notification tap carries postId AND url; MainActivity deep-links.
 *  - No permission -> do not advance baselines, so the push can still
 *    arrive after the reader allows notifications (age guards stop stale
 *    spam). Stale news (>6h) / campaigns (>7d) never notify.
 *  - Campaign + auto-news for the same story de-duplicated.
 *  - Plugin interval/enabled/categories are read here too, so App Control
 *    changes apply even if the app is not opened. */
public class NewsReceiver extends BroadcastReceiver{
 static final String SETTINGS="https://jonobarta.com/wp-json/ledgerpress/v1/app-settings";
 static final String POSTS="https://jonobarta.com/wp-json/wp/v2/posts?per_page=5&_fields=id,date_gmt,title,link,categories";

 public static void schedule(Context c){
  AlarmManager am=(AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
  Intent i=new Intent(c,NewsReceiver.class);
  PendingIntent existing=PendingIntent.getBroadcast(c,7,i,
   PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);
  // Opening the app must not push the check back, but a surviving
  // PendingIntent with a dead alarm (reboot/force-stop) must re-arm.
  long next=c.getSharedPreferences("p",0).getLong("nextCheckAt",0);
  if(existing!=null&&System.currentTimeMillis()<next)return;
  arm(c,am);}
 static void reschedule(Context c){
  arm(c,(AlarmManager)c.getSystemService(Context.ALARM_SERVICE));}
 /** Plugin interval changed: re-arm now instead of waiting for the old alarm. */
 public static void applyInterval(Context c){reschedule(c);}
 /** Immediate check (e.g. right after notification permission is granted). */
 public static void checkNow(Context c){
  try{c.sendBroadcast(new Intent(c,NewsReceiver.class));}catch(Exception ignored){}}
 static void arm(Context c,AlarmManager am){
  PendingIntent pi=PendingIntent.getBroadcast(c,7,new Intent(c,NewsReceiver.class),
   PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  int mins=Math.max(5,c.getSharedPreferences("p",0).getInt("notifInterval",15));
  long at=SystemClock.elapsedRealtime()+mins*60L*1000L;
  c.getSharedPreferences("p",0).edit()
   .putLong("nextCheckAt",System.currentTimeMillis()+mins*60L*1000L).apply();
  if(Build.VERSION.SDK_INT>=23)
   am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,at,pi);
  else am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP,at,pi);}

 public void onReceive(Context c,Intent i){reschedule(c);
  final PendingResult r=goAsync();
  new Thread(()->{try{check(c);}catch(Exception ignored){}
   finally{r.finish();}}).start();}

 static boolean canNotify(Context c){
  return Build.VERSION.SDK_INT<33||
   c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")==0;}

 static void check(Context c)throws Exception{
  // v24: GitHub app-update notice (independent of news settings,
  // throttled inside, one notification per version).
  try{UpdateChecker.checkBackground(c);}catch(Exception ignored){}
  SharedPreferences sp=c.getSharedPreferences("p",0);
  int notifiedPostId=0;

  // --- App Control settings + manual push campaign ---
  JSONObject settings=fetchJson(SETTINGS);
  if(settings!=null){
   int oldInterval=sp.getInt("notifInterval",15);
   int newInterval=Math.max(5,settings.optInt("notification_interval",15));
   sp.edit()
    .putBoolean("notifEnabled",settings.optBoolean("notifications_enabled",true))
    .putInt("notifInterval",newInterval)
    .putString("notifCats",settings.optJSONArray("notification_categories")==null?"[]":
      settings.optJSONArray("notification_categories").toString()).apply();
   if(newInterval!=oldInterval)reschedule(c);
   if(!sp.getBoolean("notifEnabled",true))return;

   JSONObject camp=settings.optJSONObject("latest_campaign");
   if(camp!=null){
    int cid=camp.optInt("id",0);
    int last=sp.getInt("lastCampaign",-1);
    int lastNotified=sp.getInt("lastCampaignNotified",0);
    double ageH=ageHours(camp.optString("created_at",""),"yyyy-MM-dd HH:mm:ss");
    boolean isNew=cid>last;
    // v12 swallowed campaign 1 on every phone; deliver it once if recent.
    boolean retro=cid==1&&cid==last&&lastNotified<1&&ageH<=24*7;
    if(cid>0&&(isNew||retro)){
     boolean freshBaseline=last==-1;
     boolean shouldNotify=retro||!freshBaseline||ageH<=48;
     if(ageH>24*7)shouldNotify=false; // stale campaign: record, never spam
     if(shouldNotify&&canNotify(c)){
      int pid=camp.optInt("post_id",0);
      notify(c,900000+cid,
       camp.optString("title","Jonobarta"),camp.optString("body",""),
       pid,camp.optString("url",""));
      sp.edit().putInt("lastCampaign",cid)
       .putInt("lastCampaignNotified",cid).apply();
      if(pid>0)notifiedPostId=pid;
     }else if(!shouldNotify){
      sp.edit().putInt("lastCampaign",cid)
       .putInt("lastCampaignNotified",cid).apply();
     }
     // shouldNotify but no permission: leave baseline untouched so the
     // push can still land after the reader allows notifications.
    }
   }
  }else if(!sp.getBoolean("notifEnabled",true))return;

  // --- Latest news ---
  JSONArray arr=fetchArray(POSTS);
  if(arr==null||arr.length()==0)return;
  int lastId=sp.getInt("lastId",0);
  int maxId=lastId;
  JSONArray notifCats;
  try{notifCats=new JSONArray(sp.getString("notifCats","[]"));}
  catch(Exception e){notifCats=new JSONArray();}
  JSONObject toNotify=null;
  for(int i=0;i<arr.length();i++){
   JSONObject p=arr.optJSONObject(i);if(p==null)continue;
   int id=p.optInt("id",0);if(id>maxId)maxId=id;
   if(toNotify!=null||id<=lastId||id==notifiedPostId)continue;
   if(notifCats.length()>0){
    boolean ok=false;JSONArray pc=p.optJSONArray("categories");
    if(pc!=null)for(int a=0;a<pc.length()&&!ok;a++)
     for(int b=0;b<notifCats.length();b++)
      if(pc.optInt(a)==notifCats.optInt(b))ok=true;
    if(!ok)continue;}
   double ageH=ageHours(p.optString("date_gmt",""),"yyyy-MM-dd'T'HH:mm:ss");
   // Fresh baseline: only breaking-fresh news notifies (<=30 min), older
   // latest story is recorded silently. Established: <=6h, no stale spam
   // after the phone was off for days.
   if(lastId==0?ageH*60<=30:ageH<=6)toNotify=p;
  }
  if(toNotify!=null&&canNotify(c)){
   JSONObject t=toNotify.optJSONObject("title");
   String title=android.text.Html.fromHtml(t==null?"":t.optString("rendered"))
    .toString().trim();
   notify(c,toNotify.optInt("id"),"Jonobarta • Breaking News",title,
    toNotify.optInt("id"),toNotify.optString("link",""));
   sp.edit().putInt("lastId",maxId).apply();
  }else if(toNotify==null){
   sp.edit().putInt("lastId",maxId).apply();
  }
  // toNotify but no permission: keep lastId so it can arrive after grant
  // (6h age guard above stops it turning into stale spam).
 }

 /** Age in hours of a UTC timestamp; -1/unparseable counts as fresh. */
 static double ageHours(String ts,String pattern){
  if(ts==null||ts.isEmpty())return 0;
  try{SimpleDateFormat f=new SimpleDateFormat(pattern,Locale.US);
   f.setTimeZone(TimeZone.getTimeZone("UTC"));
   long ms=System.currentTimeMillis()-f.parse(ts).getTime();
   return Math.max(0,ms/3600000.0);
  }catch(Exception e){return 0;}}

 static String fetch(String url)throws Exception{
  HttpURLConnection con=(HttpURLConnection)new URL(url).openConnection();
  con.setConnectTimeout(8000);con.setReadTimeout(10000);
  con.setRequestProperty("User-Agent","JonobartaAndroid/15.0");
  con.setRequestProperty("Accept","application/json");
  if(con.getResponseCode()!=200)throw new IOException("HTTP "+con.getResponseCode());
  BufferedReader br=new BufferedReader(
   new InputStreamReader(con.getInputStream(),"UTF-8"));
  StringBuilder sb=new StringBuilder();String l;
  while((l=br.readLine())!=null)sb.append(l);
  br.close();con.disconnect();return sb.toString();}
 static JSONObject fetchJson(String url){
  try{return new JSONObject(fetch(url));}catch(Exception e){return null;}}
 static JSONArray fetchArray(String url){
  try{return new JSONArray(fetch(url));}catch(Exception e){return null;}}

 static void notify(Context c,int nid,String title,String body,int postId,String url){
  NotificationManager nm=(NotificationManager)
   c.getSystemService(Context.NOTIFICATION_SERVICE);
  if(nm==null)return;
  if(Build.VERSION.SDK_INT>=26){
   NotificationChannel ch=new NotificationChannel(
    "news","Breaking News",NotificationManager.IMPORTANCE_HIGH);
   ch.setDescription("New Jonobarta stories");ch.enableVibration(true);
   nm.createNotificationChannel(ch);}
  Intent open=new Intent(c,MainActivity.class);
  open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP
   |Intent.FLAG_ACTIVITY_SINGLE_TOP);
  // Unique data URI: PendingIntent identity ignores extras, so without
  // this two pushes could share one PendingIntent and open the wrong story.
  open.setData(android.net.Uri.parse(
   "jonobarta://open/"+(postId>0?"post/"+postId:"push/"+nid)));
  if(postId>0)open.putExtra("postId",postId);
  if(url!=null&&!url.isEmpty())open.putExtra("url",url);
  PendingIntent pi=PendingIntent.getActivity(c,nid,open,
   PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  int small=c.getResources().getIdentifier("ic_stat_news","drawable",c.getPackageName());
  int iconId=c.getResources().getIdentifier("icon","drawable",c.getPackageName());
  Notification.Builder b=new Notification.Builder(c,"news")
   .setSmallIcon(small!=0?small:iconId!=0?iconId:android.R.drawable.stat_notify_chat)
   .setContentTitle(title==null||title.isEmpty()?"Jonobarta":title)
   .setContentText(body==null?"":body)
   .setStyle(new Notification.BigTextStyle().bigText(body==null?"":body))
   .setContentIntent(pi).setAutoCancel(true)
   .setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
   .setVisibility(Notification.VISIBILITY_PUBLIC);
  try{Bitmap lg=BitmapFactory.decodeResource(c.getResources(),iconId);
   if(lg!=null)b.setLargeIcon(lg);}catch(Exception ignored){}
  nm.notify(nid,b.build());}
}
