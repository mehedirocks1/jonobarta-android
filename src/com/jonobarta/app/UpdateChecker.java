package com.jonobarta.app;
import android.app.*;import android.content.*;import android.graphics.*;import android.os.*;
import org.json.*;import java.io.*;import java.net.*;import java.util.*;

/** v24: app-update check against GitHub (Mehedi order 2026-12-22).
 *  Source of truth for now: github.com/mehedirocks1/jonobarta-android
 *  1) GET /repos/.../releases/latest  -> tag_name + APK asset URL
 *  2) Fallback GET /repos/.../tags    -> newest tag (repo had tags
 *     only, no Releases, before v24)
 *  If the newest version is newer than this build:
 *   - foreground (app open): notice dialog, Update now / Later
 *     (Later snoozes that version for 24h, never blocks reading)
 *   - background (NewsReceiver alarm): one notification per version,
 *     tap opens the download link (GitHub APK asset, else jonobarta.com/app/)
 *  Checks are throttled (foreground 6h, background 12h) so GitHub's
 *  unauthenticated rate limit (60/h per IP) is never a problem, and a
 *  failed/offline check is silent — news reading is never blocked. */
public class UpdateChecker{
 static final String REPO="mehedirocks1/jonobarta-android";
 static final String RELEASES="https://api.github.com/repos/"+REPO+"/releases/latest";
 static final String TAGS="https://api.github.com/repos/"+REPO+"/tags?per_page=10";
 static final String FALLBACK_URL="https://jonobarta.com/app/";
 static final long FG_THROTTLE_MS=6L*3600*1000, BG_THROTTLE_MS=12L*3600*1000;
 static final long SNOOZE_MS=24L*3600*1000;

 public interface Callback{void onUpdate(String version,String url,String notes);}

 static class Info{String version="",url=FALLBACK_URL,notes="";}

 /** Foreground check; callback (main thread via caller) only if newer
  *  and not snoozed. Runs network on a new thread. */
 public static void checkForeground(final Context c,final Callback cb){
  SharedPreferences sp=c.getSharedPreferences("p",0);
  long now=System.currentTimeMillis();
  if(now-sp.getLong("updFgAt",0)<FG_THROTTLE_MS)return;
  sp.edit().putLong("updFgAt",now).apply();
  new Thread(()->{Info in=fetchLatest();if(in==null)return;
   if(!isNewer(in.version,MainActivity.VERSION_NAME))return;
   SharedPreferences s=c.getSharedPreferences("p",0);
   if(in.version.equals(s.getString("updSnoozeVer",""))
      &&System.currentTimeMillis()<s.getLong("updSnoozeUntil",0))return;
   cb.onUpdate(in.version,in.url,in.notes);}).start();}

 public static void snooze(Context c,String version){
  c.getSharedPreferences("p",0).edit().putString("updSnoozeVer",version)
   .putLong("updSnoozeUntil",System.currentTimeMillis()+SNOOZE_MS).apply();}

 /** Background check from NewsReceiver; one notification per version. */
 public static void checkBackground(Context c){
  SharedPreferences sp=c.getSharedPreferences("p",0);
  long now=System.currentTimeMillis();
  if(now-sp.getLong("updBgAt",0)<BG_THROTTLE_MS)return;
  sp.edit().putLong("updBgAt",now).apply();
  Info in=fetchLatest();if(in==null)return;
  if(!isNewer(in.version,MainActivity.VERSION_NAME))return;
  if(in.version.equals(sp.getString("updNotifiedVer","")))return;
  if(!NewsReceiver.canNotify(c))return; // retry after permission grant
  notifyUpdate(c,in);
  sp.edit().putString("updNotifiedVer",in.version).apply();}

