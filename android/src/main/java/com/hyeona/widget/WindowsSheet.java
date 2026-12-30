package com.hyeona.widget;
import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.RemoteViews;
import org.json.*;
import java.util.*;

final class WindowsSheet {
 static final Handler main=new Handler(Looper.getMainLooper());
 static final Map<Integer,Runnable> current=new HashMap<>();
 static final List<Runnable> completions=new ArrayList<>();
 static void afterRender(Runnable done){
  main.post(()->{completions.add(done);flush();});
 }
 static void flush(){
  if(!current.isEmpty())return;
  List<Runnable> copy=new ArrayList<>(completions);completions.clear();
  for(Runnable r:copy)r.run();
 }
 static void finish(int id,Runnable job){current.remove(id,job);flush();}
 static void queue(Context c,AppWidgetManager manager,int id,JSONObject data){
  if(Build.VERSION.SDK_INT<31)return;
  main.post(()->{
   Runnable old=current.get(id);if(old!=null)main.removeCallbacks(old);
   Runnable job=new Runnable(){public void run(){render(c.getApplicationContext(),manager,id,data,this);}};
   current.put(id,job);main.postDelayed(job,170);main.postDelayed(()->finish(id,job),8000);
  });
 }
 static void render(Context c,AppWidgetManager m,int id,JSONObject data,Runnable job){
  try{
   Bundle o=m.getAppWidgetOptions(id);
   boolean land=c.getResources().getConfiguration().orientation==2;
   int width=o.getInt(land?AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH:AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,0)-24;
   int height=o.getInt(land?AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT:AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,0)-80;
   if(width<=0)width=Math.max(380,c.getResources().getConfiguration().screenWidthDp-80);
   if(height<=0)height=Math.max(320,c.getResources().getConfiguration().screenHeightDp-180);
   final int sheetW=width,sheetH=height;
   int logical=Math.max(1104,Math.min(1440,width));
   data.put("aspect",height/(double)width);
   WebView w=new WebView(c);
   w.getSettings().setJavaScriptEnabled(true);
   w.getSettings().setBlockNetworkLoads(true);
   w.getSettings().setAllowContentAccess(false);
   w.getSettings().setAllowFileAccess(false);
   w.setLayerType(View.LAYER_TYPE_SOFTWARE,null);
   float density=c.getResources().getDisplayMetrics().density;
   int px=Math.round(logical*density);
   size(w,px,Math.round(920*density));
   w.setWebViewClient(new WebViewClient(){
    public void onPageFinished(WebView v,String url){
     v.evaluateJavascript("snapshot("+data+")",result->{
      try{
       JSONArray a=new JSONArray(result);
       int h=(int)Math.ceil(px*a.getDouble(1)/a.getDouble(0));
       size(v,px,h);
       main.postDelayed(()->{
        try{
         if(current.get(id)!=job||m.getAppWidgetInfo(id)==null)return;
         int bw=Math.min(2100,Math.min(px,(int)Math.sqrt(3900000.0*px/h))),bh=Math.round((float)h*bw/px);
         Bitmap b=Bitmap.createBitmap(bw,bh,Bitmap.Config.RGB_565);
         Canvas canvas=new Canvas(b);canvas.drawColor(0xfffefcfb);
         canvas.scale((float)bw/px,(float)bh/h);v.draw(canvas);
         if(b.getPixel(bw/2,bh/2)==b.getPixel(0,0)){
          boolean blank=true;
          for(int y=1;y<bh&&blank;y+=4)for(int x=1;x<bw;x+=4)if(Color.red(b.getPixel(x,y))<195){blank=false;break;}
          if(blank){if(!data.optBoolean("retried")){data.put("retried",true);queue(c,m,id,data);}return;}
         }
         RemoteViews r=new RemoteViews(c.getPackageName(),R.layout.windows_sheet);
         r.setViewVisibility(R.id.sheet_loading,View.GONE);r.setImageViewBitmap(R.id.web_sheet,b);
         r.setOnClickPendingIntent(R.id.web_sheet,action(c,"open"));
         r.setOnClickPendingIntent(R.id.sync_now,action(c,"sync"));
         r.setOnClickPendingIntent(R.id.notion_button,action(c,"open"));
         if(!data.optString("error").isEmpty())r.setTextViewText(R.id.sync_now,data.optString("error"));
         JSONArray hits=a.getJSONArray(2);
         float sx=sheetW/(float)a.getDouble(0),sy=sheetH/(float)a.getDouble(1);
         for(int i=0;i<Math.min(90,hits.length());i++){
          JSONArray z=hits.getJSONArray(i);
          int t=c.getResources().getIdentifier("web_hit_"+i,"id",c.getPackageName());
          r.setViewLayoutMargin(t,RemoteViews.MARGIN_START,(float)z.getDouble(1)*sx,1);
          r.setViewLayoutMargin(t,RemoteViews.MARGIN_TOP,(float)z.getDouble(2)*sy,1);
          r.setViewLayoutWidth(t,(float)z.getDouble(3)*sx,1);
          r.setViewLayoutHeight(t,(float)z.getDouble(4)*sy,1);
          r.setOnClickPendingIntent(t,action(c,z.getString(0)));
         }
         m.updateAppWidget(id,r);
        }catch(Exception ex){android.util.Log.w("Tab","Widget display failed",ex);}finally{v.destroy();finish(id,job);}
       },200);
      }catch(Exception ex){v.destroy();finish(id,job);}
     });
    }
   });
   try(java.io.InputStream in=c.getAssets().open("tablet.html");java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
    byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
    w.loadDataWithBaseURL("https://dashboard.invalid/",DesktopStyles.apply(c,out.toString("UTF-8")),"text/html","UTF-8",null);
   }
  }catch(Exception ex){finish(id,job);android.util.Log.w("Tab","Keeping last dashboard",ex);}
 }
 static void size(WebView v,int x,int y){
  v.measure(View.MeasureSpec.makeMeasureSpec(x,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(y,View.MeasureSpec.EXACTLY));v.layout(0,0,x,y);
 }
 static PendingIntent action(Context c,String path){
  int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
  String[] p=path.split("/");
  Intent b=new Intent(c,WidgetProvider.class);
  switch(p[0]){
   case "prev":b.setAction(WidgetProvider.ACTION_PREV_MONTH);break;
   case "next":b.setAction(WidgetProvider.ACTION_NEXT_MONTH);break;
   case "today":b.setAction(WidgetProvider.ACTION_TODAY);break;
   case "sync":b.setAction(WidgetProvider.ACTION_REFRESH);break;
   case "toggle":b.setAction(WidgetProvider.ACTION_TOGGLE).putExtra("page",p[1]).putExtra("done",Boolean.parseBoolean(p[2]));break;
   default:
    Intent i=new Intent(c,MainActivity.class);
    if(p[0].equals("event"))i.putExtra("section","calendar").putExtra("event_id",p[1]);
    else if(!path.equals("open")){
     i.putExtra("section",p[0]);
     if(p.length>1){
      i.putExtra(p[0].equals("calendar")?"add_event":"tablet_add",true);
      if(!p[1].equals("add"))i.putExtra("calendar_date",p[1]);
     }
    }
    return PendingIntent.getActivity(c,path.hashCode(),i,flags);
  }
  return PendingIntent.getBroadcast(c,path.hashCode(),b,flags);
 }
}