package com.hyeona.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.view.View;
import android.widget.RemoteViews;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

public final class WidgetUpdater {
    private static final java.util.concurrent.ExecutorService UPDATES = Executors.newSingleThreadExecutor();
    private static Dashboard lastDashboard;
    private static Calendar lastMonth;
    private static final String CALENDAR_DB = "3cd946f4-5bc2-803d-a355-faf7751fb866";
    private static final String BLEEDING_DB = "c07869fb-aaa7-46a5-9366-3a5ff92ebd22";
    private static final String WISHLIST_DB = "3cd946f4-5bc2-80cb-875c-fe998bc81776";
    private static final String MEMO_DB = "3cd946f4-5bc2-80db-afae-c68c50665447";
    private static final String ROUTINE_DB = "9d7cbaca-0027-4f12-a6d0-16927ffb0296";
    private static final String BRAIN_PAGE = "3ce946f4-5bc2-81ab-9e97-d2aa17504ea9";
    private static final String NOTION_DASHBOARD = "https://www.notion.so/35b946f45bc2806798f4fec2232a2dfd";
    private static final int[] WEEKS = {R.id.week1, R.id.week2, R.id.week3, R.id.week4, R.id.week5, R.id.week6};

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        update(c, m, m.getAppWidgetIds(new ComponentName(c, WidgetProvider.class)));
    }

    static void update(Context c, AppWidgetManager m, int[] ids) {
        Calendar month=Calendar.getInstance();month.add(Calendar.DAY_OF_MONTH,1-month.get(Calendar.DAY_OF_WEEK)+14*c.getSharedPreferences("prefs",0).getInt("tab_fortnight",0));
        Dashboard cached=new Dashboard();cached.careStart=careWeekStart(c);restore(c,cached,month);publish(c,m,ids,cached,month);
        WidgetRefreshService.schedule(c);
        NotificationRefreshService.ensurePeriodic(c);
    }

    static void runRefresh(Context c, Runnable finished) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WidgetProvider.class));
        UPDATES.execute(() -> {
          try {
            String token = c.getSharedPreferences("prefs", Context.MODE_PRIVATE).getString("token", "");
            int monthOffset = c.getSharedPreferences("prefs", Context.MODE_PRIVATE).getInt("tab_fortnight", 0);
            Calendar displayMonth = Calendar.getInstance();
            displayMonth.add(Calendar.DAY_OF_MONTH,1-displayMonth.get(Calendar.DAY_OF_WEEK)+14*monthOffset);
            Dashboard d = new Dashboard();
            d.careStart = careWeekStart(c);
            restore(c,d,displayMonth);
            publish(c,m,ids,d,displayMonth);
            if (token.isEmpty()) {
                d.error = "앱을 열어 Notion 토큰을 저장해 주세요";
            } else {
                try { d.events = fetchMonth(token, displayMonth); } catch (Exception e) { d.error = "캘린더 연결 실패 · 앱에서 새로고침"; }
                publish(c,m,ids,d,displayMonth);
                try {d.notes=NotionClient.loadBrain(token);if(d.notes.length()>800)d.notes=d.notes.substring(0,800);}catch(Exception ignored){}
                try { d.money = fetchMoneySummary(token); } catch (Exception e) { d.error="일부 데이터 연결 실패 · 앱에서 새로고침"; }
                try { d.wishes = fetchCount(token, WISHLIST_DB); } catch (Exception e) { d.error="일부 데이터 연결 실패 · 앱에서 새로고침"; }
                try { d.memos = fetchSimple(token, MEMO_DB, "제목", false); } catch (Exception e) { d.error="일부 데이터 연결 실패 · 앱에서 새로고침"; }
                try {
                    List<NotionClient.Item> items=NotionClient.query(token,"todo");d.todos.clear();d.todosDay=TaskDates.today();
                    for (NotionClient.Item item : items)
                        if (!item.done) d.todos.add(new Event(item.id, item.title, item.date, false));
                } catch (Exception e) { d.error="일부 데이터 연결 실패 · 앱에서 새로고침"; }
                try {
                    List<NotionClient.Item> items=NotionClient.query(token,"routine");d.routines.clear();
                    for (NotionClient.Item item : items)
                        d.routines.add(new Event(item.id, item.title.isEmpty() ? "제목 없음" : item.title, "", item.done));
                    NotificationKeeper.postRoutine(c,items);
                } catch (Exception e) { d.routineError = "루틴 불러오기 실패 · 눌러 확인"; }
                publish(c,m,ids,d,displayMonth);

            }
            lastDashboard = d; lastMonth = displayMonth;
            publish(c,m,ids,d,displayMonth);
          } finally { finished.run(); }
        });
    }

    static void sanitizeTodos(Dashboard d){String today=TaskDates.today();List<Event> out=new ArrayList<>();if(today.equals(d.todosDay))for(Event e:d.todos)if(TaskDates.onDay(e.date,today))out.add(e);d.todos=out;}
    private static String cacheKey(Calendar month){return "tab_cache_"+month.get(Calendar.YEAR)+"_"+month.get(Calendar.DAY_OF_YEAR);}
    private static JSONArray encode(List<Event> items)throws Exception{JSONArray out=new JSONArray();for(Event e:items)out.put(new JSONObject().put("id",e.id).put("title",e.title).put("date",e.date).put("done",e.done).put("color",e.color));return out;}
    private static List<Event> decode(JSONArray a)throws Exception{List<Event> out=new ArrayList<>();if(a!=null)for(int i=0;i<a.length();i++){JSONObject x=a.getJSONObject(i);out.add(new Event(x.optString("id"),x.optString("title"),x.optString("date"),x.optBoolean("done"),x.optString("color","기본")));}return out;}
    private static void restore(Context c,Dashboard d,Calendar month){try{JSONObject x=new JSONObject(c.getSharedPreferences("prefs",0).getString(cacheKey(month),"{}"));d.notes=x.optString("notes","");d.events=decode(x.optJSONArray("events"));d.todos=decode(x.optJSONArray("todos"));d.todosDay=x.optString("todosDay","");sanitizeTodos(d);d.memos=decode(x.optJSONArray("memos"));d.routines=decode(x.optJSONArray("routines"));d.money=x.optString("money");d.wishes=x.optInt("wishes");}catch(Exception ignored){}}
    private static void publish(Context c,AppWidgetManager m,int[] ids,Dashboard d,Calendar month){
        sanitizeTodos(d);lastDashboard=d;lastMonth=month;
        for(int id:ids){
        m.updateAppWidget(id,views(c,d,month,m.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,700)));
        try{WindowsSheet.queue(c,m,id,new JSONObject().put("calendar",encode(d.events)).put("todo",encode(d.todos)).put("routine",encode(d.routines)).put("memo",encode(d.memos)).put("brain",d.notes).put("error",d.error).put("offset",14*c.getSharedPreferences("prefs",0).getInt("tab_fortnight",0)));}catch(Exception ignored){}
        }
        try{JSONObject x=new JSONObject().put("notes",d.notes).put("events",encode(d.events)).put("todos",encode(d.todos)).put("todosDay",d.todosDay).put("memos",encode(d.memos)).put("routines",encode(d.routines)).put("money",d.money).put("wishes",d.wishes);c.getSharedPreferences("prefs",0).edit().putString(cacheKey(month),x.toString()).apply();}catch(Exception ignored){}
    }

    private static RemoteViews views(Context c, Dashboard d, Calendar displayMonth) {return views(c,d,displayMonth,700);}
    private static RemoteViews views(Context c, Dashboard d, Calendar displayMonth,int heightDp) {
        sanitizeTodos(d);boolean compact=heightDp<620;
        int routineLimit=compact?4:6;
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.tab_dashboard);
        Calendar now = Calendar.getInstance();
        int month = displayMonth.get(Calendar.MONTH) + 1;
        Calendar middle=(Calendar)displayMonth.clone();middle.add(Calendar.DATE,3);month=middle.get(Calendar.MONTH)+1;String monthTitle = middle.get(Calendar.YEAR) == now.get(Calendar.YEAR) ? month + "월" : middle.get(Calendar.YEAR) + "년 " + month + "월";
        v.setTextViewText(R.id.month_title, monthTitle);
        Intent jumpToday = new Intent(c, WidgetProvider.class).setAction(WidgetProvider.ACTION_TODAY);
        v.setOnClickPendingIntent(R.id.today_button, PendingIntent.getBroadcast(c, 6, jumpToday, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        v.setTextViewText(R.id.calendar_hint, d.error.isEmpty() ? "빈 날짜: 추가 · 일정: 수정" : d.error);

        Intent open = new Intent(c, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(c, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        v.setOnClickPendingIntent(R.id.container, openPi);
        Intent prev = new Intent(c, WidgetProvider.class).setAction(WidgetProvider.ACTION_PREV_MONTH);
        Intent next = new Intent(c, WidgetProvider.class).setAction(WidgetProvider.ACTION_NEXT_MONTH);
        v.setOnClickPendingIntent(R.id.add_button, PendingIntent.getBroadcast(c, 3, prev, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        v.setOnClickPendingIntent(R.id.refresh_button, PendingIntent.getBroadcast(c, 4, next, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        Intent notion = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(NOTION_DASHBOARD));
        v.setOnClickPendingIntent(R.id.notion_button, PendingIntent.getActivity(c, 5, notion, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));

        Map<String, List<Event>> byDate = new HashMap<>();
        for (Event e : d.events) {
            if (!byDate.containsKey(e.date)) byDate.put(e.date, new ArrayList<>());
            byDate.get(e.date).add(e);
        }
        Calendar grid = (Calendar) displayMonth.clone();
        int first = grid.get(Calendar.DAY_OF_WEEK) - 1;
        int weeksNeeded=2;
        grid.add(Calendar.DAY_OF_MONTH, -first);
        String todayKey = TaskDates.today();
        List<Event> today = d.todos;

        for (int week = 0; week < 2; week++) {
            v.setViewVisibility(WEEKS[week], week < weeksNeeded ? View.VISIBLE : View.GONE);

            for (int day = 0; day < 7; day++) {
                int index=week*7+day;
                int cellId=viewId(c,"day_cell_"+index), numberId=viewId(c,"day_number_"+index), eventId=viewId(c,"day_event_"+index);
                String key = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(grid.getTime());
                Intent addEvent = new Intent(c, MainActivity.class).setData(android.net.Uri.parse("hyeona://calendar/" + key)).putExtra("section", "calendar").putExtra("calendar_date", key).putExtra("add_event", true);
                PendingIntent addPi = PendingIntent.getActivity(c, 5000, addEvent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                v.setOnClickPendingIntent(cellId, addPi);
                v.setOnClickPendingIntent(numberId, addPi);
                v.setOnClickPendingIntent(eventId, addPi);
                v.setContentDescription(cellId, key + " 일정 추가");
                boolean inMonth=true;
                v.setTextViewText(numberId, String.valueOf(grid.get(Calendar.DAY_OF_MONTH)));
                int color = inMonth ? Color.rgb(38, 62, 67) : Color.rgb(178, 188, 190);
                if (day == 0 && inMonth) color = Color.rgb(201, 104, 115);
                if (day == 6 && inMonth) color = Color.rgb(79, 148, 175);
                if (key.equals(todayKey)) color = Color.WHITE;
                v.setTextColor(numberId, color);
                v.setInt(numberId, "setBackgroundColor", key.equals(todayKey)?Color.rgb(129,120,115):Color.TRANSPARENT);
                List<Event> events = byDate.get(key);
                int secondId=viewId(c,"day_event_second_"+index);
                int count=events!=null&&inMonth?events.size():0;
                int[] chips={eventId,secondId};
                int shown=heightDp<525?1:2;
                for(int n=0;n<2;n++){
                    int chip=chips[n];v.setViewVisibility(chip,n<count&&n<shown?View.VISIBLE:View.GONE);
                    v.setTextViewText(chip,"");v.setInt(chip,"setBackgroundColor",Color.TRANSPARENT);v.setOnClickPendingIntent(chip,addPi);
                    if(n<count){Event event=events.get(n);String label=event.title+(n==shown-1&&count>shown?" +"+(count-shown):"");
                        v.setTextViewText(chip,label);v.setTextColor(chip,EventColors.foreground(event.color));v.setInt(chip,"setBackgroundColor",Color.parseColor(new String[]{"#EDF7FC","#FCE7EC","#EFEAF9","#E6F2FC","#E6F6EF","#FCE9DF","#FCF3D9"}[EventColors.index(event.color)!=0?EventColors.index(event.color):event.title.contains("라포즈")?5:event.title.matches(".*(진담|카미야|모델라인|네일|미용실|성형외과|테이트).*")?1:0]));
                        v.setContentDescription(chip,event.title+" · "+event.color+" · 수정");
                        Intent edit=new Intent(c,MainActivity.class).setData(android.net.Uri.parse("hyeona://event/"+event.id)).putExtra("section","calendar").putExtra("calendar_date",key).putExtra("event_id",event.id);
                        v.setOnClickPendingIntent(chip,PendingIntent.getActivity(c,6000,edit,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
                    }
                }

                grid.add(Calendar.DAY_OF_MONTH, 1);
            }
        }

        v.setTextViewText(R.id.today_title, "오늘 할 일 · " + today.size());
        int routineDone = 0; for (Event item : d.routines) if (item.done) routineDone++;
        v.setTextViewText(R.id.routine_title, "평일 루틴 · " + routineDone + "/" + d.routines.size());
        bindCheckList(c, v, R.id.today_list, today, 100);
        bindTextList(c, v, R.id.memo_list, d.memos, "메모가 없어요");
        List<Event> sortedRoutines=new ArrayList<>(d.routines);java.util.Collections.sort(sortedRoutines,(a,b)->Boolean.compare(a.done,b.done));
        bindCheckList(c, v, R.id.routine_list, sortedRoutines, 200);
        v.setTextViewText(R.id.memo_title,"메모 · "+d.memos.size());
        v.setTextViewText(R.id.memo_more,d.memos.size()>5?"+"+(d.memos.size()-5)+"개 · 전체 보기 ›":"전체 보기 ›");
        v.setTextViewText(R.id.routine_more,d.routines.size()>6?"+"+(d.routines.size()-6)+"개 · 전체 보기 ›":"전체 보기 ›");
        setSectionLink(c,v,R.id.memo_title,"memo",41);setSectionLink(c,v,R.id.memo_more,"memo",42);
        setSectionLink(c,v,R.id.routine_title,"routine",43);setSectionLink(c,v,R.id.routine_more,"routine",44);
        if(compact){for(String name:new String[]{"today","memo"})for(int i=3;i<5;i++)v.setViewVisibility(viewId(c,name+"_row_"+i),View.GONE);v.setTextViewText(R.id.memo_more,d.memos.size()>3?"+"+(d.memos.size()-3)+"개 · 전체 보기 ›":"전체 보기 ›");for(int i=4;i<6;i++)v.setViewVisibility(viewId(c,"routine_row_"+i),View.GONE);}
        v.setTextViewText(R.id.routine_more,d.routines.size()>routineLimit?"+"+(d.routines.size()-routineLimit)+"개 · 전체 보기 ›":"전체 보기 ›");
        if (!d.routineError.isEmpty()) bindTextList(c, v, R.id.routine_list, new ArrayList<>(), d.routineError);
        setSectionLink(c, v, R.id.today_list, "todo", 10);
        setSectionLink(c, v, R.id.memo_list, "memo", 11);
        setSectionLink(c, v, R.id.routine_list, "routine", 12);
        v.setTextViewText(R.id.wish_summary, "♡ WISH · " + d.wishes);
        v.setTextViewText(R.id.money_summary, "◇ BLEEDING · " + (d.money.isEmpty() ? "0" : d.money));
        v.setTextViewText(R.id.packaging_summary,"◇ 관리");
        setSectionLink(c,v,R.id.packaging_summary,"care",23);
        setSectionLink(c,v,R.id.wish_summary,"wishlist",20);
        setSectionLink(c,v,R.id.money_summary,"bleeding",21);
        setSectionLink(c,v,R.id.today_title,"todo",45);
        setSectionLink(c,v,R.id.brain_panel,"brain",46);
        v.setTextViewText(R.id.brain_notes,d.notes.isEmpty()?"떠오르는 생각을 적어두기":d.notes);
        v.setProgressBar(R.id.tab_progress,Math.max(1,d.routines.size()),routineDone,false);
        v.setOnClickPendingIntent(R.id.sync_now,PendingIntent.getBroadcast(c,909,new Intent(c,WidgetProvider.class).setAction(WidgetProvider.ACTION_REFRESH),PendingIntent.FLAG_IMMUTABLE));
        for(String s:new String[]{"todo","calendar"}){
            boolean cal=s.equals("calendar");
            Intent create=new Intent(c,MainActivity.class).putExtra("section",s).putExtra(cal?"add_event":"tablet_add",true);
            v.setOnClickPendingIntent(cal?R.id.new_event:R.id.today_more,PendingIntent.getActivity(c,cal?910:911,create,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
        }
        return v;
    }

    private static int viewId(Context c,String name){return c.getResources().getIdentifier(name,"id",c.getPackageName());}
    private static String listName(int container){return container==R.id.today_list?"today":container==R.id.memo_list?"memo":"routine";}
    private static void bindCheckList(Context c,RemoteViews v,int container,List<Event> items,int requestBase){
        String name=listName(container);int limit=name.equals("routine")?6:5;int count=Math.min(limit,items.size());
        for(int i=0;i<limit;i++){
            int row=viewId(c,name+"_row_"+i),check=viewId(c,name+"_check_"+i),text=viewId(c,name+"_text_"+i);
            v.setViewVisibility(row,i<Math.max(1,count)?View.VISIBLE:View.GONE);
            v.setViewVisibility(check,i<count?View.VISIBLE:View.GONE);
            v.setTextViewText(text,i<count?items.get(i).title:(i==0?"· 비어 있어요":""));
            v.setOnClickPendingIntent(check,null);setSectionLink(c,v,text,name.equals("today")?"todo":name,700+requestBase+i);
            if(i<count){Event item=items.get(i);v.setTextViewText(check,item.done?"✓":"○");Intent toggle=new Intent(c,WidgetProvider.class).setAction(WidgetProvider.ACTION_TOGGLE).putExtra("page",item.id).putExtra("done",item.done);v.setOnClickPendingIntent(check,PendingIntent.getBroadcast(c,requestBase+i,toggle,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));}
        }
    }
    private static void bindTextList(Context c,RemoteViews v,int container,List<Event> items,String empty){
        String name=listName(container);int limit=name.equals("routine")?6:5;int count=Math.min(limit,items.size());
        for(int i=0;i<limit;i++){
            v.setViewVisibility(viewId(c,name+"_row_"+i),i<Math.max(1,count)?View.VISIBLE:View.GONE);
            v.setViewVisibility(viewId(c,name+"_check_"+i),View.GONE);
            setSectionLink(c,v,viewId(c,name+"_text_"+i),name,800+i);
            v.setTextViewText(viewId(c,name+"_text_"+i),i<count?"· "+items.get(i).title:(i==0?"· "+empty:""));
        }
    }

    private static void setSectionLink(Context c, RemoteViews v, int viewId, String section, int requestCode) {
        Intent open = new Intent(c, MainActivity.class).putExtra("section", section);
        v.setOnClickPendingIntent(viewId, PendingIntent.getActivity(c, requestCode, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    private static Calendar careWeekStart(Context c) {
        int offset = c.getSharedPreferences("prefs", Context.MODE_PRIVATE).getInt("care_week_offset", 0);
        Calendar day = Calendar.getInstance(); day.set(Calendar.HOUR_OF_DAY, 12);
        int mondayDelta = day.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY ? -6 : Calendar.MONDAY - day.get(Calendar.DAY_OF_WEEK);
        day.add(Calendar.DAY_OF_MONTH, mondayDelta + offset * 7);
        return day;
    }

    private static List<Event> fetchMonth(String token, Calendar selectedMonth) throws Exception {
        Calendar start = (Calendar) selectedMonth.clone();
        Calendar end = (Calendar) start.clone();
        end.add(Calendar.DAY_OF_MONTH, 14);
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        JSONObject date = new JSONObject().put("and", new JSONArray()
                .put(new JSONObject().put("property", "날짜").put("date", new JSONObject().put("on_or_after", f.format(start.getTime()))))
                .put(new JSONObject().put("property", "날짜").put("date", new JSONObject().put("before", f.format(end.getTime())))));
        JSONObject body = new JSONObject().put("page_size", 100).put("filter", date);
        JSONArray results=new JSONArray();boolean more;do{JSONObject page=request(token,"POST","https://api.notion.com/v1/databases/"+CALENDAR_DB+"/query",body);JSONArray rows=page.getJSONArray("results");for(int k=0;k<rows.length();k++)results.put(rows.get(k));more=page.optBoolean("has_more");if(more)body.put("start_cursor",page.getString("next_cursor"));}while(more);
        List<Event> out = new ArrayList<>();
        for (int i = 0; i < results.length(); i++) {
            JSONObject p = results.getJSONObject(i), props = p.getJSONObject("properties");
            JSONArray title = props.getJSONObject("이름").getJSONArray("title");
            JSONObject dateObj = props.getJSONObject("날짜").optJSONObject("date");
            if (title.length() == 0 || dateObj == null) continue;
            String dateValue = dateObj.optString("start", "");
            if (dateValue.length() >= 10) dateValue = dateValue.substring(0, 10);
            out.add(new Event(p.getString("id"), title.getJSONObject(0).optString("plain_text", "할 일"), dateValue, (props.optJSONObject("완료") != null && props.optJSONObject("완료").optBoolean("checkbox")),EventColors.read(props)));
        }
        return out;
    }

    private static String fetchMoneySummary(String token) throws Exception {
        String monthLabel = (Calendar.getInstance().get(Calendar.MONTH) + 1) + "월";
        JSONObject body = new JSONObject().put("page_size", 100).put("filter", new JSONObject().put("property", "월").put("select", new JSONObject().put("equals", monthLabel)));
        JSONArray results = request(token, "POST", "https://api.notion.com/v1/databases/" + BLEEDING_DB + "/query", body).getJSONArray("results");
        double sum = 0;
        for (int i = 0; i < results.length(); i++) {
            JSONObject amount = results.getJSONObject(i).getJSONObject("properties").optJSONObject("금액(만원)");
            if (amount != null && !amount.isNull("number")) sum += amount.optDouble("number", 0);
        }
        return monthLabel + " " + (int) sum + "만원";
    }

    private static int fetchCount(String token, String db) throws Exception {
        return request(token, "POST", "https://api.notion.com/v1/databases/" + db + "/query", new JSONObject().put("page_size", 100)).getJSONArray("results").length();
    }

    private static List<Event> fetchSimple(String token, String database, String titleProperty, boolean withDone) throws Exception {
        JSONObject body = new JSONObject().put("page_size", 100).put("sorts", new JSONArray().put(new JSONObject().put("timestamp", "last_edited_time").put("direction", "descending")));
        JSONArray results = request(token, "POST", "https://api.notion.com/v1/databases/" + database + "/query", body).getJSONArray("results");
        List<Event> out = new ArrayList<>();
        for (int i = 0; i < results.length(); i++) {
            JSONObject page = results.getJSONObject(i), props = page.getJSONObject("properties");
            JSONArray title = props.getJSONObject(titleProperty).getJSONArray("title");
            if (title.length() == 0) continue;
            boolean done = withDone && props.optJSONObject("완료") != null && props.optJSONObject("완료").optBoolean("checkbox");
            out.add(new Event(page.getString("id"), title.getJSONObject(0).optString("plain_text", ""), "", done));
        }
        return out;
    }

    private static String fetchBrain(String token) throws Exception {
        JSONObject props = request(token, "GET", "https://api.notion.com/v1/pages/" + BRAIN_PAGE, null).getJSONObject("properties");
        JSONObject content = props.optJSONObject("내용");
        if (content == null) return "";
        JSONArray rich = content.optJSONArray("rich_text");
        if (rich == null || rich.length() == 0) return "";
        String s = rich.getJSONObject(0).optString("plain_text", "").replace('\n', ' ');
        return s.length() > 16 ? s.substring(0, 16) + "…" : s;
    }

    static void toggle(Context c, String id, boolean done) {
        if (id == null) return;
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                String token = c.getSharedPreferences("prefs", Context.MODE_PRIVATE).getString("token", "");
                JSONObject props = new JSONObject().put("완료", new JSONObject().put("checkbox", !done));
                request(token, "PATCH", "https://api.notion.com/v1/pages/" + id, new JSONObject().put("properties", props));
            } catch (Exception ignored) { }
            updateAll(c);
        });
    }

    static void moveMonth(Context c, int amount) {
        int current = c.getSharedPreferences("prefs", Context.MODE_PRIVATE).getInt("tab_fortnight", 0);
        int next = Math.max(-24, Math.min(24, current + amount));
        c.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().putInt("tab_fortnight", next).apply();
        updateAll(c);
    }

    static void today(Context c) {
        c.getSharedPreferences("prefs",Context.MODE_PRIVATE).edit().putInt("tab_fortnight",0).putInt("care_week_offset",0).remove("care_selected_day").apply();
        updateAll(c);
    }

    static void selectCare(Context c, int day) {
        c.getSharedPreferences("prefs",Context.MODE_PRIVATE).edit().putInt("care_selected_day",Math.max(0,Math.min(6,day))).apply();
        if(lastDashboard == null || lastMonth == null) {updateAll(c); return;}
        AppWidgetManager manager=AppWidgetManager.getInstance(c);
        manager.updateAppWidget(new ComponentName(c,WidgetProvider.class),views(c,lastDashboard,lastMonth));
    }

    static void moveCareWeek(Context c, int amount) {
        android.content.SharedPreferences p=c.getSharedPreferences("prefs",Context.MODE_PRIVATE);
        int weekday=p.getInt("care_selected_day",(Calendar.getInstance().get(Calendar.DAY_OF_WEEK)+5)%7)+amount;
        int week=p.getInt("care_week_offset",0);
        if(weekday<0){weekday=6;week--;}else if(weekday>6){weekday=0;week++;}
        p.edit().putInt("care_week_offset",week).putInt("care_selected_day",weekday).apply();
        if(lastDashboard!=null&&lastMonth!=null&&careWeekStart(c).get(Calendar.DAY_OF_YEAR)==lastDashboard.careStart.get(Calendar.DAY_OF_YEAR)&&careWeekStart(c).get(Calendar.YEAR)==lastDashboard.careStart.get(Calendar.YEAR)){
            AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c,WidgetProvider.class),views(c,lastDashboard,lastMonth));
        }else updateAll(c);
    }

    private static JSONObject request(String token, String method, String url, JSONObject body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestMethod(method);
        h.setRequestProperty("Authorization", "Bearer " + token);
        h.setRequestProperty("Notion-Version", "2022-06-28");
        h.setRequestProperty("Content-Type", "application/json");
        h.setConnectTimeout(10000); h.setReadTimeout(15000);
        if (body != null) {
            h.setDoOutput(true);
            try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        }
        int code = h.getResponseCode();
        BufferedReader r = new BufferedReader(new InputStreamReader(code < 400 ? h.getInputStream() : h.getErrorStream()));
        StringBuilder s = new StringBuilder(); String line;
        while ((line = r.readLine()) != null) s.append(line);
        if (code >= 400) throw new Exception(s.toString());
        return new JSONObject(s.toString());
    }

    static final class Dashboard {String notes="";
        Calendar careStart;
        Map<String, NotionClient.CareEntry> care = new HashMap<>();
        String careError = "", routineError = "";
        List<Event> events = new ArrayList<>(), todos = new ArrayList<>(), memos = new ArrayList<>(), routines = new ArrayList<>(); String error = "", money = "", brain = "", todosDay=""; int wishes = 0;
    }
    static final class Event {
        final String id, title, date, color; final boolean done;
        Event(String id, String title, String date, boolean done) { this(id,title,date,done,"기본"); }
        Event(String id,String title,String date,boolean done,String color){this.id=id;this.title=title;this.date=date;this.done=done;this.color=color; }
    }
}