 static Info fetchLatest(){
  try{JSONObject r=new JSONObject(fetch(RELEASES));
   Info in=new Info();
   in.version=clean(r.optString("tag_name",""));
   in.notes=r.optString("body","");
   in.url=r.optString("html_url",FALLBACK_URL);
   JSONArray assets=r.optJSONArray("assets");
   if(assets!=null)for(int i=0;i<assets.length();i++){
    JSONObject a=assets.optJSONObject(i);if(a==null)continue;
    String name=a.optString("name","");
    if(name.toLowerCase(Locale.US).endsWith(".apk")){
     String u=a.optString("browser_download_url","");
     if(!u.isEmpty()){in.url=u;break;}}}
   if(!in.version.isEmpty())return in;
  }catch(Exception ignored){}
  // No Release published yet (404) or bad payload: newest tag wins.
  try{JSONArray tags=new JSONArray(fetch(TAGS));
   String best="";
   for(int i=0;i<tags.length();i++){
    JSONObject t=tags.optJSONObject(i);if(t==null)continue;
    String v=clean(t.optString("name",""));
    if(!v.isEmpty()&&(best.isEmpty()||isNewer(v,best)))best=v;}
   if(best.isEmpty())return null;
   Info in=new Info();in.version=best;in.url=FALLBACK_URL;return in;
  }catch(Exception e){return null;}}

 static String clean(String tag){
  if(tag==null)return "";
  String v=tag.trim();
  if(v.startsWith("v")||v.startsWith("V"))v=v.substring(1);
  return v.matches("[0-9]+(\\.[0-9]+)*")?v:"";}

 /** Dotted-numeric compare: 24.0 > 23.0, 2.1 < 3.0, 24 == 24.0. */
 static boolean isNewer(String a,String b){
  String[] x=a.split("\\."),y=b.split("\\.");
  int n=Math.max(x.length,y.length);
  for(int i=0;i<n;i++){
   int xi=i<x.length?parse(x[i]):0, yi=i<y.length?parse(y[i]):0;
   if(xi!=yi)return xi>yi;}
  return false;}
 static int parse(String s){try{return Integer.parseInt(s);}catch(Exception e){return 0;}}

 static String fetch(String url)throws Exception{
  HttpURLConnection con=(HttpURLConnection)new URL(url).openConnection();
  con.setConnectTimeout(8000);con.setReadTimeout(10000);
  con.setRequestProperty("User-Agent","JonobartaAndroid/"+MainActivity.VERSION_NAME);
  con.setRequestProperty("Accept","application/vnd.github+json");
  if(con.getResponseCode()!=200)throw new IOException("HTTP "+con.getResponseCode());
  BufferedReader br=new BufferedReader(
   new InputStreamReader(con.getInputStream(),"UTF-8"));
  StringBuilder sb=new StringBuilder();String l;
  while((l=br.readLine())!=null)sb.append(l);
  br.close();con.disconnect();return sb.toString();}

 static void notifyUpdate(Context c,Info in){
  NotificationManager nm=(NotificationManager)
   c.getSystemService(Context.NOTIFICATION_SERVICE);
  if(nm==null)return;
  if(Build.VERSION.SDK_INT>=26){
   NotificationChannel ch=new NotificationChannel(
    "updates","App Updates",NotificationManager.IMPORTANCE_HIGH);
   ch.setDescription("New Jonobarta app versions");
   nm.createNotificationChannel(ch);}
  Intent open=new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(in.url));
  open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  PendingIntent pi=PendingIntent.getActivity(c,910001,open,
   PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  int small=c.getResources().getIdentifier("ic_stat_news","drawable",c.getPackageName());
  int iconId=c.getResources().getIdentifier("icon","drawable",c.getPackageName());
  String body="Jonobarta v"+in.version+" is available. Tap to download the update.";
  Notification.Builder b=new Notification.Builder(c,"updates")
   .setSmallIcon(small!=0?small:iconId!=0?iconId:android.R.drawable.stat_notify_chat)
   .setContentTitle("Jonobarta update available")
   .setContentText(body)
   .setStyle(new Notification.BigTextStyle().bigText(body))
   .setContentIntent(pi).setAutoCancel(true)
   .setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
   .setVisibility(Notification.VISIBILITY_PUBLIC);
  try{Bitmap lg=BitmapFactory.decodeResource(c.getResources(),iconId);
   if(lg!=null)b.setLargeIcon(lg);}catch(Exception ignored){}
  nm.notify(910001,b.build());}
}
