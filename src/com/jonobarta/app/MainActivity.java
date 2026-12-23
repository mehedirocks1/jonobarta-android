package com.jonobarta.app;
import android.animation.*;import android.app.*;import android.content.*;import android.content.pm.*;import android.content.res.*;import android.graphics.*;import android.graphics.drawable.*;
import android.os.*;import android.text.*;import android.text.method.*;import android.text.style.*;import android.util.*;import android.view.*;import android.view.animation.*;import android.widget.*;
import org.json.*;import java.io.*;import java.net.*;import java.text.*;import java.util.*;import java.util.concurrent.*;

/** Jonobarta native reader v2 — Prothom Alo-style layout principles (masthead, ticker,
 *  category tabs, lead story, thumb rows, bottom nav), original Jonobarta branding.
 *  No WebView. Slow-net first: small image sizes, disk+memory cache, skeleton, offline. */
public class MainActivity extends Activity{
 static final String API="https://jonobarta.com/wp-json/wp/v2/";
 static int RED=0xFFC62828; // accent, remote-configurable from App Control plugin
 static final int VERSION_CODE=26; static final String VERSION_NAME="25.0";
 LinearLayout root,list;View drawer;ScrollView feedScroll;TextView status,ticker;HorizontalScrollView catBar;
 EditText search;LinearLayout searchRow;FrameLayout frame;View progress;
 ExecutorService ex=Executors.newFixedThreadPool(4);
 ExecutorService imgEx=Executors.newFixedThreadPool(4);
 View loadSeg;ObjectAnimator loadAnim;TextView artBody,artTitle,artEx,fontPct,artByline;
 LinearLayout artBodyWrap,summaryWrap,keyWrap,unknownWrap;
 java.util.List<TextView> artTexts=new ArrayList<>();
 List<JSONObject> posts=new ArrayList<>();JSONArray catsCache;
 boolean dark=false,searchOpen=false,articleOpen=false;JSONObject currentPost;ScrollView articleScroll;int catId=0,page=1,tab=0;String query="",catNameSel="Latest";
 float fontScale=1f;
 // v13 bug-audit state: tracked animators (cancelled on rebuild so infinite
 // pulse/skeleton animations cannot pile up across theme toggles), explicit
 // article wrap, deferred splash-alias sync, notification deep-link.
 java.util.List<Animator> anims=new java.util.ArrayList<>();
 View articleWrap,maintenanceView; long lastToggleAt=0;
 boolean aliasDirty=false,fromNotification=false,updateDialogShown=false,ghUpdateShown=false;
 long lastFeedAt=0; int loadSeq=0; View selCatCell;
 // v16 near-instant Latest: foreground auto-refresh + pending-new pill
 Handler autoHandler=new Handler(Looper.getMainLooper());
 boolean resumed=false,firstResume=true,refreshOnArticleClose=false;
 // v18 loading splash: full-screen dashed-ring splash until the first
 // feed load completes (or fails/times out) — no top bar, no skeleton,
 // content revealed only once fully loaded.
 boolean initialLoading=false; View loadSplash=null;
 // v19 article-open loading: same dashed-ring splash over the article
 // (feed/saved/search/push/next post) until the story body renders.
 boolean articleLoading=false; View articleSplash=null; int articleLoadSeq=0;
 // v21 navigation ring: Mehedi wants the dashed-ring loading on EVERY
 // user-initiated navigation (post->home, category, tabs, drawer,
 // search, load-more), not only cold open and article open. Silent
 // 60s auto-refresh stays ring-free in the background.
 boolean navLoading=false; View navSplash=null; int navSeq=0; long navShownAt=0;
 // v23 native feature screens (Promise Clock / Rumor Check / Dhaka
 // Live / Price Truth): overlay like the article, ring while loading,
 // back returns to the feed. Data cached 60s across the four screens.
 View featureWrap=null; String featureKind=null; int featureSeq=0;
 JSONObject featuresCache=null; long featuresAt=0;
 final Runnable initialTimeout=()->{
  if(!initialLoading)return;initialLoading=false;hideLoadSplash();
  // Never stuck on splash: reveal cached feed if we have it, else the
  // skeleton + top bar while the slow load finishes behind it.
  if(posts.isEmpty()){skeleton();setLoading(true);}};
 List<JSONObject> pendingPosts=null; View newPill=null;
 final Runnable autoTick=new Runnable(){public void run(){
  if(resumed&&!articleOpen&&drawer==null&&featureWrap==null&&tab!=2&&catId==0&&query.isEmpty()
     &&System.currentTimeMillis()-lastFeedAt>=55000)load(true,true);
  autoHandler.postDelayed(this,60000);}};
 // Remote config from LedgerPress App plugin (App Control)
 JSONObject cfg; int perPage=12,leadPostId=0,adEvery=6; boolean showExcerpt=true,adEnabled=false;
 String tickerLabel="LIVE",breakingText="",breakingUrl="",taglineCfg="Independent. Fearless. Free.";
 java.util.Set<Integer> hiddenCats=new java.util.HashSet<>(); java.util.List<Integer> catOrder=new ArrayList<>();
 LruCache<String,Bitmap> mem=new LruCache<String,Bitmap>(24*1024*1024){
  protected int sizeOf(String k,Bitmap b){return b.getByteCount();}};
 int bg(){return dark?0xFF101010:0xFFFFFFFF;}int soft(){return dark?0xFF181818:0xFFF6F4F0;}
 int card(){return dark?0xFF1C1C1C:0xFFFFFFFF;}int fg(){return dark?0xFFF4F1EA:0xFF141414;}
 int mut(){return dark?0xFFA8A8A8:0xFF6B6B6B;}int line(){return dark?0xFF2C2C2C:0xFFE7E2D9;}
 int dp(int v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}
 int swDp(){return getResources().getConfiguration().screenWidthDp;}
 boolean small(){return swDp()<360;}boolean tablet(){return swDp()>=600;}
 int sidePad(){return tablet()?dp(56):dp(16);}
 int artPad(){int w=swDp();return w>760?dp((w-680)/2):w<340?dp(13):w<380?dp(15):dp(18);}
 float bodySize(){return small()?16.5f:17.5f;}

 protected void onCreate(Bundle b){super.onCreate(b);
  dark=getSharedPreferences("p",0).getBoolean("dark",false);syncSplashAlias();
  getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(dark?0xFF111111:0xFFFFFFFF)); // match splash, no flash
  applyCachedCfg();
  fontScale=getSharedPreferences("p",0).getFloat("font",1f);
  // No auto notification-permission popup on launch (no policy requires it;
  // Android guidance is to ask in context). Reader enables it from the
  // drawer bell row ("Notifications: OFF — tap to allow").
  if(Build.VERSION.SDK_INT>=26){NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
   NotificationChannel ch=new NotificationChannel("news","Breaking News",NotificationManager.IMPORTANCE_HIGH);
   ch.setDescription("New Jonobarta stories");ch.enableVibration(true);nm.createNotificationChannel(ch);}
  NewsReceiver.schedule(this);
  // Deliver the v12-swallowed first test push promptly after updating.
  SharedPreferences sp0=getSharedPreferences("p",0);
  if(sp0.getInt("lastCampaign",-1)==1&&sp0.getInt("lastCampaignNotified",0)<1)
   NewsReceiver.checkNow(this);
  if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
   android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,()->handleBack());
  build();
  Intent launch=getIntent();
  boolean deepLink=launch!=null&&(launch.getIntExtra("postId",0)>0
   ||(launch.getStringExtra("url")!=null&&!launch.getStringExtra("url").isEmpty()));
  if(!deepLink)showLoadSplash();
  loadCats();load(true,false,!deepLink);fetchCfg();ping();handleNotificationIntent(getIntent());
  // v24: GitHub update check (dialog if a newer version is published;
  // throttled + snoozable, never blocks reading).
  UpdateChecker.checkForeground(this,(version,url,notes)->runOnUiThread(()->{
   if(isFinishing()||ghUpdateShown)return;ghUpdateShown=true;
   String msg="Jonobarta v"+version+" is available (you have v"+VERSION_NAME+").";
   if(notes!=null&&!notes.trim().isEmpty()){
    String n=notes.trim();if(n.length()>400)n=n.substring(0,400)+"…";
    msg+="\n\n"+n;}
   new AlertDialog.Builder(this).setTitle("Update available")
    .setMessage(msg)
    .setPositiveButton("Update now",(d,w)->openUrl(url))
    .setNegativeButton("Later",(d,w)->UpdateChecker.snooze(this,version))
    .setOnCancelListener(d->UpdateChecker.snooze(this,version))
    .show();}));}

 /* ---------- chrome ---------- */
 void build(){for(Animator a:anims)a.cancel();anims.clear();
  if(loadAnim!=null)loadAnim.cancel();
  articleWrap=null;drawer=null;featureWrap=null;pendingPosts=null;newPill=null;
  frame=new FrameLayout(this);root=new LinearLayout(this);root.setOrientation(1);
  root.setBackgroundColor(bg());frame.addView(root,new FrameLayout.LayoutParams(-1,-1));
  // masthead
  LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
  top.setPadding(dp(14),dp(10),dp(8),dp(2));
  View burger=iconView("menu",fg(),44);burger.setContentDescription("Sections menu");burger.setOnClickListener(v->toggleDrawer(true));top.addView(burger);
  LinearLayout mid=new LinearLayout(this);mid.setOrientation(1);mid.setGravity(Gravity.CENTER);
  LinearLayout logoRow=new LinearLayout(this);logoRow.setGravity(Gravity.CENTER);
  logoRow.addView(logoView(false,small()?148:tablet()?240:176));mid.addView(logoRow);
  TextView date=new TextView(this);
  date.setText(new SimpleDateFormat("EEEE, d MMMM yyyy",Locale.ENGLISH).format(new Date())+"  •  Dhaka");
  date.setTextSize(10.5f);date.setTextColor(mut());date.setGravity(Gravity.CENTER);mid.addView(date);
  mid.setOnClickListener(v->goHome());logoRow.setOnClickListener(v->goHome());
  top.addView(mid,new LinearLayout.LayoutParams(0,-2,1));
  View dm=iconView(dark?"sun":"moon",fg(),42);dm.setContentDescription("Dark mode");
  dm.setOnClickListener(v->toggleDark());
  top.addView(dm);
  View sb=iconView("search",fg(),42);sb.setContentDescription("Search news");sb.setOnClickListener(v->toggleSearch());top.addView(sb);
  root.addView(top);
  View rule=new View(this);rule.setBackgroundColor(fg());root.addView(rule,new LinearLayout.LayoutParams(-1,dp(2)));
  View rule2=new View(this);rule2.setBackgroundColor(RED);
  LinearLayout.LayoutParams r2=new LinearLayout.LayoutParams(-1,dp(1));r2.topMargin=dp(2);root.addView(rule2,r2);
  // breaking ticker
  LinearLayout tick=new LinearLayout(this);tick.setGravity(Gravity.CENTER_VERTICAL);
  tick.setBackgroundColor(dark?0xFF2A0E0E:0xFFFDECEC);tick.setPadding(dp(10),dp(6),dp(10),dp(6));
  TextView live=new TextView(this);live.setText(" \u25CF "+tickerLabel+" ");live.setTextSize(11);live.setTextColor(Color.WHITE);
  live.setTypeface(null,Typeface.BOLD);live.setBackground(round(RED,dp(4)));tick.addView(live);
  pulse(live);
  ticker=new TextView(this);ticker.setText("  Loading latest headlines…");ticker.setTextSize(13.5f);
  ticker.setTextColor(fg());ticker.setSingleLine(true);ticker.setEllipsize(TextUtils.TruncateAt.MARQUEE);
  ticker.setMarqueeRepeatLimit(-1);ticker.setSelected(true);ticker.setFocusable(true);
  if(!breakingText.isEmpty())ticker.setText("  "+breakingText);
  tick.setOnClickListener(v->{if(!breakingUrl.isEmpty())openUrl(breakingUrl);});
  tick.addView(ticker,new LinearLayout.LayoutParams(0,-2,1));root.addView(tick);
  FrameLayout loadTrack=new FrameLayout(this);loadTrack.setBackgroundColor(line());
  loadSeg=new View(this);loadSeg.setBackgroundColor(RED);
  loadTrack.addView(loadSeg,new FrameLayout.LayoutParams(dp(90),dp(3)));
  root.addView(loadTrack,new LinearLayout.LayoutParams(-1,dp(3)));loadTrack.setVisibility(View.GONE);
  loadSeg.setTag(loadTrack);
  // search row (slides)
  searchRow=new LinearLayout(this);searchRow.setPadding(dp(12),dp(8),dp(12),dp(4));searchRow.setVisibility(View.GONE);
  search=new EditText(this);search.setHint("Search news…");search.setTextColor(fg());search.setHintTextColor(mut());
  search.setSingleLine(true);search.setBackground(roundStroke(soft(),line(),dp(24)));search.setPadding(dp(16),0,dp(16),0);
  search.setImeOptions(3);
  search.setOnEditorActionListener((v,a,e)->{submitSearch();return true;});
  searchRow.addView(search,new LinearLayout.LayoutParams(0,dp(46),1));
  TextView go=chip("Search",true);go.setOnClickListener(v->submitSearch());
  LinearLayout.LayoutParams gl=new LinearLayout.LayoutParams(-2,dp(46));gl.leftMargin=dp(8);searchRow.addView(go,gl);
  root.addView(searchRow);
  // category tabs
  catBar=new HorizontalScrollView(this);catBar.setHorizontalScrollBarEnabled(false);root.addView(catBar);
  View cl=new View(this);cl.setBackgroundColor(line());root.addView(cl,new LinearLayout.LayoutParams(-1,dp(1)));
  status=new TextView(this);status.setTextColor(mut());status.setTextSize(11.5f);
  status.setPadding(dp(16),dp(5),dp(16),dp(2));root.addView(status);
  // feed
  feedScroll=new ScrollView(this);feedScroll.setVerticalScrollBarEnabled(false);
  list=new LinearLayout(this);list.setOrientation(1);list.setPadding(tablet()?dp(48):0,0,tablet()?dp(48):0,dp(20));
  feedScroll.addView(list);root.addView(feedScroll,new LinearLayout.LayoutParams(-1,0,1));
  // v20: no pull-to-refresh (Mehedi: auto-refresh covers it).
  root.addView(bottomNav());
  frame.setBackgroundColor(bg());
  // Edge-to-edge (enforced targetSdk 35+): keep masthead/bottom nav clear of system bars.
  frame.setOnApplyWindowInsetsListener((v,in)->{
   v.setPadding(in.getSystemWindowInsetLeft(),in.getSystemWindowInsetTop(),
    in.getSystemWindowInsetRight(),in.getSystemWindowInsetBottom());return in;});
  setContentView(frame);articleOpen=false;
  if(initialLoading&&loadSplash!=null){
   if(loadSplash.getParent()!=null)((ViewGroup)loadSplash.getParent()).removeView(loadSplash);
   frame.addView(loadSplash,new FrameLayout.LayoutParams(-1,-1));loadSplash.bringToFront();}
  if(articleLoading&&articleSplash!=null){
   if(articleSplash.getParent()!=null)((ViewGroup)articleSplash.getParent()).removeView(articleSplash);
   frame.addView(articleSplash,new FrameLayout.LayoutParams(-1,-1));articleSplash.bringToFront();}
  if(navLoading&&navSplash!=null){
   if(navSplash.getParent()!=null)((ViewGroup)navSplash.getParent()).removeView(navSplash);
   frame.addView(navSplash,new FrameLayout.LayoutParams(-1,-1));navSplash.bringToFront();}}

 TextView iconBtn(String s){TextView t=new TextView(this);t.setText(s);t.setTextSize(20);t.setTextColor(fg());
  t.setGravity(Gravity.CENTER);t.setPadding(dp(8),dp(6),dp(8),dp(6));t.setBackground(ripple());return t;}
 // Logo assets live in drawable-nodpi with transparent padding baked in, and
 // are decoded pre-scaled to the exact display size: no density upscale, no
 // edge crop, no late pop-in. Height is fixed from the aspect ratio up front
 // so layout never jumps while the bitmap decodes.
 Bitmap logoBitmap(String name,int widthPx){
  int id=getResources().getIdentifier(name,"drawable",getPackageName());
  if(id==0)return null;
  BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
  BitmapFactory.decodeResource(getResources(),id,o);
  int sample=1;while(o.outWidth/(sample*2)>=widthPx)sample*=2;
  BitmapFactory.Options o2=new BitmapFactory.Options();o2.inSampleSize=sample;o2.inScaled=false;
  return BitmapFactory.decodeResource(getResources(),id,o2);}
 ImageView logoView(boolean full,int widthDp){ImageView iv=new ImageView(this);
  int w=Math.min(widthDp,Math.max(120,swDp()-36));
  String name=full?(dark?"logo_dark_full":"logo_full"):(dark?"logo_dark":"logo");
  Bitmap bm=logoBitmap(name,dp(w));
  if(bm!=null)iv.setImageBitmap(bm);
  iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
  iv.setContentDescription("Jonobarta logo");
  float aspect=full?371f/1200f:322f/1200f;
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(w),dp(Math.round(w*aspect)));
  lp.gravity=Gravity.CENTER;iv.setLayoutParams(lp);return iv;}
 View iconView(String kind,int col,int sizeDp){IconView v=new IconView(this,kind,col,sizeDp);
  v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp),dp(sizeDp)));v.setBackground(ripple());
  v.setFocusable(true);return v;}
 class IconView extends View{String kind;int col;int sizeDp;
  IconView(Context c,String k,int col,int sizeDp){super(c);kind=k;this.col=col;this.sizeDp=sizeDp;}
  // Clean 24-unit grid icons. Glyph is capped ~24dp inside the larger touch
  // target so icons never look stretched/distorted on any screen density.
  protected void onDraw(Canvas cv){super.onDraw(cv);float w=getWidth(),h=getHeight();
   float glyphDp=Math.max(18f,Math.min(24f,sizeDp*0.6f));
   float u=dp((int)glyphDp)/24f;float cx=w/2f,cy=h/2f;
   Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
   p.setColor(col);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f*u);
   p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
   Path pa=new Path();
   switch(kind){
    case "menu":for(int i=-1;i<=1;i++)cv.drawLine(cx-7.5f*u,cy+i*4.5f*u,cx+7.5f*u,cy+i*4.5f*u,p);break;
    case "search":cv.drawCircle(cx-2.2f*u,cy-2.2f*u,5.8f*u,p);
     cv.drawLine(cx+2.2f*u,cy+2.2f*u,cx+7.5f*u,cy+7.5f*u,p);break;
    case "moon":{ // filled crescent: outer disc minus offset disc (even-odd)
     Path m=new Path();m.setFillType(Path.FillType.EVEN_ODD);
     m.addCircle(cx-1*u,cy,8.6f*u,Path.Direction.CW);
     m.addCircle(cx+3.2f*u,cy-2.6f*u,7.2f*u,Path.Direction.CW);
     Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(col);f.setStyle(Paint.Style.FILL);
     cv.drawPath(m,f);break;}
    case "sun":{Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(col);f.setStyle(Paint.Style.FILL);
     cv.drawCircle(cx,cy,4.2f*u,f);
     for(int i=0;i<8;i++){double a=i*Math.PI/4;
      cv.drawLine(cx+(float)Math.cos(a)*6.6f*u,cy+(float)Math.sin(a)*6.6f*u,
       cx+(float)Math.cos(a)*9.2f*u,cy+(float)Math.sin(a)*9.2f*u,p);}break;}
    case "home":pa.moveTo(cx-8*u,cy+0.5f*u);pa.lineTo(cx,cy-8*u);pa.lineTo(cx+8*u,cy+0.5f*u);
     pa.moveTo(cx-5.8f*u,cy-2*u);pa.lineTo(cx-5.8f*u,cy+8*u);pa.lineTo(cx+5.8f*u,cy+8*u);
     pa.lineTo(cx+5.8f*u,cy-2*u);cv.drawPath(pa,p);
     pa.reset();pa.moveTo(cx-2.2f*u,cy+8*u);pa.lineTo(cx-2.2f*u,cy+2.8f*u);
     pa.lineTo(cx+2.2f*u,cy+2.8f*u);pa.lineTo(cx+2.2f*u,cy+8*u);cv.drawPath(pa,p);break;
    case "clock":cv.drawCircle(cx,cy,8.4f*u,p);cv.drawLine(cx,cy,cx,cy-4.8f*u,p);
     cv.drawLine(cx,cy,cx+3.4f*u,cy+1.8f*u,p);break;
    case "bookmark":pa.moveTo(cx-5.8f*u,cy-8.6f*u);pa.lineTo(cx+5.8f*u,cy-8.6f*u);
     pa.lineTo(cx+5.8f*u,cy+8.6f*u);pa.lineTo(cx,cy+4.2f*u);pa.lineTo(cx-5.8f*u,cy+8.6f*u);pa.close();
     if(col==RED)p.setStyle(Paint.Style.FILL);cv.drawPath(pa,p);break;
    case "grid":for(int i=0;i<2;i++)for(int j=0;j<2;j++)
      cv.drawRoundRect(new RectF(cx-8.4f*u+i*9.6f*u,cy-8.4f*u+j*9.6f*u,
       cx-1.2f*u+i*9.6f*u,cy-1.2f*u+j*9.6f*u),1.8f*u,1.8f*u,p);break;
    case "back":cv.drawLine(cx+7.5f*u,cy,cx-7.5f*u,cy,p);pa.moveTo(cx-1.8f*u,cy-5.4f*u);
     pa.lineTo(cx-7.2f*u,cy);pa.lineTo(cx-1.8f*u,cy+5.4f*u);cv.drawPath(pa,p);break;
    case "share":cv.drawCircle(cx-6*u,cy,2.9f*u,p);cv.drawCircle(cx+6*u,cy-6.8f*u,2.9f*u,p);
     cv.drawCircle(cx+6*u,cy+6.8f*u,2.9f*u,p);
     cv.drawLine(cx-3.4f*u,cy-1.4f*u,cx+3.4f*u,cy-5.3f*u,p);
     cv.drawLine(cx-3.4f*u,cy+1.4f*u,cx+3.4f*u,cy+5.3f*u,p);break;
    case "bell":pa.moveTo(cx-6.2f*u,cy+5.8f*u);pa.lineTo(cx-6.2f*u,cy-0.5f*u);
     pa.arcTo(new RectF(cx-6.2f*u,cy-8.8f*u,cx+6.2f*u,cy+3.6f*u),180,180);
     pa.lineTo(cx+6.2f*u,cy+5.8f*u);cv.drawPath(pa,p);
     cv.drawLine(cx-8*u,cy+5.8f*u,cx+8*u,cy+5.8f*u,p);
     Paint f2=new Paint(Paint.ANTI_ALIAS_FLAG);f2.setColor(col);f2.setStyle(Paint.Style.FILL);
     cv.drawCircle(cx,cy+9.2f*u,1.7f*u,f2);break;
    case "font":{Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(col);
     f.setStyle(Paint.Style.FILL);f.setTextAlign(Paint.Align.CENTER);
     f.setTypeface(Typeface.SERIF);f.setTextSize(14.5f*u);
     cv.drawText("Aa",cx,cy+5.2f*u,f);break;}
    case "wa":{ // WhatsApp: speech bubble + handset, brand green
     cv.drawCircle(cx,cy-0.6f*u,8.2f*u,p);
     pa.moveTo(cx-5.6f*u,cy+5.6f*u);pa.lineTo(cx-8.6f*u,cy+9.4f*u);
     pa.lineTo(cx-1.8f*u,cy+7.2f*u);cv.drawPath(pa,p);
     Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(col);f.setStyle(Paint.Style.FILL);
     Path ph=new Path();
     ph.moveTo(cx-3.4f*u,cy-4.6f*u);ph.cubicTo(cx-4.8f*u,cy-4.6f*u,cx-5.4f*u,cy-3.4f*u,cx-5.2f*u,cy-2.2f*u);
     ph.cubicTo(cx-4.6f*u,cy+1.6f*u,cx-1.4f*u,cy+4.8f*u,cx+2.4f*u,cy+5.4f*u);
     ph.cubicTo(cx+3.6f*u,cy+5.6f*u,cx+4.8f*u,cy+5.0f*u,cx+4.8f*u,cy+3.6f*u);
     ph.lineTo(cx+4.8f*u,cy+2.2f*u);ph.lineTo(cx+1.8f*u,cy+1.2f*u);ph.lineTo(cx+0.8f*u,cy+2.6f*u);
     ph.cubicTo(cx-0.6f*u,cy+1.8f*u,cx-1.8f*u,cy+0.6f*u,cx-2.6f*u,cy-0.8f*u);
     ph.lineTo(cx-1.2f*u,cy-1.8f*u);ph.lineTo(cx-2.2f*u,cy-4.6f*u);ph.close();
     cv.drawPath(ph,f);break;}
    case "fb":{ // Facebook: filled disc + f
     Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(col);f.setStyle(Paint.Style.FILL);
     cv.drawCircle(cx,cy,9.2f*u,f);
     Paint t=new Paint(Paint.ANTI_ALIAS_FLAG);t.setColor(Color.WHITE);
     t.setTextAlign(Paint.Align.CENTER);t.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
     t.setTextSize(15.5f*u);cv.drawText("f",cx+0.6f*u,cy+7.6f*u,t);break;}
    case "x":{ // X
     Paint t=new Paint(Paint.ANTI_ALIAS_FLAG);t.setColor(col);
     t.setTextAlign(Paint.Align.CENTER);t.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
     t.setTextSize(14.5f*u);cv.drawText("X",cx,cy+5.2f*u,t);break;}
    case "copy":{ // two overlapping sheets
     cv.drawRoundRect(new RectF(cx-2.5f*u,cy-8.6f*u,cx+8.6f*u,cy+3.5f*u),2.2f*u,2.2f*u,p);
     Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(bg());f.setStyle(Paint.Style.FILL);
     RectF front=new RectF(cx-8.6f*u,cy-3.5f*u,cx+2.5f*u,cy+8.6f*u);
     cv.drawRoundRect(front,2.2f*u,2.2f*u,f);cv.drawRoundRect(front,2.2f*u,2.2f*u,p);break;}
    case "more":{ // ellipsis
     Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(col);f.setStyle(Paint.Style.FILL);
     for(int i=-1;i<=1;i++)cv.drawCircle(cx+i*6.4f*u,cy,2.1f*u,f);break;}
    case "shield": // Rumor Check
     pa.moveTo(cx,cy-9*u);pa.lineTo(cx+7.4f*u,cy-6.2f*u);pa.lineTo(cx+7.4f*u,cy+0.5f*u);
     pa.cubicTo(cx+7.4f*u,cy+5.4f*u,cx+4.2f*u,cy+8.2f*u,cx,cy+9.6f*u);
     pa.cubicTo(cx-4.2f*u,cy+8.2f*u,cx-7.4f*u,cy+5.4f*u,cx-7.4f*u,cy+0.5f*u);
     pa.lineTo(cx-7.4f*u,cy-6.2f*u);pa.close();cv.drawPath(pa,p);
     pa.reset();pa.moveTo(cx-3.6f*u,cy+0.2f*u);pa.lineTo(cx-1.1f*u,cy+2.9f*u);
     pa.lineTo(cx+4.2f*u,cy-3.2f*u);cv.drawPath(pa,p);break;
    case "pin": // Dhaka Live
     pa.moveTo(cx,cy+9.6f*u);
     pa.cubicTo(cx-6.8f*u,cy+3.4f*u,cx-8.2f*u,cy+0.6f*u,cx-8.2f*u,cy-2.2f*u);
     pa.arcTo(new RectF(cx-8.2f*u,cy-10.4f*u,cx+8.2f*u,cy+6.0f*u),180,180);
     pa.cubicTo(cx+8.2f*u,cy+0.6f*u,cx+6.8f*u,cy+3.4f*u,cx,cy+9.6f*u);
     cv.drawPath(pa,p);cv.drawCircle(cx,cy-2.2f*u,3.1f*u,p);break;
    case "tag":{ // Price Truth
     pa.moveTo(cx-8.6f*u,cy-3.4f*u);pa.lineTo(cx-3.4f*u,cy-8.6f*u);
     pa.lineTo(cx+8.6f*u,cy-8.6f*u);pa.lineTo(cx+8.6f*u,cy+3.4f*u);
     pa.lineTo(cx+3.4f*u,cy+8.6f*u);pa.close();cv.drawPath(pa,p);
     Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(col);f.setStyle(Paint.Style.FILL);
     cv.drawCircle(cx+4.4f*u,cy-4.4f*u,1.9f*u,f);break;}
    default:cv.drawCircle(cx,cy,7*u,p);}}}
 void goHome(){cancelArticleLoading();cancelNavLoading();
  featureSeq++;featureWrap=null;featureKind=null;
  if(drawer!=null)toggleDrawer(false);
  while(frame.getChildCount()>1)frame.removeViewAt(frame.getChildCount()-1);
  articleOpen=false;currentPost=null;articleScroll=null;articleWrap=null;catId=0;query="";catNameSel="Latest";tab=0;searchOpen=false;
  build();loadCats();load(true);feedScroll.scrollTo(0,0);}
 void setLoading(boolean on){if(loadSeg==null)return;View track=(View)loadSeg.getTag();
  if(on){track.setVisibility(View.VISIBLE);
   if(loadAnim!=null)loadAnim.cancel();
   loadSeg.post(()->{int tw=track.getWidth();if(tw<=0)tw=dp(360);
    loadAnim=ObjectAnimator.ofFloat(loadSeg,"translationX",-dp(90),tw);
    loadAnim.setDuration(900);loadAnim.setRepeatCount(ValueAnimator.INFINITE);
    loadAnim.setRepeatMode(ValueAnimator.REVERSE);
    loadAnim.setInterpolator(new AccelerateDecelerateInterpolator());loadAnim.start();});}
  else{if(loadAnim!=null)loadAnim.cancel();track.setVisibility(View.GONE);}}
 TextView chip(String s,boolean filled){TextView t=new TextView(this);t.setText(s);t.setTextSize(13.5f);
  t.setGravity(Gravity.CENTER);t.setPadding(dp(16),dp(9),dp(16),dp(9));
  t.setTypeface(null,Typeface.BOLD);t.setTextColor(filled?Color.WHITE:fg());
  t.setBackground(filled?round(RED,dp(24)):roundStroke(soft(),line(),dp(24)));return t;}
 GradientDrawable round(int c,int r){GradientDrawable g=new GradientDrawable();g.setColor(c);g.setCornerRadius(r);return g;}
 GradientDrawable roundStroke(int c,int s,int r){GradientDrawable g=round(c,r);g.setStroke(dp(1),s);return g;}
 Drawable ripple(){return new RippleDrawable(ColorStateList.valueOf(0x33C62828),null,round(Color.WHITE,dp(8)));}
 void pulse(View v){ObjectAnimator a=ObjectAnimator.ofFloat(v,"alpha",1f,0.45f,1f);
  a.setDuration(1400);a.setRepeatCount(ValueAnimator.INFINITE);anims.add(a);a.start();}
 void toggleSearch(){searchOpen=!searchOpen;
  if(searchOpen){showNavLoadingBrief("Loading search\u2026");
   searchRow.setVisibility(View.VISIBLE);searchRow.setAlpha(0);searchRow.setTranslationY(-dp(14));
   searchRow.animate().alpha(1).translationY(0).setDuration(240).start();search.requestFocus();}
  else searchRow.animate().alpha(0).translationY(-dp(14)).setDuration(180)
   .withEndAction(()->searchRow.setVisibility(View.GONE)).start();}
 void submitSearch(){query=search.getText().toString().trim();catId=0;catNameSel="Search";
  tab=0;searchOpen=false;build();loadCats();load(true);}

 LinearLayout bottomNav(){LinearLayout nav=new LinearLayout(this);nav.setBackgroundColor(card());
  nav.setPadding(0,dp(4),0,dp(6));nav.setElevation(dp(8));
  String[][] items={{"home","Home"},{"clock","Latest"},{"bookmark","Saved"},{"grid","Sections"}};
  for(int i=0;i<items.length;i++){final int idx=i;
   LinearLayout cell=new LinearLayout(this);cell.setOrientation(1);cell.setGravity(Gravity.CENTER);
   View ic=iconView(items[i][0],tab==idx?RED:mut(),26);ic.setBackground(null);
   TextView lb=new TextView(this);lb.setText(items[i][1]);lb.setTextSize(10.5f);lb.setGravity(Gravity.CENTER);
   lb.setTextColor(tab==idx?RED:mut());if(tab==idx)lb.setTypeface(null,Typeface.BOLD);
   LinearLayout.LayoutParams icp=new LinearLayout.LayoutParams(dp(30),dp(30));icp.gravity=Gravity.CENTER;cell.addView(ic,icp);cell.addView(lb);cell.setBackground(ripple());
   cell.setOnClickListener(v->{cell.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90)
     .withEndAction(()->cell.animate().scaleX(1).scaleY(1).setDuration(140).start()).start();
    if(idx<3)tab=idx;
    if(idx==0){goHome();}
    else if(idx==1){catId=0;query="";catNameSel="Latest";build();loadCats();load(true);feedScroll.scrollTo(0,0);}
    else if(idx==2){build();loadCats();showBookmarks(true);}
    else toggleDrawer(true);});
   nav.addView(cell,new LinearLayout.LayoutParams(0,-2,1));}
  return nav;}

 // v18 splash (Mehedi): Jonobarta icon with dashed segments rotating in
 // a circle around it. No top loading bar, no dots, no progress bar.
 // Light by default, dark only if the reader chose dark (existing rule).
 LinearLayout makeSplashView(){return makeSplashView("Loading latest news\u2026");}
 LinearLayout makeSplashView(String loadText){
  LinearLayout s=new LinearLayout(this);s.setOrientation(1);s.setGravity(Gravity.CENTER);
  s.setBackgroundColor(dark?0xFF111111:0xFFFFFFFF);s.setElevation(dp(24));
  s.setClickable(true); // block taps to content underneath while loading
  FrameLayout iconWrap=new FrameLayout(this);
  DashedRingView ring=new DashedRingView(this);
  iconWrap.addView(ring,new FrameLayout.LayoutParams(-1,-1));
  ImageView appIcon=new ImageView(this);
  Bitmap ib=logoBitmap("splash_icon",dp(132));
  if(ib!=null)appIcon.setImageBitmap(ib);
  appIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
  appIcon.setContentDescription("Jonobarta");
  iconWrap.addView(appIcon,new FrameLayout.LayoutParams(dp(132),dp(132),Gravity.CENTER));
  LinearLayout.LayoutParams iwp=new LinearLayout.LayoutParams(dp(196),dp(196));
  iwp.gravity=Gravity.CENTER;iwp.bottomMargin=dp(18);s.addView(iconWrap,iwp);
  ImageView logo=logoView(true,small()?250:300);
  s.addView(logo);
  TextView tag=new TextView(this);tag.setText("Independent. Fearless. Free.");tag.setTextSize(12);
  tag.setTextColor(dark?0xFFFF5252:0xFFC62828);tag.setGravity(Gravity.CENTER);
  tag.setLetterSpacing(0.12f);tag.setPadding(0,dp(6),0,0);s.addView(tag);
  TextView lt=new TextView(this);lt.setText(loadText);lt.setTextSize(12.5f);
  lt.setTextColor(dark?0xFFCCCCCC:0xFF666666);lt.setGravity(Gravity.CENTER);
  lt.setPadding(0,dp(16),0,0);s.addView(lt);
  return s;}
 // Warm-return splash (existing behaviour): brief timed overlay.
 void splash(){splash(1650);}
 void splash(int holdMs){if(initialLoading||articleLoading)return;
  LinearLayout s=makeSplashView();
  frame.addView(s,new FrameLayout.LayoutParams(-1,-1));s.bringToFront();
  s.postDelayed(()->s.animate().alpha(0).setDuration(420)
   .withEndAction(()->frame.removeView(s)).start(),holdMs);}
 // Initial-load splash: stays until the first feed load completes/fails,
 // with a hard max wait so a dead network can never trap the reader.
 void showLoadSplash(){initialLoading=true;loadSplash=makeSplashView();
  frame.addView(loadSplash,new FrameLayout.LayoutParams(-1,-1));loadSplash.bringToFront();
  autoHandler.removeCallbacks(initialTimeout);
  autoHandler.postDelayed(initialTimeout,10000);}
 void hideLoadSplash(){autoHandler.removeCallbacks(initialTimeout);
  if(loadSplash==null)return;final View s=loadSplash;loadSplash=null;
  s.animate().alpha(0).setDuration(350)
   .withEndAction(()->{if(s.getParent()!=null)((ViewGroup)s.getParent()).removeView(s);}).start();}
 void finishInitialLoad(){if(!initialLoading)return;initialLoading=false;hideLoadSplash();}
 int showArticleLoading(){
  if(articleLoading&&articleSplash!=null){articleSplash.bringToFront();return articleLoadSeq;}
  final int seq=++articleLoadSeq;articleLoading=true;
  articleSplash=makeSplashView("Loading story\u2026");
  frame.addView(articleSplash,new FrameLayout.LayoutParams(-1,-1));
  articleSplash.bringToFront();
  // Never stuck: after 10s reveal the article/error underneath.
  autoHandler.postDelayed(()->{if(articleLoading&&seq==articleLoadSeq)
   hideArticleLoading(seq);},10000);
  return seq;}
 void hideArticleLoading(int seq){
  if(seq!=articleLoadSeq||!articleLoading)return;
  articleLoading=false;final View sp=articleSplash;articleSplash=null;
  if(sp==null)return;
  sp.animate().alpha(0).setDuration(300)
   .withEndAction(()->{if(sp.getParent()!=null)((ViewGroup)sp.getParent()).removeView(sp);}).start();}
 void cancelArticleLoading(){articleLoadSeq++;articleLoading=false;
  if(articleSplash!=null){if(articleSplash.getParent()!=null)
   ((ViewGroup)articleSplash.getParent()).removeView(articleSplash);articleSplash=null;}}
 // Navigation ring overlay. Reuses the same splash visual; stays until
 // the navigation load/render completes (min ~300ms so instant cached
 // navigations still show it briefly, hard max 10s so never stuck).
 int showNavLoading(String text){
  if(initialLoading||frame==null)return 0;
  if(navLoading&&navSplash!=null){navSplash.bringToFront();return navSeq;}
  final int seq=++navSeq;navLoading=true;navShownAt=System.currentTimeMillis();
  navSplash=makeSplashView(text);
  frame.addView(navSplash,new FrameLayout.LayoutParams(-1,-1));
  navSplash.bringToFront();
  autoHandler.postDelayed(()->{if(navLoading&&seq==navSeq)hideNavLoading(seq);},10000);
  return seq;}
 void hideNavLoading(int seq){
  if(seq==0||seq!=navSeq||!navLoading)return;
  long wait=300-(System.currentTimeMillis()-navShownAt);
  if(wait>0){autoHandler.postDelayed(()->hideNavLoading(seq),wait);return;}
  navLoading=false;final View sp=navSplash;navSplash=null;
  if(sp==null)return;
  sp.animate().alpha(0).setDuration(260)
   .withEndAction(()->{if(sp.getParent()!=null)((ViewGroup)sp.getParent()).removeView(sp);}).start();}
 void showNavLoadingBrief(String text){int seq=showNavLoading(text);
  if(seq!=0)autoHandler.postDelayed(()->hideNavLoading(seq),320);}
 void cancelNavLoading(){navSeq++;navLoading=false;
  if(navSplash!=null){if(navSplash.getParent()!=null)
   ((ViewGroup)navSplash.getParent()).removeView(navSplash);navSplash=null;}}

 /* drawer */
 View starSpin(View v){return v;}
 void toggleDrawer(boolean open){
  if(drawer!=null){View d=drawer;drawer=null;
   d.animate().translationX(-dp(300)).setDuration(260).withEndAction(()->frame.removeView(d)).start();return;}
  if(!open)return;
  FrameLayout wrap=new FrameLayout(this);wrap.setBackgroundColor(0x66000000);
  LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);panel.setBackgroundColor(bg());
  panel.setPadding(dp(18),dp(18),dp(18),dp(18));
  ImageView h=logoView(false,190);LinearLayout.LayoutParams hp=
   new LinearLayout.LayoutParams(dp(190),-2);hp.gravity=Gravity.LEFT;h.setLayoutParams(hp);panel.addView(h);
  TextView tg=new TextView(this);tg.setText(taglineCfg);tg.setTextColor(RED);
  tg.setTextSize(11);tg.setPadding(0,dp(2),0,dp(14));panel.addView(tg);
  ScrollView sv=new ScrollView(this);LinearLayout col=new LinearLayout(this);col.setOrientation(1);sv.addView(col);
  LinearLayout homeRow=new LinearLayout(this);homeRow.setGravity(Gravity.CENTER_VERTICAL);
  homeRow.setBackground(ripple());homeRow.setPadding(dp(2),dp(8),dp(2),dp(8));
  homeRow.addView(iconView("home",RED,30));
  TextView ht=new TextView(this);ht.setText("  Home");ht.setTextSize(17);ht.setTypeface(null,Typeface.BOLD);
  ht.setTextColor(fg());homeRow.addView(ht);homeRow.setOnClickListener(v->goHome());col.addView(homeRow);
  boolean notifOn=android.os.Build.VERSION.SDK_INT<33||
   checkSelfPermission("android.permission.POST_NOTIFICATIONS")==0;
  LinearLayout bellRow=new LinearLayout(this);bellRow.setGravity(Gravity.CENTER_VERTICAL);
  bellRow.setBackground(ripple());bellRow.setPadding(dp(2),dp(8),dp(2),dp(8));
  bellRow.addView(iconView("bell",notifOn?RED:mut(),30));
  TextView bt=new TextView(this);bt.setText("  Notifications: "+(notifOn?"ON":"OFF — tap to allow"));
  bt.setTextSize(15.5f);bt.setTextColor(fg());bellRow.addView(bt);
  bellRow.setOnClickListener(v->{if(android.os.Build.VERSION.SDK_INT>=33&&
    checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)
    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);
   else{Intent i=new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
    i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName());startActivity(i);}});
  col.addView(bellRow);
  addDrawerItem(col,"Latest",0);
  JSONArray dcats=filteredCats();
  if(dcats!=null)for(int i=0;i<dcats.length();i++){JSONObject c=dcats.optJSONObject(i);
   if(c!=null&&c.optInt("count")>0)addDrawerItem(col,c.optString("name"),c.optInt("id"));}
  TextView flab=new TextView(this);flab.setText("TRACK & CHECK");flab.setTextSize(11);
  flab.setTypeface(null,Typeface.BOLD);flab.setTextColor(mut());flab.setLetterSpacing(0.1f);
  flab.setPadding(dp(4),dp(16),dp(4),dp(4));col.addView(flab);
  for(String[] f:FEATURES)addDrawerFeature(col,f);
  addDrawerLink(col,"Website","website_url");addDrawerLink(col,"Facebook","facebook_url");
  addDrawerLink(col,"YouTube","youtube_url");addDrawerLink(col,"Privacy Policy","privacy_url");
  addDrawerLink(col,"Terms of Service","terms_url");
  String ce=cfgStr("contact_email","");
  if(!ce.isEmpty()){TextView ct=new TextView(this);ct.setText("Contact: "+ce);ct.setTextSize(15);
   ct.setTextColor(fg());ct.setPadding(dp(4),dp(11),dp(4),dp(11));ct.setBackground(ripple());
   ct.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_SENDTO,android.net.Uri.parse("mailto:"+ce)));}catch(Exception ignored){}});
   col.addView(ct);}
  panel.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
  TextView foot=new TextView(this);foot.setText("jonobarta.com \u2022 v"+VERSION_NAME);foot.setTextColor(mut());
  foot.setTextSize(11);panel.addView(foot);
  FrameLayout.LayoutParams pl=new FrameLayout.LayoutParams(Math.min(dp(300),(int)(getResources().getDisplayMetrics().widthPixels*0.86)),-1);wrap.addView(panel,pl);
  wrap.setOnClickListener(v->toggleDrawer(false));
  panel.setOnClickListener(v->{});
  frame.addView(wrap,new FrameLayout.LayoutParams(-1,-1));drawer=wrap;
  // v22: no loading ring for Sections tab / drawer open (nothing loads)
  panel.setTranslationX(-dp(300));panel.animate().translationX(0).setDuration(300)
   .setInterpolator(new DecelerateInterpolator()).start();}
 void addDrawerItem(LinearLayout col,String name,int id){TextView t=new TextView(this);t.setText(name);
  t.setTextSize(16.5f);t.setTextColor(id==catId?RED:fg());if(id==catId)t.setTypeface(null,Typeface.BOLD);
  t.setPadding(dp(4),dp(11),dp(4),dp(11));t.setBackground(ripple());
  t.setOnClickListener(v->{catId=id;catNameSel=name;query="";toggleDrawer(false);tab=1;build();loadCats();load(true);});
  col.addView(t);View l=new View(this);l.setBackgroundColor(line());col.addView(l,new LinearLayout.LayoutParams(-1,dp(1)));}

 /* ---------- data ---------- */
 JSONArray rawCats;
 JSONArray filteredCats(){return rawCats==null?null:filterCats(rawCats);}
 void loadCats(){if(rawCats!=null){renderCatTabs();return;}
  ex.execute(()->{try{rawCats=new JSONArray(fetch(API+"categories?per_page=50&hide_empty=true&orderby=count&order=desc&_fields=id,name,count","cats"));
   runOnUiThread(this::renderCatTabs);}catch(Exception ignored){}});}
 void renderCatTabs(){JSONArray a=filteredCats();if(catBar==null||a==null)return;
  catsCache=a;selCatCell=null;LinearLayout row=new LinearLayout(this);
  row.setPadding(dp(10),dp(2),dp(10),dp(0));addTab(row,"Latest",0);
  for(int i=0;i<a.length();i++){JSONObject c=a.optJSONObject(i);
   if(c!=null&&c.optInt("count")>0)addTab(row,c.optString("name"),c.optInt("id"));}
  catBar.removeAllViews();catBar.addView(row);
  // Keep the selected category visible: centre it in the tab bar instead
  // of leaving the bar scrolled back to Latest after every rebuild.
  final View sel=selCatCell;final HorizontalScrollView bar=catBar;
  if(sel!=null)bar.post(()->{int x=sel.getLeft()-(bar.getWidth()-sel.getWidth())/2;
   bar.smoothScrollTo(Math.max(0,x),0);});}
 void addTab(LinearLayout row,String name,int id){LinearLayout cell=new LinearLayout(this);cell.setOrientation(1);
  TextView t=new TextView(this);t.setText(name);t.setTextSize(14.5f);t.setPadding(dp(11),dp(9),dp(11),dp(7));
  boolean sel=id==catId&&tab!=2&&query.isEmpty();
  t.setTextColor(sel?RED:fg());if(sel)t.setTypeface(null,Typeface.BOLD);
  if(sel){t.setBackground(round(dark?0xFF3A1414:0xFFFDECEC,dp(16)));selCatCell=cell;}
  cell.addView(t);View u=new View(this);u.setBackgroundColor(sel?RED:Color.TRANSPARENT);
  cell.addView(u,new LinearLayout.LayoutParams(-1,dp(3)));cell.setBackground(ripple());
  cell.setOnClickListener(v->{catId=id;catNameSel=name;query="";tab=1;build();loadCats();load(true);});
  row.addView(cell);}

 String enc(String q){try{return URLEncoder.encode(q,"UTF-8");}catch(Exception e){return q;}}
 String fetch(String url,String key)throws Exception{File f=new File(getCacheDir(),key+".json");
  Exception last=null;
  for(int attempt=0;attempt<2;attempt++){
   try{// v16: cache-buster on EVERY request (was retry-only) so no
    // Cloudflare/WP/proxy cache can serve a stale feed; disk cache
    // below is offline fallback only, never the first source.
    String u=url+(url.contains("?")?"&":"?")+"_jb="+System.currentTimeMillis()+"_"+attempt;
    HttpURLConnection c=(HttpURLConnection)new URL(u).openConnection();
    c.setUseCaches(false);
    c.setConnectTimeout(5000);c.setReadTimeout(9000);
    c.setRequestProperty("User-Agent","JonobartaAndroid/23.0");c.setRequestProperty("Accept","application/json");
    c.setRequestProperty("Cache-Control","no-cache, no-store, must-revalidate");
    c.setRequestProperty("Pragma","no-cache");
    if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());
    String body=new String(readBytes(c.getInputStream()),"UTF-8");
    String t=body.trim();
    // Cloudflare sometimes answers API calls with an HTML "One moment"
    // challenge (HTTP 200). v13 cached that HTML and kept showing the
    // old feed. Never cache non-JSON; retry once, then use good cache.
    if(!t.startsWith("[")&&!t.startsWith("{"))throw new IOException("challenge");
    try(FileOutputStream o=new FileOutputStream(f)){o.write(body.getBytes("UTF-8"));}return body;}
   catch(Exception e){last=e;
    if(attempt==0){try{Thread.sleep(400);}catch(Exception ignored){}}}}
  if(f.exists()){String cached=new String(readBytes(new FileInputStream(f)),"UTF-8");
   String t=cached.trim();
   if(t.startsWith("[")||t.startsWith("{"))return cached;
   f.delete();} // poisoned cache from v13
  throw last;}
 static byte[] readBytes(InputStream in)throws Exception{ByteArrayOutputStream o=new ByteArrayOutputStream();
  byte[] b=new byte[16384];int n;while((n=in.read(b))>0)o.write(b,0,n);in.close();return o.toByteArray();}

 // Single-attempt fetch (no retry sleep) for the fast feed endpoint.
 String fetchOnce(String url)throws Exception{
  String u=url+(url.contains("?")?"&":"?")+"_jb="+System.currentTimeMillis();
  HttpURLConnection c=(HttpURLConnection)new URL(u).openConnection();
  c.setUseCaches(false);c.setConnectTimeout(5000);c.setReadTimeout(9000);
  c.setRequestProperty("User-Agent","JonobartaAndroid/23.0");
  c.setRequestProperty("Accept","application/json");
  c.setRequestProperty("Cache-Control","no-cache, no-store, must-revalidate");
  if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());
  String body=new String(readBytes(c.getInputStream()),"UTF-8");
  String t=body.trim();
  if(!t.startsWith("[")&&!t.startsWith("{"))throw new IOException("challenge");
  return body;}

 boolean hasCachedFeed(int c,String q){return new File(getCacheDir(),
  "feed_posts3_"+c+"_1_"+q.hashCode()+".json").exists();}

 void load(boolean fresh){load(fresh,false);}
 void load(boolean fresh,boolean silent){load(fresh,silent,true);}
 void load(boolean fresh,boolean silent,boolean ring){
  if(tab==2){if(!silent)showBookmarks(ring);return;}
  // Ring for every user-initiated feed load (home/category/tab/drawer/
  // search/load-more); silent auto-refresh and background loads skip it.
  final int ringSeq=(!silent&&ring&&!initialLoading)
   ?showNavLoading(fresh?("Loading "+catNameSel+"\u2026"):"Loading more stories\u2026"):0;
  if(fresh){page=1;}
  if(!silent){pendingPosts=null;hideNewPill();
   status.setText("Loading "+catNameSel+"\u2026");
   if(!initialLoading&&fresh&&posts.isEmpty()&&!hasCachedFeed(catId,query))skeleton();}
  final int seq=++loadSeq;final int reqCat=catId,reqPage=page;final String reqQuery=query,reqName=catNameSel;
  // Slim feed (v14): no content/_embed. The old heavy request drew
  // Cloudflare HTML challenges, so Latest silently stayed stale while
  // the light background check still sent pushes. Thumbnails come from
  // one batched media call; article body loads on open.
  String url=API+"posts?per_page="+perPage+"&page="+reqPage
   +"&_fields=id,date,link,title,excerpt,featured_media,categories"
   +(reqCat>0?"&categories="+reqCat:"")+(reqQuery.isEmpty()?"":"&search="+enc(reqQuery));
  String key="posts3_"+reqCat+"_"+reqPage+"_"+reqQuery.hashCode();
  // v17 instant render: show last enriched feed from disk immediately,
  // network refresh replaces it silently a moment later.
  if(fresh&&reqPage==1&&posts.isEmpty())try{File cf=new File(getCacheDir(),"feed_"+key+".json");
   if(cf.exists()){JSONArray ca=new JSONArray(new String(readBytes(new FileInputStream(cf)),"UTF-8"));
    if(ca.length()>0){for(int i=0;i<ca.length();i++)posts.add(ca.getJSONObject(i));
     status.setText(reqName+"  \u2022  updating\u2026");render(false);}}}catch(Exception ignored){}
  ex.execute(()->{try{List<JSONObject> np=null;
    // v17 fast path: one small request to the plugin feed (posts+thumbs+
    // categories together). Falls back to the WP REST two-step below if
    // the plugin update is not installed yet (404 is fast, no retry wait).
    try{String fu="https://jonobarta.com/wp-json/ledgerpress/v1/app-feed?per_page="+perPage
      +"&page="+reqPage+(reqCat>0?"&categories="+reqCat:"")
      +(reqQuery.isEmpty()?"":"&search="+enc(reqQuery));
     JSONArray fa=new JSONArray(fetchOnce(fu));
     np=new ArrayList<>();for(int i=0;i<fa.length();i++)np.add(fa.getJSONObject(i));}
    catch(Exception fastFail){np=null;}
    if(np==null){JSONArray a=new JSONArray(fetch(url,key));np=new ArrayList<>();
     for(int i=0;i<a.length();i++)np.add(a.getJSONObject(i));
     enrich(np);}
    final List<JSONObject> npF=np;
    try{JSONArray save=new JSONArray();for(JSONObject o:npF)save.put(o);
     try(FileOutputStream o=new FileOutputStream(new File(getCacheDir(),"feed_"+key+".json")))
      {o.write(save.toString().getBytes("UTF-8"));}}catch(Exception ignored){}
    runOnUiThread(()->{if(seq!=loadSeq||tab==2)return;
     lastFeedAt=System.currentTimeMillis();
     if(silent){ // auto-refresh: touch UI only if something is new
      boolean same=!npF.isEmpty()&&!posts.isEmpty()
       &&npF.get(0).optInt("id")==posts.get(0).optInt("id")
       &&npF.size()==Math.min(posts.size(),npF.size());
      if(same)return;
      int sy=feedScroll!=null?feedScroll.getScrollY():0;
      if(sy>dp(80)){pendingPosts=npF;showNewPill();return;} // no scroll jump
      posts.clear();posts.addAll(npF);
      status.setText(reqName+"  \u2022  "+posts.size()+" stories");
      updateTicker(reqCat,reqQuery);render(false);
      if(feedScroll!=null)feedScroll.scrollTo(0,0);return;}
     if(fresh)posts.clear();posts.addAll(npF);
     status.setText(reqName+"  \u2022  "+posts.size()+" stories");
     updateTicker(reqCat,reqQuery);
     setLoading(false);render();finishInitialLoad();hideNavLoading(ringSeq);});}
   catch(Exception e){runOnUiThread(()->{if(seq!=loadSeq||tab==2)return;
     if(silent)return; // keep current feed; autoTick retries in 60s
     setLoading(false);
     status.setText("No connection \u2014 cached stories shown if available.");
     if(posts.isEmpty()){list.removeAllViews();list.addView(emptyMsg("Could not load news.\nCheck connection; news will retry automatically."));}
     else render();
     finishInitialLoad();hideNavLoading(ringSeq);});}});}
 void updateTicker(int reqCat,String reqQuery){
  if(ticker==null)return;
  if(!breakingText.isEmpty()){ticker.setText("  "+breakingText);ticker.setSelected(true);}
  else if(!posts.isEmpty()){ticker.setText("  "+clean(title(posts.get(0)))+"   \u2022   "+
    (posts.size()>1?clean(title(posts.get(1))):"")+"   \u2022   "+
    (posts.size()>2?clean(title(posts.get(2))):""));ticker.setSelected(true);
   if(reqCat==0&&reqQuery.isEmpty()){int lid=posts.get(0).optInt("id");
    SharedPreferences sp=getSharedPreferences("p",0);
    if(lid>sp.getInt("lastId",0))sp.edit().putInt("lastId",lid).apply();}}}
 void showNewPill(){if(newPill!=null||frame==null)return;
  TextView pill=new TextView(this);pill.setText("\u2191  New stories");
  pill.setTextSize(14);pill.setTextColor(Color.WHITE);
  pill.setTypeface(null,Typeface.BOLD);pill.setGravity(Gravity.CENTER);
  pill.setPadding(dp(20),dp(11),dp(20),dp(11));pill.setBackground(round(RED,dp(24)));
  pill.setElevation(dp(10));
  FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
  lp.bottomMargin=dp(86);frame.addView(pill,lp);newPill=pill;
  pill.setAlpha(0);pill.setTranslationY(dp(16));
  pill.animate().alpha(1).translationY(0).setDuration(260).start();
  pill.setOnClickListener(v->{if(pendingPosts!=null){posts.clear();
    posts.addAll(pendingPosts);pendingPosts=null;page=1;
    status.setText("Latest  \u2022  "+posts.size()+" stories");
    updateTicker(0,"");render(false);}
   hideNewPill();
   if(feedScroll!=null)feedScroll.post(()->feedScroll.scrollTo(0,0));});}
 void hideNewPill(){if(newPill!=null&&frame!=null)frame.removeView(newPill);newPill=null;}
 // Attach featured-media + category names in the _embedded shape the
 // renderers already use, via one batched media request.
 void enrich(List<JSONObject> np){
  try{if(rawCats==null)try{rawCats=new JSONArray(fetch(API
    +"categories?per_page=50&hide_empty=true&orderby=count&order=desc&_fields=id,name,count","cats"));}
   catch(Exception ignored){}
   StringBuilder ids=new StringBuilder();
   for(JSONObject p:np){int mid=p.optInt("featured_media",0);
    if(mid>0){if(ids.length()>0)ids.append(",");ids.append(mid);}}
   java.util.Map<Integer,JSONObject> media=new java.util.HashMap<>();
   if(ids.length()>0){JSONArray ma=new JSONArray(fetch(API+"media?per_page=100&include="+ids
     +"&_fields=id,source_url,caption,media_details","media_"+ids.toString().hashCode()));
    for(int i=0;i<ma.length();i++){JSONObject m=ma.optJSONObject(i);
     if(m!=null)media.put(m.optInt("id"),m);}}
   for(JSONObject p:np){JSONObject emb=new JSONObject();
    JSONObject m=media.get(p.optInt("featured_media",0));
    if(m!=null)emb.put("wp:featuredmedia",new JSONArray().put(m));
    JSONArray term=new JSONArray();JSONArray group=new JSONArray();
    JSONArray pc=p.optJSONArray("categories");
    if(pc!=null&&rawCats!=null)for(int i=0;i<pc.length();i++)
     for(int j=0;j<rawCats.length();j++){JSONObject c=rawCats.optJSONObject(j);
      if(c!=null&&c.optInt("id")==pc.optInt(i))
       group.put(new JSONObject().put("name",c.optString("name")));}
    if(group.length()>0)term.put(group);
    emb.put("wp:term",term);p.put("_embedded",emb);}
  }catch(Exception ignored){}}

 void skeleton(){list.removeAllViews();
  for(int i=0;i<5;i++){LinearLayout r=new LinearLayout(this);r.setPadding(dp(16),dp(14),dp(16),dp(14));
   LinearLayout col=new LinearLayout(this);col.setOrientation(1);
   col.addView(bar(dp(90),dp(10)));col.addView(bar(-1,dp(16)));col.addView(bar(dp(180),dp(16)));
   r.addView(col,new LinearLayout.LayoutParams(0,-2,1));
   View img=new View(this);img.setBackground(round(line(),dp(10)));
   LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(dp(108),dp(94));il.leftMargin=dp(12);
   r.addView(img,il);list.addView(r);
   ObjectAnimator a=ObjectAnimator.ofFloat(r,"alpha",0.35f,0.9f,0.35f);
   a.setDuration(1100);a.setStartDelay(i*120);a.setRepeatCount(ValueAnimator.INFINITE);anims.add(a);a.start();}}
 View bar(int w,int h){View v=new View(this);v.setBackground(round(line(),dp(4)));
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(w,h);lp.bottomMargin=dp(8);v.setLayoutParams(lp);return v;}
 TextView emptyMsg(String s){TextView t=new TextView(this);t.setText(s);t.setTextColor(mut());
  t.setGravity(Gravity.CENTER);t.setPadding(dp(30),dp(60),dp(30),dp(60));t.setTextSize(15);return t;}

 /* ---------- feed render ---------- */
 void render(){render(true);}
 void render(boolean animate){if(list==null)return;list.removeAllViews();
  if(posts.isEmpty()){list.addView(emptyMsg("No stories here yet."));return;}
  boolean lead=query.isEmpty()&&tab!=2;
  if(lead&&leadPostId>0&&catId==0)for(int i=1;i<posts.size();i++)
   if(posts.get(i).optInt("id")==leadPostId){JSONObject lp=posts.remove(i);posts.add(0,lp);break;}
  int start=0;
  if(lead){View v=leadView(posts.get(0));list.addView(v);if(animate)entrance(v,0);start=1;
   if(catId==0){list.addView(sectionHead("Accountability & Live"));
    list.addView(featureCardsRow());}
   list.addView(sectionHead(catId==0?"Latest News":catNameSel));}
  for(int i=start;i<posts.size();i++){View v=rowView(posts.get(i));list.addView(v);if(animate)entrance(v,i-start);
   if(adEnabled&&adEvery>0&&(i-start+1)%adEvery==0&&i<posts.size()-1)list.addView(adCard());
   View l=new View(this);l.setBackgroundColor(line());
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.leftMargin=dp(16);lp.rightMargin=dp(16);
   list.addView(l,lp);}
  if(tab==2)return; // Saved tab: bookmarks only, no feed pagination
  TextView more=chip("Load more stories",false);
  LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(-2,-2);mp.gravity=Gravity.CENTER;
  mp.topMargin=dp(18);more.setLayoutParams(mp);
  more.setOnClickListener(v->{page++;status.setText("Loading more…");load(false);});
  list.addView(more);}
 void entrance(View v,int i){v.setAlpha(0);
  // Direction varies per card: left, right, bottom, zoom — not always one way.
  switch(i%4){case 0:v.setTranslationX(-dp(38));break;
   case 1:v.setTranslationX(dp(38));break;
   case 2:v.setTranslationY(dp(30));break;
   default:v.setScaleX(0.94f);v.setScaleY(0.94f);v.setTranslationY(dp(14));break;}
  v.animate().alpha(1).translationX(0).translationY(0).scaleX(1).scaleY(1)
   .setDuration(440).setStartDelay(Math.min(i,8)*55)
   .setInterpolator(new DecelerateInterpolator()).start();}
 LinearLayout sectionHead(String s){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);
  r.setPadding(dp(16),dp(16),dp(16),dp(6));
  View barv=new View(this);barv.setBackgroundColor(RED);r.addView(barv,new LinearLayout.LayoutParams(dp(4),dp(20)));
  TextView t=new TextView(this);t.setText("  "+s);t.setTextSize(18);t.setTypeface(Typeface.SERIF,Typeface.BOLD);
  t.setTextColor(fg());r.addView(t);return r;}

 String title(JSONObject p){JSONObject t=p.optJSONObject("title");return t==null?"":t.optString("rendered");}
 String clean(String h){return Html.fromHtml(h==null?"":h,Html.FROM_HTML_MODE_LEGACY).toString().trim();}
 String imgUrl(JSONObject p,boolean big){try{
   JSONObject m=p.getJSONObject("_embedded").getJSONArray("wp:featuredmedia").getJSONObject(0);
   JSONObject sizes=m.getJSONObject("media_details").getJSONObject("sizes");
   String[] order=big?new String[]{"ledgerpress-card","medium_large","large","medium","full"}
                     :new String[]{"medium","ledgerpress-thumb","ledgerpress-card","medium_large","full"};
   for(String k:order)if(sizes.has(k)){String u=sizes.getJSONObject(k).optString("source_url");
     if(!u.isEmpty())return u;}
   return m.optString("source_url");}catch(Exception e){return "";}}
 String catOf(JSONObject p){try{JSONArray terms=p.getJSONObject("_embedded").getJSONArray("wp:term");
   for(int i=0;i<terms.length();i++){JSONArray g=terms.optJSONArray(i);
    if(g!=null&&g.length()>0)return g.getJSONObject(0).optString("name","News");}
   return "News";}catch(Exception e){return "News";}}
 String ago(String date){try{Date d=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US).parse(date);
   long m=(System.currentTimeMillis()-d.getTime())/60000;
   if(m<1)return "just now";if(m<60)return m+" min ago";
   if(m<1440)return (m/60)+" hr ago";if(m<10080)return (m/1440)+" day"+(m/1440>1?"s":"")+" ago";
   return new SimpleDateFormat("d MMM yyyy",Locale.ENGLISH).format(d);}catch(Exception e){return "";}}

 View leadView(JSONObject p){LinearLayout c=new LinearLayout(this);c.setOrientation(1);
  FrameLayout imgWrap=new FrameLayout(this);
  int leadH=Math.min(dp(420),(int)(getResources().getDisplayMetrics().widthPixels*0.68f));
  ImageView iv=thumb(imgUrl(p,true),getResources().getDisplayMetrics().widthPixels);imgWrap.addView(iv,new FrameLayout.LayoutParams(-1,leadH));
  // bottom gradient + category chip
  View grad=new View(this);GradientDrawable gd=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
   new int[]{Color.TRANSPARENT,0xAA000000});grad.setBackground(gd);
  FrameLayout.LayoutParams gp=new FrameLayout.LayoutParams(-1,dp(110),Gravity.BOTTOM);imgWrap.addView(grad,gp);
  TextView chipT=new TextView(this);chipT.setText(" "+catOf(p).toUpperCase()+" ");chipT.setTextSize(11);
  chipT.setTextColor(Color.WHITE);chipT.setTypeface(null,Typeface.BOLD);chipT.setBackground(round(RED,dp(4)));
  chipT.setPadding(dp(8),dp(4),dp(8),dp(4));
  FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.LEFT);
  cp.leftMargin=dp(16);cp.bottomMargin=dp(14);imgWrap.addView(chipT,cp);
  c.addView(imgWrap);
  TextView t=new TextView(this);t.setText(clean(title(p)));t.setTextSize(27);
  t.setTypeface(Typeface.SERIF,Typeface.BOLD);t.setTextColor(fg());t.setLineSpacing(0,1.12f);
  t.setPadding(sidePad(),dp(13),sidePad(),dp(6));c.addView(t);
  JSONObject exj=p.optJSONObject("excerpt");
  TextView e=new TextView(this);e.setText(showExcerpt?clean(exj==null?"":exj.optString("rendered")):"");
  e.setTextSize(15);e.setTextColor(mut());e.setMaxLines(3);e.setEllipsize(TextUtils.TruncateAt.END);
  e.setLineSpacing(0,1.35f);e.setPadding(sidePad(),0,sidePad(),dp(6));c.addView(e);
  LinearLayout meta=metaRow(p,"Jonobarta Desk  •  "+ago(p.optString("date")));
  meta.setPadding(sidePad(),0,sidePad(),dp(4));c.addView(meta);
  c.setBackground(ripple());c.setOnClickListener(v->openArticle(p));return c;}

 boolean isSaved(JSONObject p){return getSharedPreferences("bm",0).contains(""+p.optInt("id"));}
 // Meta line with a filled red bookmark when the story is saved, so the
 // saved state is visible in the feed as well as inside the article.
 LinearLayout metaRow(JSONObject p,String text){LinearLayout r=new LinearLayout(this);
  r.setGravity(Gravity.CENTER_VERTICAL);
  TextView meta=new TextView(this);meta.setText(text);meta.setTextSize(11.5f);
  meta.setTextColor(mut());r.addView(meta);
  if(isSaved(p)){View b=iconView("bookmark",RED,20);b.setBackground(null);
   LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(dp(20),dp(20));
   bp.leftMargin=dp(6);r.addView(b,bp);
   TextView sv=new TextView(this);sv.setText("Saved");sv.setTextSize(11.5f);
   sv.setTextColor(RED);sv.setTypeface(null,Typeface.BOLD);r.addView(sv);}
  return r;}
 View rowView(JSONObject p){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.TOP);
  r.setPadding(sidePad(),dp(13),sidePad(),dp(13));
  LinearLayout col=new LinearLayout(this);col.setOrientation(1);
  TextView k=new TextView(this);k.setText(catOf(p).toUpperCase());k.setTextSize(10.5f);
  k.setTextColor(RED);k.setTypeface(null,Typeface.BOLD);k.setLetterSpacing(0.08f);col.addView(k);
  TextView t=new TextView(this);t.setText(clean(title(p)));t.setTextSize(small()?16.5f:17.5f);
  t.setTypeface(Typeface.SERIF,Typeface.BOLD);t.setTextColor(fg());t.setLineSpacing(0,1.16f);
  t.setMaxLines(3);t.setEllipsize(TextUtils.TruncateAt.END);t.setPadding(0,dp(3),0,dp(5));col.addView(t);
  col.addView(metaRow(p,ago(p.optString("date"))));
  r.addView(col,new LinearLayout.LayoutParams(0,-2,1));
  String iu=imgUrl(p,false);
  if(!iu.isEmpty()){int tw=small()?dp(94):dp(108),th=small()?dp(82):dp(94);
   ImageView iv=thumb(iu,tw);roundCorners(iv,dp(10));
   LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(tw,th);il.leftMargin=dp(13);
   r.addView(iv,il);}
  r.setBackground(ripple());r.setOnClickListener(v->openArticle(p));return r;}

 void roundCorners(View v,int r){v.setClipToOutline(true);
  v.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View view,Outline o){
   o.setRoundRect(0,0,view.getWidth(),view.getHeight(),r);}});}

 ImageView thumb(String url,int targetW){ImageView iv=new ImageView(this);
  iv.setScaleType(ImageView.ScaleType.CENTER_CROP);iv.setBackgroundColor(line());
  if(url==null||url.isEmpty())return iv;
  Bitmap hit=mem.get(url);if(hit!=null){iv.setImageBitmap(hit);return iv;}
  iv.setTag(url);iv.setAlpha(0.25f);
  imgEx.execute(()->{try{File f=new File(getCacheDir(),"img_"+md5(url)+".jpg");
    byte[] data;
    if(f.exists()&&f.length()>0)data=readBytes(new FileInputStream(f));
    else{HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
     c.setConnectTimeout(7000);c.setReadTimeout(14000);
     c.setRequestProperty("User-Agent","JonobartaAndroid/23.0");
     if(c.getResponseCode()!=200)return;
     data=readBytes(c.getInputStream());
     try(FileOutputStream o=new FileOutputStream(f)){o.write(data);}}
    BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
    BitmapFactory.decodeByteArray(data,0,data.length,o);
    int sample=1;while(o.outWidth/(sample*2)>=Math.max(targetW,dp(112)))sample*=2;
    BitmapFactory.Options o2=new BitmapFactory.Options();o2.inSampleSize=sample;
    o2.inPreferredConfig=Bitmap.Config.RGB_565;
    Bitmap bm=BitmapFactory.decodeByteArray(data,0,data.length,o2);
    if(bm!=null){mem.put(url,bm);
     runOnUiThread(()->{if(url.equals(iv.getTag())){iv.setImageBitmap(bm);
      iv.animate().alpha(1f).setDuration(380).start();}});}
   }catch(Exception ignored){runOnUiThread(()->iv.setAlpha(1f));}});
  return iv;}

 String md5(String u){try{byte[] d=java.security.MessageDigest.getInstance("MD5")
   .digest(u.getBytes("UTF-8"));StringBuilder h=new StringBuilder();
   for(byte b:d)h.append(String.format("%02x",b));return h.toString();}
  catch(Exception e){return ""+Math.abs(u.hashCode());}}
 /* ---------- article ---------- */
 void openArticle(JSONObject p){openArticle(p,true);}
 void openArticle(JSONObject p,boolean animate){articleOpen=true;currentPost=p;
  // Ring splash for every real article open; animate=false is the
  // theme-toggle rebuild of the already-loaded story, so no splash.
  final int artSeq=animate?showArticleLoading():0;
  if(articleWrap!=null&&frame!=null)frame.removeView(articleWrap);
  FrameLayout wrap=new FrameLayout(this);wrap.setBackgroundColor(bg());
  ScrollView sv=new ScrollView(this);sv.setVerticalScrollBarEnabled(false);articleScroll=sv;
  LinearLayout a=new LinearLayout(this);a.setOrientation(1);a.setPadding(0,0,0,dp(90));a.setClipChildren(false);a.setClipToPadding(false);sv.setClipChildren(false);sv.setClipToPadding(false);sv.addView(a,new ScrollView.LayoutParams(-1,-2));
  // top bar: logo is absolutely centred (FrameLayout gravity), so the
  // back/home icons on the left can never push it right; dark/light
  // toggle stays visible on the right, same as the home masthead.
  FrameLayout bar=new FrameLayout(this);bar.setPadding(dp(6),dp(6),dp(6),dp(2));
  LinearLayout leftBar=new LinearLayout(this);leftBar.setGravity(Gravity.CENTER_VERTICAL);
  View back=iconView("back",fg(),44);back.setContentDescription("Back");
  back.setOnClickListener(v->closeArticle(wrap));leftBar.addView(back);
  View homeB=iconView("home",RED,44);homeB.setContentDescription("Go to Home");
  homeB.setOnClickListener(v->goHome());leftBar.addView(homeB);
  bar.addView(leftBar,new FrameLayout.LayoutParams(-2,-2,Gravity.LEFT|Gravity.CENTER_VERTICAL));
  ImageView brand=logoView(false,small()?118:tablet()?170:140);
  brand.setOnClickListener(v->goHome());
  FrameLayout.LayoutParams blp=new FrameLayout.LayoutParams(brand.getLayoutParams().width,
   brand.getLayoutParams().height,Gravity.CENTER);bar.addView(brand,blp);
  View dmB=iconView(dark?"sun":"moon",fg(),44);dmB.setContentDescription("Dark mode");
  dmB.setOnClickListener(v->toggleDark());
  bar.addView(dmB,new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.RIGHT|Gravity.CENTER_VERTICAL));
  a.addView(bar,new LinearLayout.LayoutParams(-1,dp(58)));
  // Clear font-size control: Aa icon + label + minus/percent/plus, applies live.
  LinearLayout fontRow=new LinearLayout(this);fontRow.setGravity(Gravity.CENTER_VERTICAL);
  fontRow.setPadding(artPad(),dp(2),artPad(),dp(6));
  fontRow.addView(iconView("font",RED,34));
  TextView fl=new TextView(this);fl.setText(" Font size");fl.setTextSize(13.5f);
  fl.setTypeface(null,Typeface.BOLD);fl.setTextColor(fg());fontRow.addView(fl);
  View spacer=new View(this);fontRow.addView(spacer,new LinearLayout.LayoutParams(0,1,1));
  TextView fMinus=chip("A −",false);fMinus.setTextSize(15);
  fMinus.setContentDescription("Make font smaller");
  fMinus.setOnClickListener(v->applyFont(-0.1f));fontRow.addView(fMinus);
  fontPct=new TextView(this);fontPct.setText(Math.round(fontScale*100)+"%");
  fontPct.setTextSize(13);fontPct.setTextColor(mut());fontPct.setGravity(Gravity.CENTER);
  fontPct.setPadding(dp(8),0,dp(8),0);fontRow.addView(fontPct);
  TextView fPlus=chip("A +",true);fPlus.setTextSize(15);
  fPlus.setContentDescription("Make font bigger");
  fPlus.setOnClickListener(v->applyFont(0.1f));
  LinearLayout.LayoutParams fpl=new LinearLayout.LayoutParams(-2,-2);fpl.leftMargin=dp(2);
  fontRow.addView(fPlus,fpl);a.addView(fontRow);
  TextView k=new TextView(this);k.setText(catOf(p).toUpperCase());k.setTextSize(11.5f);
  k.setTextColor(RED);k.setTypeface(null,Typeface.BOLD);k.setLetterSpacing(0.1f);
  k.setPadding(artPad(),dp(8),artPad(),dp(4));k.setBackground(ripple());
  k.setOnClickListener(v->{JSONArray pc=p.optJSONArray("categories");
   catId=(pc!=null&&pc.length()>0)?pc.optInt(0):0;catNameSel=catOf(p);
   query="";tab=1;cancelArticleLoading();build();loadCats();load(true);});
  a.addView(k);
  TextView t=new TextView(this);t.setText(clean(title(p)));t.setTextSize((small()?25f:29f)*fontScale);t.setIncludeFontPadding(false);
  t.setTypeface(Typeface.SERIF,Typeface.BOLD);t.setTextColor(fg());t.setLineSpacing(0,1.14f);
  t.setPadding(artPad(),0,artPad(),dp(8));a.addView(t);artTitle=t;
  JSONObject exj=p.optJSONObject("excerpt");
  String exHtml=exj==null?"":exj.optString("rendered");
  if(!clean(exHtml).isEmpty()){TextView e=new TextView(this);
   e.setText(inlineSpannable(ArticleHtml.parse(exHtml)));e.setTextSize(16.5f*fontScale);
   e.setTextColor(mut());e.setTypeface(Typeface.SERIF,Typeface.ITALIC);e.setLineSpacing(0,1.4f);
   e.setMovementMethod(LinkMovementMethod.getInstance());e.setHighlightColor(Color.TRANSPARENT);justify(e);
   e.setPadding(artPad(),0,artPad(),dp(12));a.addView(e);artEx=e;}
  TextView d=new TextView(this);d.setText(bylineText(p,0));
  d.setTextSize(12.5f);d.setTextColor(mut());d.setLineSpacing(0,1.35f);
  d.setPadding(artPad(),0,artPad(),dp(14));a.addView(d);artByline=d;
  String iu=imgUrl(p,true);
  if(!iu.isEmpty()){ImageView iv=thumb(iu,dp(400));a.addView(iv,new LinearLayout.LayoutParams(-1,Math.min(dp(380),(int)(getResources().getDisplayMetrics().widthPixels*0.64f))));
   String cap=caption(p);
   if(!cap.isEmpty()){TextView cp=new TextView(this);cp.setText(cap);cp.setTextSize(11.5f);
    cp.setTextColor(mut());cp.setPadding(artPad(),dp(7),artPad(),0);a.addView(cp);}}
  a.addView(shareBar(p));
  summaryWrap=new LinearLayout(this);summaryWrap.setOrientation(1);a.addView(summaryWrap);
  keyWrap=new LinearLayout(this);keyWrap.setOrientation(1);a.addView(keyWrap);
  artTexts.clear();
  artBodyWrap=new LinearLayout(this);artBodyWrap.setOrientation(1);
  artBodyWrap.setPadding(artPad(),dp(14),artPad(),dp(6));artBodyWrap.setClipChildren(false);artBodyWrap.setClipToPadding(false);a.addView(artBodyWrap);
  unknownWrap=new LinearLayout(this);unknownWrap.setOrientation(1);a.addView(unknownWrap);
  a.addView(shareBar(p));
  JSONObject cj=p.optJSONObject("content");
  String bodyHtml=cj==null?"":cj.optString("rendered");
  boolean hasBody=!clean(bodyHtml).isEmpty();
  if(hasBody&&p.has("ai_summary"))populateArticle(p,bodyHtml);
  else if(hasBody){populateArticle(p,bodyHtml);fetchArticle(p,artSeq,false);}
  else{TextView ph=artTextView(17.5f,fg(),null);
   ph.setText("Loading story\u2026");artBodyWrap.addView(ph);artBody=ph;
   fetchArticle(p,artSeq,true);}
  wrap.addView(sv,new FrameLayout.LayoutParams(-1,-1));
  // reading progress
  progress=new View(this);progress.setBackgroundColor(RED);
  FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(0,dp(3),Gravity.TOP);wrap.addView(progress,pp);
  sv.setOnScrollChangeListener((v,x,y,ox,oy)->{int max=a.getHeight()-sv.getHeight();
   float f=max>0?(float)y/max:0;progress.setLayoutParams(
    new FrameLayout.LayoutParams((int)(frame.getWidth()*Math.min(1,f)),dp(3),Gravity.TOP));});
  // floating action bar
  LinearLayout fab=new LinearLayout(this);fab.setGravity(Gravity.CENTER);fab.setBackground(roundStroke(card(),line(),dp(28)));
  fab.setElevation(dp(10));fab.setPadding(dp(10),dp(6),dp(10),dp(6));
  LinearLayout homeF=new LinearLayout(this);homeF.setGravity(Gravity.CENTER_VERTICAL);
  homeF.setBackground(ripple());homeF.setPadding(dp(8),dp(4),dp(8),dp(4));
  homeF.addView(iconView("home",RED,28));
  TextView homeL=new TextView(this);homeL.setText(" Home");homeL.setTextSize(15);
  homeL.setTypeface(null,Typeface.BOLD);homeL.setTextColor(fg());homeF.addView(homeL);
  homeF.setOnClickListener(v->goHome());fab.addView(homeF);
  LinearLayout share=new LinearLayout(this);share.setGravity(Gravity.CENTER_VERTICAL);
  share.setBackground(ripple());share.setPadding(dp(8),dp(4),dp(8),dp(4));
  share.addView(iconView("share",fg(),28));
  TextView shareL=new TextView(this);shareL.setText(" Share");shareL.setTextSize(15);
  shareL.setTextColor(fg());share.addView(shareL);
  share.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");
   i.putExtra(Intent.EXTRA_TEXT,clean(title(p))+"\n"+p.optString("link"));
   startActivity(Intent.createChooser(i,"Share story"));});
  fab.addView(share);
  LinearLayout save=new LinearLayout(this);save.setGravity(Gravity.CENTER_VERTICAL);
  save.setBackground(ripple());save.setPadding(dp(8),dp(4),dp(8),dp(4));
  // Saved state is unmistakable: filled red bookmark + red bold "Saved".
  // Tapping again removes it and the button returns to plain "Save".
  Runnable[] paintSave=new Runnable[1];
  paintSave[0]=()->{save.removeAllViews();boolean savedNow=isSaved(p);
   save.addView(iconView("bookmark",savedNow?RED:fg(),28));
   TextView saveL=new TextView(this);saveL.setText(savedNow?" Saved":" Save");saveL.setTextSize(15);
   saveL.setTextColor(savedNow?RED:fg());if(savedNow)saveL.setTypeface(null,Typeface.BOLD);
   save.addView(saveL);};
  paintSave[0].run();
  save.setOnClickListener(v->{boolean savedNow=isSaved(p);
   if(savedNow){getSharedPreferences("bm",0).edit().remove(""+p.optInt("id")).apply();
    Toast.makeText(this,"Removed from bookmarks",Toast.LENGTH_SHORT).show();}
   else{getSharedPreferences("bm",0).edit()
     .putString(""+p.optInt("id"),p.toString()).apply();
    Toast.makeText(this,"Saved to bookmarks",Toast.LENGTH_SHORT).show();}
   paintSave[0].run();
   save.animate().scaleX(1.25f).scaleY(1.25f).setDuration(130)
    .withEndAction(()->save.animate().scaleX(1).scaleY(1).setDuration(160).start()).start();});
  fab.addView(save);
  FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
  fp.bottomMargin=dp(22);wrap.addView(fab,fp);
  frame.addView(wrap,new FrameLayout.LayoutParams(-1,-1));articleWrap=wrap;
  if(animate){wrap.setTranslationX(frame.getWidth()>0?frame.getWidth():dp(400));
   wrap.animate().translationX(0).setDuration(330).setInterpolator(new DecelerateInterpolator()).start();}
  if(articleSplash!=null)articleSplash.bringToFront();
  if(animate&&hasBody&&p.has("ai_summary"))
   // Full article already in payload/cache: brief ring until rendered.
   wrap.postDelayed(()->hideArticleLoading(artSeq),320);
  fab.setAlpha(0);fab.setTranslationY(dp(30));
  fab.animate().alpha(1).translationY(0).setStartDelay(260).setDuration(340).start();}
 // Full article parity data: plugin /app-article (AI summary, Key
 // Points, Open Questions, byline) with graceful WP REST fallback.
 void fetchArticle(JSONObject p,final int artSeq,boolean needBody){
  int pid=p.optInt("id",0);
  if(pid<=0){if(needBody)populateArticle(p,"");hideArticleLoading(artSeq);return;}
  ex.execute(()->{JSONObject full=null;
   try{full=new JSONObject(fetchOnce(
    "https://jonobarta.com/wp-json/ledgerpress/v1/app-article?id="+pid));}
   catch(Exception e1){
    try{full=new JSONObject(fetch(API+"posts/"+pid
     +"?_fields=id,date,modified,link,title,excerpt,content,featured_media,categories",
     "post_"+pid));
     List<JSONObject> one=new ArrayList<>();one.add(full);enrich(one);}
    catch(Exception e2){full=null;}}
   final JSONObject f=full;
   runOnUiThread(()->{if(artSeq!=0&&artSeq!=articleLoadSeq)return;
    if(f!=null){
     String[] keys={"content","excerpt","date","modified","link","ai_summary",
      "key_points","open_questions","byline_name","byline_role","reading_time",
      "categories","_embedded","featured_media"};
     for(String key:keys)if(f.has(key))try{p.put(key,f.get(key));}catch(Exception ignored){}
     JSONObject cj=p.optJSONObject("content");
     populateArticle(p,cj==null?"":cj.optString("rendered"));
    }else if(needBody){
     artBodyWrap.removeAllViews();
     TextView err=artTextView(16f,mut(),null);
     err.setText("Could not load the full story. Go back and try again, or open it on jonobarta.com.");
     artBodyWrap.addView(err);populateUnknown(p);
    }
    hideArticleLoading(artSeq);});});}

 /* ---------- article parity + rich HTML rendering (v21) ----------
  * Mirrors jonobarta.com single post: kicker, headline, standfirst,
  * byline/date/reading time, hero+caption, share bar, AI Summary,
  * Key Points, formatted body, What-we-don't-know box, share again.
  * (No tags, no related stories — Mehedi's correction.) */
 String bylineText(JSONObject p,int words){
  String name=p.optString("byline_name","").trim();
  String role=p.optString("byline_role","").trim();
  StringBuilder b=new StringBuilder();
  b.append(name.isEmpty()?"Jonobarta Desk":"By "+name);
  if(!role.isEmpty())b.append("  \u2022  ").append(role);
  String date=p.optString("date");
  try{Date dt=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US).parse(date);
   b.append("\n").append(new SimpleDateFormat("d MMMM yyyy, h:mm a",Locale.ENGLISH).format(dt));
  }catch(Exception ignored){}
  String ag=ago(date);if(!ag.isEmpty())b.append("  \u2022  ").append(ag);
  int rt=p.optInt("reading_time",0);
  if(rt<=0&&words>0)rt=Math.max(1,(int)Math.round(words/200.0));
  if(rt>0)b.append("  \u2022  ").append(rt).append(" min read");
  return b.toString();}
 // v25 reading fix: justified text without rivers/gaps or side clipping
 // on any phone width. Full hyphenation + balanced line breaking lets
 // Android fit words evenly instead of stretching spaces; a hair of
 // negative letter-spacing and no font-padding overhang keep glyphs
 // inside the column. Width is always the full article column.
 void justify(TextView t){
  t.setGravity(Gravity.START|Gravity.TOP);
  t.setIncludeFontPadding(false);
  t.setLetterSpacing(-0.01f);
  if(Build.VERSION.SDK_INT>=23){
   t.setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED);
   t.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_FULL);}
  if(Build.VERSION.SDK_INT>=26)
   t.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD);}
 TextView artTextView(float base,int color,Typeface tf){
  TextView t=new TextView(this);t.setTextSize(base*fontScale);t.setTextColor(color);
  if(tf!=null)t.setTypeface(tf);t.setTag(base);artTexts.add(t);
  t.setMovementMethod(LinkMovementMethod.getInstance());
  t.setHighlightColor(Color.TRANSPARENT);t.setTextIsSelectable(true);
  justify(t);
  t.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
  return t;}
 // v23: icon-only share buttons (44dp circles, drawn brand glyphs).
 // The old text chips wrapped/broke mid-word on narrow phones
 // ("WhatsApp", "Copy link" splitting across lines).
 LinearLayout shareBar(JSONObject p){
  LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
  row.setPadding(artPad(),dp(12),artPad(),dp(4));
  String link=p.optString("link"),ttl=clean(title(p));
  Object[][] btns={{"wa","Share on WhatsApp",0xFF1FA855},
   {"fb","Share on Facebook",0xFF1877F2},{"x","Share on X",fg()},
   {"copy","Copy link",fg()},{"more","More share options",fg()}};
  for(Object[] bn:btns){final String kind=(String)bn[0];
   FrameLayout b=new FrameLayout(this);
   b.setBackground(roundStroke(soft(),line(),dp(22)));
   if(Build.VERSION.SDK_INT>=23)b.setForeground(ripple());
   b.setContentDescription((String)bn[1]);b.setFocusable(true);
   if(Build.VERSION.SDK_INT>=26)b.setTooltipText((String)bn[1]);
   View ic=iconView(kind,(Integer)bn[2],40);ic.setBackground(null);
   b.addView(ic,new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER));
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(44),dp(44));
   lp.rightMargin=dp(10);
   b.setOnClickListener(v->shareAction(kind,ttl,link));
   row.addView(b,lp);}
  return row;}
 void shareAction(String kind,String ttl,String link){
  try{
   switch(kind){
    case "wa":{Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");
     i.setPackage("com.whatsapp");i.putExtra(Intent.EXTRA_TEXT,ttl+"\n"+link);
     try{startActivity(i);}catch(Exception e){
      openUrl("https://wa.me/?text="+enc(ttl+" "+link));}break;}
    case "fb":openUrl("https://www.facebook.com/sharer/sharer.php?u="+enc(link));break;
    case "x":openUrl("https://twitter.com/intent/tweet?url="+enc(link)+"&text="+enc(ttl));break;
    case "copy":{android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
     cm.setPrimaryClip(ClipData.newPlainText("Jonobarta link",link));
     Toast.makeText(this,"Link copied",Toast.LENGTH_SHORT).show();break;}
    default:{Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");
     i.putExtra(Intent.EXTRA_TEXT,ttl+"\n"+link);
     startActivity(Intent.createChooser(i,"Share story"));break;}
   }}catch(Exception ignored){}}
 LinearLayout infoBox(String head,java.util.List<String> items,boolean numbered){
  LinearLayout box=new LinearLayout(this);box.setOrientation(1);
  box.setBackground(roundStroke(dark?0xFF1C1C1C:0xFFF9F6EF,line(),dp(12)));
  box.setPadding(dp(16),dp(13),dp(16),dp(13));
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
  lp.leftMargin=artPad();lp.rightMargin=artPad();lp.topMargin=dp(12);lp.bottomMargin=dp(2);
  box.setLayoutParams(lp);
  TextView h=new TextView(this);h.setText(head);h.setTextSize(13);
  h.setTypeface(null,Typeface.BOLD);h.setTextColor(RED);h.setLetterSpacing(0.08f);
  h.setPadding(0,0,0,dp(8));box.addView(h);
  for(int i=0;i<items.size();i++){
   TextView t=artTextView(15.5f,fg(),null);
   t.setText((numbered?(i+1)+".  ":"\u2022  ")+items.get(i));
   t.setLineSpacing(0,1.4f);t.setPadding(0,dp(2),0,dp(2));box.addView(t);}
  return box;}
 void populateArticle(JSONObject p,String bodyHtml){
  ArticleHtml.Node root=ArticleHtml.parse(bodyHtml==null?"":bodyHtml);
  java.util.List<String> kp=new ArrayList<>();
  JSONArray kpj=p.optJSONArray("key_points");
  if(kpj!=null)for(int i=0;i<kpj.length();i++)
   if(!kpj.optString(i).trim().isEmpty())kp.add(kpj.optString(i).trim());
  java.util.List<String> kpBody=ArticleHtml.extractKeyPoints(root);
  if(kp.isEmpty())kp=kpBody.size()>5?kpBody.subList(0,5):kpBody;
  String plain=root.plainText();
  int words=plain.isEmpty()?0:plain.split("\\s+").length;
  if(artByline!=null)artByline.setText(bylineText(p,words));
  // AI Summary (meta, else first two sentences — theme parity)
  String sum=p.optString("ai_summary","").trim();
  if(sum.isEmpty()&&!plain.isEmpty()){
   String[] sent=plain.split("(?<=[.!?])\\s+");
   sum=sent[0]+(sent.length>1?" "+sent[1]:"");}
  if(summaryWrap!=null){summaryWrap.removeAllViews();
   if(!sum.isEmpty()){java.util.List<String> one=new ArrayList<>();one.add(sum);
    summaryWrap.addView(infoBox("\u2726  AI SUMMARY",one,false));}}
  // Key Points box (site shows it when at least 2 points). Plugin 2.3
  // already mirrors the theme incl. this fallback; repeat it app-side
  // so the box still appears if the endpoint is older/returns empty:
  // first 3 summary sentences, shown only when at least 2.
  if(kp.isEmpty()&&!sum.isEmpty()){
   java.util.List<String> fromSum=new ArrayList<>();
   for(String sent:sum.split("(?<=[.!?])\\s+"))
    if(!sent.trim().isEmpty()&&fromSum.size()<3)fromSum.add(sent.trim());
   if(fromSum.size()>=2)kp=fromSum;}
  if(keyWrap!=null){keyWrap.removeAllViews();
   if(kp.size()>=2)keyWrap.addView(infoBox("KEY POINTS",kp,false));}
  // Rich body
  if(artBodyWrap!=null){artBodyWrap.removeAllViews();artTexts.clear();
   renderBlocks(root,artBodyWrap,false);
   if(artBodyWrap.getChildCount()==0){
    TextView ph=artTextView(16f,mut(),null);
    ph.setText("Loading story\u2026");artBodyWrap.addView(ph);}}
  populateUnknown(p);}
 void populateUnknown(JSONObject p){
  if(unknownWrap==null)return;unknownWrap.removeAllViews();
  java.util.List<String> qs=new ArrayList<>();
  JSONArray qj=p.optJSONArray("open_questions");
  if(qj!=null)for(int i=0;i<qj.length();i++)
   if(!qj.optString(i).trim().isEmpty())qs.add(qj.optString(i).trim());
  if(qs.isEmpty()){ // site always invites evidence with these defaults
   qs.add("What exactly happened, and who was there to see it?");
   qs.add("Who is responsible, and what have they said so far?");
   qs.add("What happens next, and when will we know more?");}
  unknownWrap.addView(infoBox("WHAT WE DON\u2019T KNOW YET",qs,true));}
 boolean isBlockTag(String tag){
  return tag.matches("p|h[1-6]|ul|ol|li|blockquote|figure|figcaption|table|thead|tbody|tr|hr|pre|div|section|article|main|aside|header|footer|img|iframe|video|details|summary");}
 void renderBlocks(ArticleHtml.Node node,LinearLayout out,boolean inQuote){
  java.util.List<ArticleHtml.Node> inline=new ArrayList<>();
  for(ArticleHtml.Node c:node.children){
   if(c.isText()||!isBlockTag(c.tag)){inline.add(c);continue;}
   flushInline(inline,out,inQuote);inline.clear();
   renderBlock(c,out,inQuote);}
  flushInline(inline,out,inQuote);}
 void flushInline(java.util.List<ArticleHtml.Node> inline,LinearLayout out,boolean inQuote){
  if(inline.isEmpty())return;
  ArticleHtml.Node wrap=new ArticleHtml.Node();wrap.tag="span";wrap.children.addAll(inline);
  if(wrap.plainText().isEmpty()&&findImg(wrap)==null)return;
  addPara(wrap,out,inQuote);}
 ArticleHtml.Node findImg(ArticleHtml.Node n){
  if(n.tag.equals("img"))return n;
  for(ArticleHtml.Node c:n.children){ArticleHtml.Node f=findImg(c);if(f!=null)return f;}
  return null;}
 void addPara(ArticleHtml.Node n,LinearLayout out,boolean inQuote){
  ArticleHtml.Node img=findImg(n);
  if(img!=null&&n.plainText().isEmpty()){addImage(img,out,null);return;}
  TextView t=artTextView(bodySize(),fg(),inQuote?Typeface.create(Typeface.SERIF,Typeface.ITALIC):null);
  t.setText(inlineSpannable(n));t.setLineSpacing(0,1.55f);
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
  lp.topMargin=dp(5);lp.bottomMargin=dp(5);t.setLayoutParams(lp);out.addView(t);}
 void renderBlock(ArticleHtml.Node n,LinearLayout out,boolean inQuote){
  String tag=n.tag;
  if(tag.matches("h[1-6]")){
   float size=tag.equals("h1")||tag.equals("h2")?24f:tag.equals("h3")?21f:tag.equals("h4")?19f:17.5f;
   TextView t=artTextView(size,fg(),Typeface.create(Typeface.SERIF,Typeface.BOLD));
   t.setText(inlineSpannable(n));t.setLineSpacing(0,1.2f);if(Build.VERSION.SDK_INT>=26)t.setJustificationMode(Layout.JUSTIFICATION_MODE_NONE);
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
   lp.topMargin=dp(16);lp.bottomMargin=dp(6);t.setLayoutParams(lp);out.addView(t);return;}
  switch(tag){
   case "p":addPara(n,out,inQuote);return;
   case "hr":{View v=new View(this);v.setBackgroundColor(line());
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));
    lp.topMargin=dp(14);lp.bottomMargin=dp(14);v.setLayoutParams(lp);out.addView(v);return;}
   case "ul":case "ol":renderList(n,out,tag.equals("ol"),0);return;
   case "blockquote":{
    LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.TOP);
    View bar=new View(this);bar.setBackgroundColor(RED);
    row.addView(bar,new LinearLayout.LayoutParams(dp(4),-1));
    LinearLayout col=new LinearLayout(this);col.setOrientation(1);
    col.setPadding(dp(14),dp(2),0,dp(2));
    renderBlocks(n,col,true);
    row.addView(col,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
    lp.topMargin=dp(10);lp.bottomMargin=dp(10);row.setLayoutParams(lp);
    out.addView(row);return;}
   case "figure":{
    ArticleHtml.Node img=findImg(n);String cap=null;
    for(ArticleHtml.Node c:n.children)
     if(c.tag.equals("figcaption"))cap=c.plainText();
    if(img!=null)addImage(img,out,cap);
    else if(cap!=null&&!cap.isEmpty()){
     TextView t=artTextView(13f,mut(),null);t.setText(cap);out.addView(t);}
    return;}
   case "img":addImage(n,out,null);return;
   case "figcaption":{
    TextView t=artTextView(13f,mut(),null);t.setText(inlineSpannable(n));
    t.setPadding(0,dp(6),0,dp(8));out.addView(t);return;}
   case "table":renderTable(n,out);return;
   case "pre":{
    TextView t=artTextView(14f,fg(),Typeface.MONOSPACE);
    t.setText(n.plainText());t.setBackground(round(soft(),dp(8)));
    t.setPadding(dp(12),dp(10),dp(12),dp(10));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
    lp.topMargin=dp(8);lp.bottomMargin=dp(8);t.setLayoutParams(lp);out.addView(t);return;}
   case "iframe":case "video":{
    String src=n.attr("src");
    if(!src.isEmpty()){TextView t=artTextView(15f,RED,null);
     t.setText("\u25B6  Watch / open embedded content");
     t.setOnClickListener(v->openUrl(src));out.addView(t);}return;}
   default:renderBlocks(n,out,inQuote);return;
  }}
 void renderList(ArticleHtml.Node n,LinearLayout out,boolean ordered,int depth){
  int idx=1;
  for(ArticleHtml.Node li:n.children){
   if(!li.tag.equals("li"))continue;
   java.util.List<ArticleHtml.Node> inline=new ArrayList<>();
   java.util.List<ArticleHtml.Node> nested=new ArrayList<>();
   for(ArticleHtml.Node c:li.children)
    if(c.tag.equals("ul")||c.tag.equals("ol"))nested.add(c);else inline.add(c);
   ArticleHtml.Node wrap=new ArticleHtml.Node();wrap.tag="span";wrap.children.addAll(inline);
   LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.TOP);
   row.setPadding(dp(6+depth*18),dp(3),0,dp(3));
   TextView bullet=new TextView(this);
   bullet.setText(ordered?(idx++)+".":"\u2022");bullet.setTextSize(bodySize()*fontScale);
   bullet.setTextColor(RED);bullet.setTypeface(null,Typeface.BOLD);
   bullet.setTag(bodySize());artTexts.add(bullet);
   row.addView(bullet,new LinearLayout.LayoutParams(dp(26),-2));
   TextView t=artTextView(bodySize(),fg(),null);
   t.setText(inlineSpannable(wrap));t.setLineSpacing(0,1.45f);
   row.addView(t,new LinearLayout.LayoutParams(0,-2,1));
   out.addView(row);
   for(ArticleHtml.Node sub:nested)
    renderList(sub,out,sub.tag.equals("ol"),depth+1);}}
 void renderTable(ArticleHtml.Node n,LinearLayout out){
  java.util.List<ArticleHtml.Node> rows=new ArrayList<>();
  collectRows(n,rows);
  for(ArticleHtml.Node tr:rows){
   LinearLayout row=new LinearLayout(this);
   row.setBackground(roundStroke(card(),line(),dp(6)));
   for(ArticleHtml.Node cell:tr.children){
    if(!cell.tag.equals("td")&&!cell.tag.equals("th"))continue;
    boolean head=cell.tag.equals("th");
    TextView t=artTextView(14.5f,fg(),head?Typeface.DEFAULT_BOLD:null);
    t.setText(inlineSpannable(cell));t.setLineSpacing(0,1.35f);
    t.setPadding(dp(9),dp(7),dp(9),dp(7));
    if(head)t.setBackgroundColor(soft());
    row.addView(t,new LinearLayout.LayoutParams(0,-2,1));}
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
   lp.topMargin=dp(3);lp.bottomMargin=dp(3);row.setLayoutParams(lp);out.addView(row);}}
 void collectRows(ArticleHtml.Node n,java.util.List<ArticleHtml.Node> rows){
  if(n.tag.equals("tr")){rows.add(n);return;}
  for(ArticleHtml.Node c:n.children)collectRows(c,rows);}
 void addImage(ArticleHtml.Node img,LinearLayout out,String cap){
  String src=img.attr("src");
  if(src.isEmpty())src=img.attr("data-src");
  if(src.isEmpty())return;
  if(src.startsWith("//"))src="https:"+src;
  ImageView iv=thumb(src,dp(400));roundCorners(iv,dp(10));
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,
   Math.min(dp(360),(int)(getResources().getDisplayMetrics().widthPixels*0.6f)));
  lp.topMargin=dp(10);lp.bottomMargin=dp(4);out.addView(iv,lp);
  String c=(cap!=null&&!cap.isEmpty())?cap:img.attr("alt");
  if(c!=null&&!c.trim().isEmpty()){
   TextView t=artTextView(12.5f,mut(),null);t.setText(c.trim());
   t.setPadding(0,dp(2),0,dp(8));out.addView(t);}}
 CharSequence inlineSpannable(ArticleHtml.Node n){
  SpannableStringBuilder b=new SpannableStringBuilder();
  appendInline(n,b,false,false,null);
  // trim edges
  while(b.length()>0&&Character.isWhitespace(b.charAt(0)))b.delete(0,1);
  while(b.length()>0&&Character.isWhitespace(b.charAt(b.length()-1)))
   b.delete(b.length()-1,b.length());
  return b;}
 void appendInline(ArticleHtml.Node n,SpannableStringBuilder b,
                   boolean bold,boolean italic,String href){
  if(n.isText()){
   String t=n.text.replaceAll("\\s+"," ");
   if(t.isEmpty())return;
   if(b.length()>0&&Character.isWhitespace(b.charAt(b.length()-1))
      &&t.startsWith(" "))t=t.substring(1);
   int start=b.length();b.append(t);
   applyInlineSpans(b,start,b.length(),bold,italic,href);return;}
  String tag=n.tag;
  if(tag.equals("br")){b.append("\n");return;}
  if(tag.equals("img"))return; // handled as block image
  boolean nb=bold||tag.equals("strong")||tag.equals("b")||tag.matches("h[1-6]");
  boolean ni=italic||tag.equals("em")||tag.equals("i");
  String nh=tag.equals("a")&&!n.attr("href").isEmpty()?n.attr("href"):href;
  int start=b.length();
  for(ArticleHtml.Node c:n.children)appendInline(c,b,nb,ni,nh);
  if(tag.equals("code")&&b.length()>start)
   b.setSpan(new TypefaceSpan("monospace"),start,b.length(),
    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
  if((tag.equals("u"))&&b.length()>start)
   b.setSpan(new UnderlineSpan(),start,b.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
  if((tag.equals("s")||tag.equals("del")||tag.equals("strike"))&&b.length()>start)
   b.setSpan(new StrikethroughSpan(),start,b.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
 void applyInlineSpans(SpannableStringBuilder b,int start,int end,
                       boolean bold,boolean italic,String href){
  if(end<=start)return;
  if(bold&&italic)b.setSpan(new StyleSpan(Typeface.BOLD_ITALIC),start,end,
   Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
  else if(bold)b.setSpan(new StyleSpan(Typeface.BOLD),start,end,
   Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
  else if(italic)b.setSpan(new StyleSpan(Typeface.ITALIC),start,end,
   Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
  if(href!=null&&!href.isEmpty()){
   final String url=href;
   b.setSpan(new ClickableSpan(){
    public void onClick(View v){
     if(url.contains("jonobarta.com"))openPostByUrl(url);else openUrl(url);}
    public void updateDrawState(TextPaint ds){
     ds.setColor(RED);ds.setUnderlineText(true);}},
    start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}}
 String caption(JSONObject p){try{JSONObject m=p.getJSONObject("_embedded")
   .getJSONArray("wp:featuredmedia").getJSONObject(0);
   JSONObject c=m.optJSONObject("caption");String s=clean(c==null?"":c.optString("rendered"));
   return s.length()>220?s.substring(0,220)+"…":s;}catch(Exception e){return "";}}
 void applyFont(float d){fontScale=Math.max(0.85f,Math.min(1.45f,fontScale+d));saveFont();
  if(fontPct!=null)fontPct.setText(Math.round(fontScale*100)+"%");
  if(artTitle!=null)artTitle.setTextSize((small()?25f:29f)*fontScale);
  if(artEx!=null)artEx.setTextSize(16.5f*fontScale);
  for(TextView tv:artTexts){Object tag=tv.getTag();
   if(tag instanceof Float)tv.setTextSize(((Float)tag)*fontScale);}
  if(artBodyWrap!=null){artBodyWrap.animate().alpha(0.55f).setDuration(90)
   .withEndAction(()->artBodyWrap.animate().alpha(1f).setDuration(160).start()).start();}
  Toast.makeText(this,"Font size "+Math.round(fontScale*100)+"%",Toast.LENGTH_SHORT).show();}
 void saveFont(){getSharedPreferences("p",0).edit().putFloat("font",fontScale).apply();}
 void closeArticle(View wrap){cancelArticleLoading();
  showNavLoadingBrief(tab==2?"Loading saved stories\u2026":"Loading latest news\u2026");
  articleOpen=false;currentPost=null;articleScroll=null;
  // Refresh the list behind so bookmark colour/Saved list is current,
  // keeping the reader's scroll position in the feed.
  int fsy=feedScroll!=null?feedScroll.getScrollY():0;
  if(tab==2)showBookmarks(false);else if(list!=null)render(false);
  // v16: stories may have landed while reading — refresh behind/after.
  if(tab!=2&&catId==0&&query.isEmpty()
     &&(refreshOnArticleClose||System.currentTimeMillis()-lastFeedAt>30000)){
   refreshOnArticleClose=false;load(true,true);}
  if(feedScroll!=null)feedScroll.post(()->feedScroll.scrollTo(0,fsy));
  if(articleWrap==wrap)articleWrap=null;
  wrap.animate().translationX(frame.getWidth()).setDuration(280)
   .setInterpolator(new AccelerateInterpolator())
   .withEndAction(()->frame.removeView(wrap)).start();}

 void showBookmarks(){showBookmarks(false);}
 void showBookmarks(boolean ring){loadSeq++;setLoading(false);
  final int ringSeq=ring?showNavLoading("Loading saved stories\u2026"):0;
  Map<String,?> all=getSharedPreferences("bm",0).getAll();posts.clear();
  for(Object v:all.values())try{posts.add(new JSONObject(v.toString()));}catch(Exception ignored){}
  Collections.sort(posts,(x,y)->y.optString("date").compareTo(x.optString("date")));
  status.setText("Saved stories  •  "+posts.size());
  if(posts.isEmpty()){list.removeAllViews();
   list.addView(emptyMsg("No saved stories yet.\nTap Save inside any story."));}
  else render();
  hideNavLoading(ringSeq);}

 // Theme toggle that preserves where the reader is: feed status/ticker,
 // and inside an article the same story at the same scroll position.
 // Point the launcher alias at the splash theme matching the saved
 // light/dark choice, so even the system starting window (drawn before
 // any code runs) opens bright by default and dark only if chosen.
 // Mark only; the actual alias flip happens in onStop. Flipping the
 // launcher activity-alias while the app is running kills/restarts the
 // process on some OEM builds (the v12 "dark/light switch closes the app"
 // bug), so it must never happen mid-session.
 void syncSplashAlias(){aliasDirty=true;}
 void applySplashAlias(){if(!aliasDirty)return;aliasDirty=false;
  try{PackageManager pm=getPackageManager();
  ComponentName light=new ComponentName(this,"com.jonobarta.app.SplashLight");
  ComponentName darkA=new ComponentName(this,"com.jonobarta.app.SplashDark");
  ComponentName want=dark?darkA:light,other=dark?light:darkA;
  if(pm.getComponentEnabledSetting(want)!=PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
   pm.setComponentEnabledSetting(want,PackageManager.COMPONENT_ENABLED_STATE_ENABLED,PackageManager.DONT_KILL_APP);
  if(pm.getComponentEnabledSetting(other)!=PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
   pm.setComponentEnabledSetting(other,PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP);
  }catch(Exception ignored){}}
 void toggleDark(){long now=SystemClock.elapsedRealtime();
  if(now-lastToggleAt<350)return;lastToggleAt=now;
  boolean inArticle=articleOpen&&currentPost!=null;
  String inFeature=featureWrap!=null?featureKind:null;
  int sy=inArticle&&articleScroll!=null?articleScroll.getScrollY():0;
  String tick=ticker!=null?ticker.getText().toString():"";
  String stat=status!=null?status.getText().toString():"";
  dark=!dark;getSharedPreferences("p",0).edit().putBoolean("dark",dark).putBoolean("darkSet",true).apply();syncSplashAlias();
  build();render(false);renderCatTabs();
  if(ticker!=null&&!tick.isEmpty()){ticker.setText(tick);ticker.setSelected(true);}
  if(status!=null&&!stat.isEmpty())status.setText(stat);
  if(inFeature!=null)openFeature(inFeature,false);
  else if(inArticle){openArticle(currentPost,false);
   if(articleScroll!=null)articleScroll.post(()->articleScroll.scrollTo(0,sy));}}

 /* ---------- native feature screens (v23) ----------
  * Promise Clock, Rumor Check, Dhaka Live (traffic + load shedding)
  * and Price Truth as native screens (no WebView), fed by the plugin
  * /app-features payload with fallback to the theme's existing public
  * /prices /rumors /live endpoints until plugin 2.3.0 is installed
  * (Promise Clock data needs the plugin). Ring while a section loads;
  * opening the drawer itself stays ring-free. Back returns to feed. */
 static final String[][] FEATURES={
  {"promise","Promise Clock","Deadlines tracked \u2014 kept or broken?","clock"},
  {"rumor","Rumor Check","Viral claims checked, with evidence","shield"},
  {"live","Dhaka Live","Traffic & load shedding \u2014 last 3 hours","pin"},
  {"price","Price Truth","Official rate vs market price","tag"}};
 String[] featureMeta(String kind){
  for(String[] f:FEATURES)if(f[0].equals(kind))return f;return FEATURES[0];}
 void addDrawerFeature(LinearLayout col,String[] f){
  LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
  row.setBackground(ripple());row.setPadding(dp(2),dp(8),dp(2),dp(8));
  row.addView(iconView(f[3],RED,30));
  TextView t=new TextView(this);t.setText("  "+f[1]);t.setTextSize(16.5f);
  t.setTextColor(f[0].equals(featureKind)?RED:fg());row.addView(t);
  row.setContentDescription(f[1]);
  row.setOnClickListener(v->openFeature(f[0]));
  col.addView(row);
  View l=new View(this);l.setBackgroundColor(line());
  col.addView(l,new LinearLayout.LayoutParams(-1,dp(1)));}
 View featureCardsRow(){
  HorizontalScrollView hs=new HorizontalScrollView(this);
  hs.setHorizontalScrollBarEnabled(false);
  LinearLayout row=new LinearLayout(this);
  row.setPadding(dp(16),dp(4),dp(6),dp(8));
  for(String[] f:FEATURES){
   LinearLayout c=new LinearLayout(this);c.setOrientation(1);
   c.setBackground(roundStroke(card(),line(),dp(14)));
   if(Build.VERSION.SDK_INT>=23)c.setForeground(ripple());
   c.setPadding(dp(14),dp(13),dp(14),dp(12));
   c.setContentDescription(f[1]);
   FrameLayout ic=new FrameLayout(this);
   ic.setBackground(round(dark?0xFF2A0E0E:0xFFFDECEC,dp(20)));
   View iv=iconView(f[3],RED,36);iv.setBackground(null);
   ic.addView(iv,new FrameLayout.LayoutParams(dp(36),dp(36),Gravity.CENTER));
   c.addView(ic,new LinearLayout.LayoutParams(dp(40),dp(40)));
   TextView t=new TextView(this);t.setText(f[1]);t.setTextSize(15.5f);
   t.setTypeface(Typeface.SERIF,Typeface.BOLD);t.setTextColor(fg());
   t.setPadding(0,dp(9),0,dp(3));c.addView(t);
   TextView sub=new TextView(this);sub.setText(f[2]);sub.setTextSize(11.5f);
   sub.setTextColor(mut());sub.setLineSpacing(0,1.3f);
   sub.setMaxLines(2);sub.setEllipsize(TextUtils.TruncateAt.END);c.addView(sub);
   TextView open=new TextView(this);open.setText("Open \u2192");open.setTextSize(12);
   open.setTypeface(null,Typeface.BOLD);open.setTextColor(RED);
   open.setPadding(0,dp(8),0,0);c.addView(open);
   final String kind=f[0];
   c.setOnClickListener(v->openFeature(kind));
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(152),-2);
   lp.rightMargin=dp(10);row.addView(c,lp);}
  hs.addView(row);return hs;}
 void openFeature(String kind){openFeature(kind,true);}
 void openFeature(String kind,boolean ring){
  if(drawer!=null)toggleDrawer(false);
  if(featureWrap!=null&&frame!=null)frame.removeView(featureWrap);
  featureKind=kind;final int seq=++featureSeq;
  String[] meta=featureMeta(kind);
  final int ringSeq=ring?showNavLoading("Loading "+meta[1]+"\u2026"):0;
  FrameLayout wrap=new FrameLayout(this);wrap.setBackgroundColor(bg());
  ScrollView sv=new ScrollView(this);sv.setVerticalScrollBarEnabled(false);
  LinearLayout a=new LinearLayout(this);a.setOrientation(1);
  a.setPadding(0,0,0,dp(40));sv.addView(a);
  FrameLayout bar=new FrameLayout(this);bar.setPadding(dp(6),dp(6),dp(6),dp(2));
  LinearLayout leftBar=new LinearLayout(this);leftBar.setGravity(Gravity.CENTER_VERTICAL);
  View back=iconView("back",fg(),44);back.setContentDescription("Back");
  back.setOnClickListener(v->closeFeature());leftBar.addView(back);
  View homeB=iconView("home",RED,44);homeB.setContentDescription("Go to Home");
  homeB.setOnClickListener(v->goHome());leftBar.addView(homeB);
  bar.addView(leftBar,new FrameLayout.LayoutParams(-2,-2,Gravity.LEFT|Gravity.CENTER_VERTICAL));
  ImageView brand=logoView(false,small()?118:tablet()?170:140);
  brand.setOnClickListener(v->goHome());
  bar.addView(brand,new FrameLayout.LayoutParams(brand.getLayoutParams().width,
   brand.getLayoutParams().height,Gravity.CENTER));
  View dmB=iconView(dark?"sun":"moon",fg(),44);dmB.setContentDescription("Dark mode");
  dmB.setOnClickListener(v->toggleDark());
  bar.addView(dmB,new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.RIGHT|Gravity.CENTER_VERTICAL));
  a.addView(bar,new LinearLayout.LayoutParams(-1,dp(58)));
  LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);
  head.setPadding(sidePad(),dp(10),sidePad(),dp(12));
  FrameLayout ic=new FrameLayout(this);
  ic.setBackground(round(dark?0xFF2A0E0E:0xFFFDECEC,dp(23)));
  View iv=iconView(meta[3],RED,40);iv.setBackground(null);
  ic.addView(iv,new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER));
  head.addView(ic,new LinearLayout.LayoutParams(dp(46),dp(46)));
  LinearLayout titles=new LinearLayout(this);titles.setOrientation(1);
  TextView ht=new TextView(this);ht.setText(meta[1]);ht.setTextSize(24);
  ht.setTypeface(Typeface.SERIF,Typeface.BOLD);ht.setTextColor(fg());titles.addView(ht);
  TextView hs2=new TextView(this);hs2.setText(meta[2]);hs2.setTextSize(13);
  hs2.setTextColor(mut());hs2.setLineSpacing(0,1.3f);titles.addView(hs2);
  LinearLayout.LayoutParams tlp=new LinearLayout.LayoutParams(0,-2,1);
  tlp.leftMargin=dp(12);head.addView(titles,tlp);
  LinearLayout content=new LinearLayout(this);content.setOrientation(1);
  content.setPadding(sidePad(),dp(14),sidePad(),0);
  TextView refresh=chip("Refresh",false);refresh.setTextSize(12.5f);
  refresh.setPadding(dp(13),dp(7),dp(13),dp(7));
  refresh.setContentDescription("Refresh "+meta[1]);
  refresh.setOnClickListener(v->{
   int rs=showNavLoading("Loading "+meta[1]+"\u2026");
   loadFeatures(kind,seq,content,rs,true);});
  head.addView(refresh);
  a.addView(head);
  View rule=new View(this);rule.setBackgroundColor(RED);
  LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(-1,dp(2));
  rlp.leftMargin=sidePad();rlp.rightMargin=sidePad();a.addView(rule,rlp);
  a.addView(content);
  wrap.addView(sv,new FrameLayout.LayoutParams(-1,-1));
  frame.addView(wrap,new FrameLayout.LayoutParams(-1,-1));featureWrap=wrap;
  if(ring){wrap.setTranslationX(frame.getWidth()>0?frame.getWidth():dp(400));
   wrap.animate().translationX(0).setDuration(330)
    .setInterpolator(new DecelerateInterpolator()).start();}
  if(navSplash!=null)navSplash.bringToFront();
  loadFeatures(kind,seq,content,ringSeq,false);}
 void closeFeature(){featureSeq++;cancelNavLoading();
  if(featureWrap==null){featureKind=null;return;}
  final View w=featureWrap;featureWrap=null;featureKind=null;
  w.animate().translationX(frame.getWidth()).setDuration(260)
   .setInterpolator(new AccelerateInterpolator())
   .withEndAction(()->{if(w.getParent()!=null)
    ((ViewGroup)w.getParent()).removeView(w);}).start();}
 void loadFeatures(String kind,int seq,LinearLayout content,int ringSeq,boolean force){
  if(!force&&featuresCache!=null
     &&(ringSeq==0||System.currentTimeMillis()-featuresAt<60000)){
   renderFeature(kind,featuresCache,content);hideNavLoading(ringSeq);return;}
  content.removeAllViews();content.addView(emptyMsg("Loading\u2026"));
  ex.execute(()->{JSONObject data=fetchFeatures();
   runOnUiThread(()->{if(seq!=featureSeq||featureWrap==null)return;
    if(data!=null){featuresCache=data;featuresAt=System.currentTimeMillis();
     renderFeature(kind,data,content);}
    else{content.removeAllViews();
     content.addView(featEmpty("Could not load "+featureMeta(kind)[1]
      +".\nCheck your connection and tap Refresh."));}
    hideNavLoading(ringSeq);});});}
 JSONObject fetchFeatures(){
  try{JSONObject d=new JSONObject(fetchOnce(
    "https://jonobarta.com/wp-json/ledgerpress/v1/app-features"));
   if(d.has("promises")||d.has("rumors")||d.has("prices")||d.has("live"))
    return d;}catch(Exception ignored){}
  // Plugin 2.3.0 not installed yet: the theme's existing public
  // endpoints still cover Rumor Check, Price Truth and Dhaka Live.
  JSONObject d=new JSONObject();boolean any=false;
  try{d.put("promises",new JSONArray());
   d.put("promise_counts",new JSONObject());}catch(Exception ignored){}
  try{d.put("rumors",new JSONArray(fetchOnce(
    "https://jonobarta.com/wp-json/ledgerpress/v1/rumors")));any=true;}
  catch(Exception ignored){try{d.put("rumors",new JSONArray());}catch(Exception e2){}}
  try{d.put("prices",new JSONArray(fetchOnce(
    "https://jonobarta.com/wp-json/ledgerpress/v1/prices")));any=true;}
  catch(Exception ignored){try{d.put("prices",new JSONArray());}catch(Exception e2){}}
  try{d.put("live",new JSONObject(fetchOnce(
    "https://jonobarta.com/wp-json/ledgerpress/v1/live")));any=true;}
  catch(Exception ignored){try{d.put("live",new JSONObject());}catch(Exception e2){}}
  return any?d:null;}
 /* feature render helpers */
 TextView featText(String s,float size,int color,boolean bold,boolean serif){
  TextView t=new TextView(this);t.setText(s==null?"":s);t.setTextSize(size);
  t.setTextColor(color);t.setLineSpacing(0,1.38f);
  if(serif)t.setTypeface(Typeface.SERIF,bold?Typeface.BOLD:Typeface.NORMAL);
  else if(bold)t.setTypeface(null,Typeface.BOLD);
  return t;}
 LinearLayout featCard(){
  LinearLayout c=new LinearLayout(this);c.setOrientation(1);
  c.setBackground(roundStroke(card(),line(),dp(14)));
  c.setPadding(dp(16),dp(14),dp(16),dp(14));
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
  lp.bottomMargin=dp(12);c.setLayoutParams(lp);return c;}
 View featEmpty(String s){
  LinearLayout c=featCard();
  TextView t=featText(s,14.5f,mut(),false,false);t.setGravity(Gravity.CENTER);
  t.setPadding(dp(6),dp(18),dp(6),dp(18));c.addView(t);return c;}
 TextView verdictChip(String label,int color){
  TextView t=new TextView(this);t.setText(label);t.setTextSize(10.5f);
  t.setTypeface(null,Typeface.BOLD);t.setTextColor(Color.WHITE);
  t.setLetterSpacing(0.06f);t.setGravity(Gravity.CENTER);
  t.setPadding(dp(10),dp(4),dp(10),dp(4));
  t.setBackground(round(color,dp(20)));return t;}
 int statusColor(String st){
  switch(st==null?"":st){
   case "kept":case "true":case "clear":case "back":return 0xFF1E8E3E;
   case "broken":case "false":case "jam":case "out":return RED;
   case "delayed":case "half-true":case "slow":return 0xFFB26A00;
   default:return 0xFF6B6B6B;}}
 String fmtDay(String iso){
  if(iso==null||iso.length()<10)return "";
  try{Date d=new SimpleDateFormat("yyyy-MM-dd",Locale.US)
    .parse(iso.substring(0,10));
   return new SimpleDateFormat("d MMM yyyy",Locale.ENGLISH).format(d);}
  catch(Exception e){return iso.substring(0,10);}}
 String fmtClock(String iso){
  if(iso==null||iso.length()<16)return "";
  try{Date d=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US)
    .parse(iso.substring(0,19));
   return new SimpleDateFormat("h:mm a",Locale.ENGLISH).format(d);}
  catch(Exception e){return "";}}
 String money(JSONObject o,String key){
  if(o==null||o.isNull(key))return "\u2014";
  double v=o.optDouble(key,0);if(v<=0)return "\u2014";
  String n=v==Math.floor(v)?String.valueOf((long)v)
   :String.format(Locale.US,"%.2f",v).replaceAll("0+$","").replaceAll("\\.$","");
  return "\u09F3"+n;}
 void featSource(LinearLayout c,String name,String url){
  if((name==null||name.isEmpty())&&(url==null||url.isEmpty()))return;
  TextView t=featText("Source: "+(name==null||name.isEmpty()?"jonobarta.com":name)
   +(url==null||url.isEmpty()?"":" \u2192"),12,RED,true,false);
  t.setPadding(0,dp(9),0,0);
  if(url!=null&&!url.isEmpty()){t.setBackground(ripple());
   t.setOnClickListener(v->openUrl(url));}
  c.addView(t);}
 LinearLayout featHeadRow(String left,String chipLabel,int chipColor){
  LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);
  TextView t=featText(left,14,fg(),true,false);
  r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
  if(chipLabel!=null&&!chipLabel.isEmpty())r.addView(verdictChip(chipLabel,chipColor));
  return r;}
 void renderFeature(String kind,JSONObject d,LinearLayout content){
  content.removeAllViews();
  switch(kind){
   case "rumor":renderRumors(d,content);break;
   case "live":renderLive(d,content);break;
   case "price":renderPrices(d,content);break;
   default:renderPromises(d,content);break;}}
 void renderPromises(JSONObject d,LinearLayout content){
  JSONArray arr=d.optJSONArray("promises");
  JSONObject counts=d.optJSONObject("promise_counts");
  if(counts==null)counts=new JSONObject();
  LinearLayout stats=new LinearLayout(this);
  String[][] boxes={{"kept","Kept"},{"broken","Broken"},
   {"delayed","Delayed"},{"pending","Pending"}};
  for(String[] b:boxes){
   LinearLayout box=new LinearLayout(this);box.setOrientation(1);
   box.setGravity(Gravity.CENTER);
   box.setBackground(roundStroke(card(),line(),dp(12)));
   box.setPadding(dp(4),dp(10),dp(4),dp(10));
   TextView n=featText(String.valueOf(counts.optInt(b[0],0)),21,
    statusColor(b[0]),true,true);n.setGravity(Gravity.CENTER);box.addView(n);
   TextView l=featText(b[1].toUpperCase(),10,mut(),true,false);
   l.setGravity(Gravity.CENTER);l.setLetterSpacing(0.08f);box.addView(l);
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
   lp.rightMargin=dp(8);stats.addView(box,lp);}
  LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(-1,-2);
  slp.bottomMargin=dp(12);content.addView(stats,slp);
  int overdue=counts.optInt("overdue",0);
  if(overdue>0){TextView t=featText(overdue+(overdue==1
    ?" promise is":" promises are")
    +" past deadline \u2014 verdict still pending.",13,RED,true,false);
   t.setPadding(dp(2),0,dp(2),dp(12));content.addView(t);}
  if(arr==null||arr.length()==0){
   content.addView(featEmpty("No promises tracked yet.\n"
    +"When a public promise is made, it will be clocked here until its deadline."));
   return;}
  String today=new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date());
  for(int i=0;i<arr.length();i++){JSONObject o=arr.optJSONObject(i);
   if(o==null)continue;
   String st=o.optString("status","pending");
   LinearLayout c=featCard();
   String who=o.optString("promiser_name","");
   c.addView(featHeadRow(who.isEmpty()?"Promise":who,
    st.toUpperCase(),statusColor(st)));
   String role=o.optString("promiser_role","");
   if(!role.isEmpty())c.addView(featText(role,12.5f,mut(),false,false));
   String title=o.optString("title","");
   if(!title.isEmpty()){TextView t=featText(title,18,fg(),true,true);
    t.setPadding(0,dp(7),0,0);c.addView(t);}
   String text=o.optString("promise_text","");
   if(!text.isEmpty()){TextView t=featText("\u201C"+text+"\u201D",14.5f,mut(),false,true);
    t.setTypeface(Typeface.SERIF,Typeface.ITALIC);
    t.setPadding(0,dp(5),0,0);c.addView(t);}
   StringBuilder meta=new StringBuilder();
   String promised=fmtDay(o.optString("promised_on",""));
   String deadline=fmtDay(o.optString("deadline_on",""));
   if(!promised.isEmpty())meta.append("Promised ").append(promised);
   if(!deadline.isEmpty()){if(meta.length()>0)meta.append("  \u2022  ");
    meta.append("Deadline ").append(deadline);}
   if(meta.length()>0){TextView t=featText(meta.toString(),12.5f,mut(),false,false);
    t.setPadding(0,dp(8),0,0);c.addView(t);}
   if(st.equals("pending")&&o.optString("deadline_on","").length()>=10){
    try{SimpleDateFormat df=new SimpleDateFormat("yyyy-MM-dd",Locale.US);
     long days=(df.parse(o.optString("deadline_on").substring(0,10)).getTime()
      -df.parse(today).getTime())/86400000L;
     String msg=days<0?("Deadline passed "+(-days)+(days==-1?" day":" days")+" ago")
      :days==0?"Deadline is today"
      :(days+(days==1?" day":" days")+" left");
     TextView t=featText(msg,13,days<0?RED:statusColor("delayed"),true,false);
     t.setPadding(0,dp(4),0,0);c.addView(t);}catch(Exception ignored){}}
   String note=o.optString("verdict_note","");
   if(!st.equals("pending")&&!note.isEmpty()){
    TextView t=featText(note,14,fg(),false,false);
    t.setPadding(0,dp(8),0,0);c.addView(t);}
   featSource(c,"",o.optString("source_url",""));
   content.addView(c);}}
 void renderRumors(JSONObject d,LinearLayout content){
  JSONArray arr=d.optJSONArray("rumors");
  if(arr==null||arr.length()==0){
   content.addView(featEmpty("No rumor checks published yet.\n"
    +"Viral claims we verify will appear here with the evidence."));
   return;}
  for(int i=0;i<arr.length();i++){JSONObject o=arr.optJSONObject(i);
   if(o==null)continue;
   String verdict=o.optString("verdict","unverified");
   LinearLayout c=featCard();
   String checked=fmtDay(o.optString("checked_on",""));
   c.addView(featHeadRow(checked.isEmpty()?"Checked":"Checked "+checked,
    verdict.replace('-',' ').toUpperCase(),statusColor(verdict)));
   String claim=o.optString("claim","");
   if(!claim.isEmpty()){TextView t=featText(claim,18,fg(),true,true);
    t.setPadding(0,dp(8),0,0);c.addView(t);}
   String claimText=o.optString("claim_text","");
   if(!claimText.isEmpty()){TextView t=featText(claimText,14,mut(),false,false);
    t.setPadding(0,dp(5),0,0);c.addView(t);}
   String evidence=o.optString("evidence","");
   if(!evidence.isEmpty()){
    TextView h=featText("THE EVIDENCE",11,RED,true,false);
    h.setLetterSpacing(0.08f);h.setPadding(0,dp(11),0,dp(3));c.addView(h);
    c.addView(featText(evidence,14.5f,fg(),false,false));}
   featSource(c,o.optString("source_name",""),o.optString("source_url",""));
   content.addView(c);}}
 void renderLive(JSONObject d,LinearLayout content){
  JSONObject live=d.optJSONObject("live");
  JSONArray areas=live==null?null:live.optJSONArray("areas");
  JSONArray status=live==null?null:live.optJSONArray("status");
  java.util.Map<Integer,String> names=new java.util.HashMap<>();
  if(areas!=null)for(int i=0;i<areas.length();i++){
   JSONObject a=areas.optJSONObject(i);
   if(a!=null)names.put(a.optInt("id"),a.optString("name","Area"));}
  TextView note=featText("Approved reader reports from the last 3 hours. "
   +"The most-reported status per area is shown.",13,mut(),false,false);
  note.setPadding(dp(2),0,dp(2),dp(6));content.addView(note);
  liveSection(content,"Traffic","traffic",status,names,
   "No traffic reports in the last 3 hours.");
  liveSection(content,"Load Shedding","power",status,names,
   "No load-shedding reports in the last 3 hours.");
  TextView report=chip("Report your area on jonobarta.com",true);
  LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);
  rp.gravity=Gravity.CENTER;rp.topMargin=dp(6);report.setLayoutParams(rp);
  report.setOnClickListener(v->openUrl("https://jonobarta.com/dhaka-live/"));
  content.addView(report);}
 void liveSection(LinearLayout content,String title,String type,
   JSONArray status,java.util.Map<Integer,String> names,String emptyText){
  LinearLayout h=sectionHead(title);h.setPadding(0,dp(12),0,dp(8));
  content.addView(h);
  java.util.List<JSONObject> rows=new ArrayList<>();
  if(status!=null)for(int i=0;i<status.length();i++){
   JSONObject o=status.optJSONObject(i);
   if(o!=null&&type.equals(o.optString("type")))rows.add(o);}
  Collections.sort(rows,(x,y)->y.optInt("count")-x.optInt("count"));
  if(rows.isEmpty()){content.addView(featEmpty(emptyText));return;}
  LinearLayout c=featCard();c.setPadding(dp(16),dp(6),dp(16),dp(6));
  for(int i=0;i<rows.size();i++){JSONObject o=rows.get(i);
   String value=o.optString("value","");
   String label=value.equals("out")?"Power out":value.equals("back")?"Power back"
    :value.equals("jam")?"Traffic jam":value.equals("slow")?"Slow traffic"
    :value.equals("clear")?"Road clear":value;
   LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);
   r.setPadding(0,dp(10),0,dp(10));
   View dot=new View(this);dot.setBackground(round(statusColor(value),dp(5)));
   LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(dp(10),dp(10));
   dlp.rightMargin=dp(11);r.addView(dot,dlp);
   LinearLayout col=new LinearLayout(this);col.setOrientation(1);
   col.addView(featText(names.containsKey(o.optInt("area_id"))
    ?names.get(o.optInt("area_id")):"Dhaka",15.5f,fg(),true,false));
   int n=o.optInt("count",0);
   String last=fmtClock(o.optString("last_at",""));
   col.addView(featText(n+(n==1?" report":" reports")
    +(last.isEmpty()?"":"  \u2022  last "+last),12,mut(),false,false));
   r.addView(col,new LinearLayout.LayoutParams(0,-2,1));
   r.addView(verdictChip(label.toUpperCase(),statusColor(value)));
   c.addView(r);
   if(i<rows.size()-1){View l=new View(this);l.setBackgroundColor(line());
    c.addView(l,new LinearLayout.LayoutParams(-1,dp(1)));}}
  content.addView(c);}
 void renderPrices(JSONObject d,LinearLayout content){
  JSONArray arr=d.optJSONArray("prices");
  if(arr==null||arr.length()==0){
   content.addView(featEmpty("No prices tracked yet.\n"
    +"Official rates vs market prices will appear here."));
   return;}
  String updated=fmtDay(arr.optJSONObject(0)==null?""
   :arr.optJSONObject(0).optString("recorded_on",""));
  if(!updated.isEmpty()){TextView t=featText("Updated "+updated
    +"  \u2022  official rate vs market price",13,mut(),false,false);
   t.setPadding(dp(2),0,dp(2),dp(12));content.addView(t);}
  for(int i=0;i<arr.length();i++){JSONObject o=arr.optJSONObject(i);
   if(o==null)continue;
   LinearLayout c=featCard();
   String unit=o.optString("unit","");
   int gap=o.has("gap_percent")?o.optInt("gap_percent",0)
    :(o.optDouble("official_price",0)>0&&o.optDouble("market_high",0)>0
     ?(int)Math.round((o.optDouble("market_high")-o.optDouble("official_price"))
       *100/o.optDouble("official_price")):0);
   c.addView(featHeadRow(o.optString("name","Item")
     +(unit.isEmpty()?"":"  \u2022  per "+unit),
    gap>0?("+"+gap+"% ABOVE OFFICIAL"):null,RED));
   LinearLayout cols=new LinearLayout(this);
   cols.setPadding(0,dp(11),0,0);
   String market;
   double lo=o.optDouble("market_low",0),hi=o.optDouble("market_high",0);
   if(hi<=0)market="\u2014";
   else if(lo>0&&lo<hi)market=money(o,"market_low")+"\u2013"+money(o,"market_high");
   else market=money(o,"market_high");
   cols.addView(priceCol("OFFICIAL",money(o,"official_price"),fg()),
    new LinearLayout.LayoutParams(0,-2,1));
   cols.addView(priceCol("MARKET",market,gap>0?RED:fg()),
    new LinearLayout.LayoutParams(0,-2,1));
   c.addView(cols);
   if(gap<=0&&hi>0){TextView t=featText("Selling at the official rate.",
     12.5f,statusColor("kept"),true,false);
    t.setPadding(0,dp(8),0,0);c.addView(t);}
   featSource(c,o.optString("source_name",""),o.optString("source_url",""));
   content.addView(c);}}
 LinearLayout priceCol(String label,String value,int color){
  LinearLayout col=new LinearLayout(this);col.setOrientation(1);
  TextView l=featText(label,10.5f,mut(),true,false);
  l.setLetterSpacing(0.08f);col.addView(l);
  col.addView(featText(value,20,color,true,true));
  return col;}

 /* ---------- remote config (LedgerPress App plugin) ---------- */
 String cfgStr(String k,String d){return cfg==null?d:cfg.optString(k,d);}
 void openUrl(String u){try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(u)));}catch(Exception ignored){}}
 void addDrawerLink(LinearLayout col,String label,String key){String u=cfgStr(key,"");
  if(u.isEmpty())return;TextView t=new TextView(this);t.setText(label);t.setTextSize(15);
  t.setTextColor(fg());t.setPadding(dp(4),dp(11),dp(4),dp(11));t.setBackground(ripple());
  t.setOnClickListener(v->openUrl(u));col.addView(t);
  View l=new View(this);l.setBackgroundColor(line());col.addView(l,new LinearLayout.LayoutParams(-1,dp(1)));}
 JSONArray filterCats(JSONArray a){try{List<JSONObject> keep=new ArrayList<>();
   for(int i=0;i<a.length();i++){JSONObject c=a.optJSONObject(i);
    if(c!=null&&!hiddenCats.contains(c.optInt("id")))keep.add(c);}
   if(!catOrder.isEmpty())Collections.sort(keep,(x,y)->{
    int xi=catOrder.indexOf(x.optInt("id")),yi=catOrder.indexOf(y.optInt("id"));
    if(xi<0)xi=999;if(yi<0)yi=999;return xi-yi;});
   JSONArray out=new JSONArray();for(JSONObject c:keep)out.put(c);return out;
  }catch(Exception e){return a;}}
 View adCard(){LinearLayout c=new LinearLayout(this);c.setOrientation(1);
  c.setBackground(roundStroke(soft(),RED,dp(14)));c.setPadding(dp(16),dp(14),dp(16),dp(14));
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
  lp.leftMargin=dp(16);lp.rightMargin=dp(16);lp.topMargin=dp(12);lp.bottomMargin=dp(4);
  c.setLayoutParams(lp);
  TextView k=new TextView(this);k.setText("JONOBARTA");k.setTextSize(10.5f);k.setTextColor(RED);
  k.setTypeface(null,Typeface.BOLD);k.setLetterSpacing(0.1f);c.addView(k);
  TextView t=new TextView(this);t.setText(cfgStr("ad_title",""));t.setTextSize(18);
  t.setTypeface(Typeface.SERIF,Typeface.BOLD);t.setTextColor(fg());t.setPadding(0,dp(4),0,dp(4));c.addView(t);
  String body=cfgStr("ad_body","");
  if(!body.isEmpty()){TextView b=new TextView(this);b.setText(body);b.setTextSize(14);
   b.setTextColor(mut());b.setLineSpacing(0,1.35f);c.addView(b);}
  String u=cfgStr("ad_url","");
  if(!u.isEmpty())c.setOnClickListener(v->openUrl(u));
  return c;}
 void applyCachedCfg(){try{String j=getSharedPreferences("p",0).getString("cfg","");
   if(!j.isEmpty()){cfg=new JSONObject(j);applyCfg(false);}}catch(Exception ignored){}}
 void applyCfg(boolean rebuild){if(cfg==null)return;
  try{String ac=cfg.optString("accent_color","");
   if(ac.matches("#[0-9a-fA-F]{6}"))RED=Color.parseColor(ac);}catch(Exception ignored){}
  perPage=Math.max(5,Math.min(12,cfg.optInt("posts_per_page",12))); // v17: small first page, load-more for rest
  leadPostId=cfg.optInt("lead_post_id",0);adEvery=Math.max(2,cfg.optInt("ad_every",6));
  adEnabled=cfg.optBoolean("ad_enabled",false);showExcerpt=cfg.optBoolean("show_excerpt",true);
  tickerLabel=cfg.optString("ticker_label","LIVE");if(tickerLabel.isEmpty())tickerLabel="LIVE";
  breakingText=cfg.optString("breaking","");breakingUrl=cfg.optString("breaking_url","");
  taglineCfg=cfg.optString("tagline",taglineCfg);
  hiddenCats.clear();JSONArray hc=cfg.optJSONArray("hidden_categories");
  if(hc!=null)for(int i=0;i<hc.length();i++)hiddenCats.add(hc.optInt(i));
  catOrder.clear();JSONArray co=cfg.optJSONArray("category_order");
  if(co!=null)for(int i=0;i<co.length();i++)catOrder.add(co.optInt(i));
  // save notification prefs for NewsReceiver; reschedule at once if the
  // plugin interval changed (v12 kept the old 15-min alarm until it fired)
  int oldInterval=getSharedPreferences("p",0).getInt("notifInterval",15);
  getSharedPreferences("p",0).edit()
   .putBoolean("notifEnabled",cfg.optBoolean("notifications_enabled",true))
   .putInt("notifInterval",Math.max(5,cfg.optInt("notification_interval",15)))
   .putString("notifCats",cfg.optJSONArray("notification_categories")==null?"[]":
     cfg.optJSONArray("notification_categories").toString()).apply();
  if(Math.max(5,cfg.optInt("notification_interval",15))!=oldInterval)
   NewsReceiver.applyInterval(this);
  // default theme only if reader never toggled
  if(!getSharedPreferences("p",0).getBoolean("darkSet",false)){
   boolean wantDark="dark".equals(cfg.optString("default_theme","light"));
   if(wantDark!=dark){dark=wantDark;
    getSharedPreferences("p",0).edit().putBoolean("dark",dark).apply();syncSplashAlias();rebuild=true;}}
  if(rebuild&&!articleOpen){build();renderCatTabs();render(false);
   if(ticker!=null&&!breakingText.isEmpty()){ticker.setText("  "+breakingText);ticker.setSelected(true);}}
  checkGates();}
 void checkGates(){if(cfg==null||frame==null)return;
  if(cfg.optBoolean("maintenance",false)){showMaintenance();return;}
  int minV=cfg.optInt("min_version_code",0);
  if(minV>VERSION_CODE&&!updateDialogShown){updateDialogShown=true;
   new AlertDialog.Builder(this).setTitle("Update required")
   .setMessage(cfg.optString("update_message","Please update Jonobarta."))
   .setCancelable(false)
   .setPositiveButton("Update now",(d,w)->openUrl(cfg.optString("update_url","https://jonobarta.com")))
   .show();return;}
  if(cfg.optBoolean("announcement_enabled",false)){
   int aid=cfg.optInt("announcement_id",1);
   if(getSharedPreferences("p",0).getInt("annSeen",0)!=aid){
    getSharedPreferences("p",0).edit().putInt("annSeen",aid).apply();
    AlertDialog.Builder b=new AlertDialog.Builder(this)
     .setTitle(cfg.optString("announcement_title","Jonobarta"))
     .setMessage(cfg.optString("announcement_body",""))
     .setPositiveButton("OK",null);
    String u=cfg.optString("announcement_url","");
    if(!u.isEmpty())b.setNegativeButton("Open",(d,w)->openUrl(u));
    b.show();}}}
 void showMaintenance(){if(maintenanceView!=null)return;
  LinearLayout m=new LinearLayout(this);maintenanceView=m;m.setOrientation(1);
  m.setGravity(Gravity.CENTER);m.setBackgroundColor(bg());m.setPadding(dp(32),dp(32),dp(32),dp(32));
  m.addView(logoView(true,small()?240:300));
  TextView t=new TextView(this);t.setText("Under maintenance");t.setTextSize(22);
  t.setTypeface(Typeface.SERIF,Typeface.BOLD);t.setTextColor(fg());t.setGravity(Gravity.CENTER);
  t.setPadding(0,dp(18),0,dp(8));m.addView(t);
  TextView b=new TextView(this);b.setText(cfg.optString("maintenance_message","Please check back shortly."));
  b.setTextSize(15);b.setTextColor(mut());b.setGravity(Gravity.CENTER);b.setLineSpacing(0,1.4f);m.addView(b);
  TextView retry=chip("Try again",true);retry.setOnClickListener(v->{frame.removeView(m);maintenanceView=null;fetchCfg();});
  LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.gravity=Gravity.CENTER;
  rp.topMargin=dp(20);m.addView(retry,rp);
  frame.addView(m,new FrameLayout.LayoutParams(-1,-1));m.bringToFront();}
 void fetchCfg(){ex.execute(()->{try{
   String j=fetch("https://jonobarta.com/wp-json/ledgerpress/v1/app-settings","appcfg");
   JSONObject c=new JSONObject(j);
   String old=getSharedPreferences("p",0).getString("cfg","");
   getSharedPreferences("p",0).edit().putString("cfg",j).apply();
   JSONObject strip=new JSONObject(j);strip.remove("latest_campaign");
   String oldStrip=old;
   try{JSONObject o=new JSONObject(old);o.remove("latest_campaign");
    oldStrip=o.toString();}catch(Exception ignored){}
   boolean changed=!strip.toString().equals(oldStrip);
   runOnUiThread(()->{cfg=c;applyCfg(changed);});
  }catch(Exception ignored){}});}
 void ping(){ex.execute(()->{try{
   SharedPreferences sp=getSharedPreferences("p",0);
   String id=sp.getString("installId","");
   if(id.isEmpty()){id=java.util.UUID.randomUUID().toString();
    sp.edit().putString("installId",id).apply();}
   HttpURLConnection c=(HttpURLConnection)new URL(
    "https://jonobarta.com/wp-json/ledgerpress/v1/app-ping").openConnection();
   c.setRequestMethod("POST");c.setDoOutput(true);
   c.setConnectTimeout(7000);c.setReadTimeout(7000);
   c.setRequestProperty("Content-Type","application/json");
   JSONObject body=new JSONObject();body.put("install_id",id);
   body.put("platform","android");body.put("app_version",VERSION_NAME);
   c.getOutputStream().write(body.toString().getBytes("UTF-8"));
   c.getResponseCode();c.disconnect();
  }catch(Exception ignored){}});}
 // One back handler for both the legacy onBackPressed and the Android 13+
 // predictive-back dispatcher (targetSdk 35+ devices route the phone back
 // button/gesture there, which is why back used to exit the app).
 void handleBack(){
  if(featureWrap!=null){closeFeature();return;}
  if(navLoading&&!articleOpen){cancelNavLoading();loadSeq++;
   status.setText(catNameSel+"  \u2022  "+posts.size()+" stories");return;}
  if(articleLoading&&!articleOpen){cancelArticleLoading();
   status.setText("Latest  \u2022  "+posts.size()+" stories");return;}
  if(drawer!=null){toggleDrawer(false);return;}
  if(articleOpen&&articleWrap!=null){closeArticle(articleWrap);return;}
  if(searchOpen){toggleSearch();return;}
  if(tab!=0||catId!=0||!query.isEmpty()){goHome();return;}
  finish();}
 public void onBackPressed(){handleBack();}
 long pausedAt=0;
 protected void onPause(){super.onPause();pausedAt=System.currentTimeMillis();
  resumed=false;autoHandler.removeCallbacks(autoTick);}
 protected void onResume(){super.onResume();resumed=true;
  autoHandler.removeCallbacks(autoTick);
  autoHandler.postDelayed(autoTick,60000);
  boolean wasNotif=fromNotification;fromNotification=false;
  long away=pausedAt>0?System.currentTimeMillis()-pausedAt:0;pausedAt=0;
  if(!wasNotif&&away>60000&&frame!=null)splash(1200);
  // v16: ALWAYS refresh Latest on return (was: only if feed >60s old,
  // and never while the app stayed open — the reported lag). First
  // resume is skipped only because onCreate already started a load.
  if(firstResume){firstResume=false;return;}
  if(articleOpen){refreshOnArticleClose=true;return;}
  if(tab!=2&&query.isEmpty())load(true,false,false);}
 protected void onStop(){super.onStop();applySplashAlias();}
 protected void onDestroy(){autoHandler.removeCallbacks(autoTick);
  autoHandler.removeCallbacks(initialTimeout);
  for(Animator a:anims)a.cancel();anims.clear();
  ex.shutdownNow();super.onDestroy();}
 public void onRequestPermissionsResult(int req,String[] perms,int[] res){
  super.onRequestPermissionsResult(req,perms,res);
  if(req==1&&res.length>0&&res[0]==0){
   Toast.makeText(this,"Notifications ON",Toast.LENGTH_SHORT).show();
   if(drawer!=null)toggleDrawer(false);
   NewsReceiver.schedule(this);NewsReceiver.checkNow(this);}}

 /* ---------- notification deep-link (v13) ----------
  * v12 notifications carried postId but nothing ever read it, so tapping
  * a push only opened the feed. Handle it on cold start (onCreate) and
  * warm start (onNewIntent, launchMode singleTop). */
 protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);
  handleNotificationIntent(i);}
 void handleNotificationIntent(Intent i){if(i==null)return;
  int pid=i.getIntExtra("postId",0);String url=i.getStringExtra("url");
  if(pid<=0&&(url==null||url.isEmpty()))return;
  i.removeExtra("postId");i.removeExtra("url");
  fromNotification=true;pausedAt=0;
  if(drawer!=null)toggleDrawer(false);
  // Refresh Latest behind the article so Back/Home shows the new story.
  if(catId==0&&query.isEmpty()&&tab!=2)load(true,false,false);
  if(pid>0)openPostById(pid);else openPostByUrl(url);}
 JSONObject findPost(int pid){
  for(JSONObject p:posts)if(p.optInt("id")==pid)return p;
  try{String bm=getSharedPreferences("bm",0).getString(""+pid,"");
   if(!bm.isEmpty())return new JSONObject(bm);}catch(Exception ignored){}
  return null;}
 void openPostById(int pid){JSONObject hit=findPost(pid);
  if(hit!=null){openArticle(hit);return;}
  status.setText("Opening story…");final int artSeq=showArticleLoading();
  String url=API+"posts/"+pid
   +"?_fields=id,date,link,title,excerpt,content,featured_media,categories";
  ex.execute(()->{try{JSONObject p=new JSONObject(fetch(url,"post_"+pid));
    List<JSONObject> one=new ArrayList<>();one.add(p);enrich(one);
    runOnUiThread(()->{if(artSeq!=articleLoadSeq)return; // back cancelled
     boolean present=false;for(JSONObject q:posts)if(q.optInt("id")==pid)present=true;
     if(!present&&catId==0&&query.isEmpty()&&tab!=2)posts.add(0,p);
     openArticle(p);});}
   catch(Exception e){runOnUiThread(()->{if(artSeq!=articleLoadSeq)return;
    hideArticleLoading(artSeq);
    openUrl("https://jonobarta.com/?p="+pid);});}});}
 void openPostByUrl(String url){try{
   android.net.Uri u=android.net.Uri.parse(url);
   String host=u.getHost()==null?"":u.getHost();
   java.util.List<String> seg=u.getPathSegments();
   if(host.contains("jonobarta.com")&&seg!=null&&!seg.isEmpty()){
    String slug=seg.get(seg.size()-1);
    if(!slug.isEmpty()&&slug.indexOf('.')<0){
     status.setText("Opening story…");final int artSeq=showArticleLoading();
     String api=API+"posts?slug="+enc(slug)
      +"&_fields=id,date,link,title,excerpt,content,featured_media,categories";
     ex.execute(()->{try{JSONArray a=new JSONArray(fetch(api,"slug_"+slug.hashCode()));
       if(a.length()==0)throw new IOException("not found");
       JSONObject p=a.getJSONObject(0);
       List<JSONObject> one=new ArrayList<>();one.add(p);enrich(one);
       runOnUiThread(()->{if(artSeq!=articleLoadSeq)return;openArticle(p);});}
      catch(Exception e){runOnUiThread(()->{if(artSeq!=articleLoadSeq)return;
       hideArticleLoading(artSeq);openUrl(url);});}});
     return;}}
   openUrl(url);
  }catch(Exception e){openUrl(url);}}
}
