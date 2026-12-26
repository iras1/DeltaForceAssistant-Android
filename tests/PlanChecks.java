package local.delta.collector;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.time.*;
import java.util.*;
import org.json.JSONObject;

/** Android runtime checks with isolated, in-memory preferences. Never opens the game. */
public final class PlanChecks {
    private static int checks;
    private static void check(boolean ok){if(!ok)throw new AssertionError("case "+(checks+1));checks++;}
    static long ms(String s){return Instant.parse(s+"Z").toEpochMilli();}
    static void checkTaskMessages(SharedPreferences p)throws Exception{
        RunLog log=new RunLog(p);
        check(log.text().isEmpty());
        log.add("12-14 09:00:00","第一轮结束");
        log.save();
        log=new RunLog(p);
        check(log.text().contains("第一轮结束"));
        log.add("12-14 09:01:00","第二轮开始");
        String reason="工作台：仓库空间不足";
        String failure="已暂停："+reason+"\n技术中心 制造中 05:02:01";
        log.add("12-14 09:02:00",failure);
        log.save();
        log=new RunLog(p);
        check(log.text().contains("第二轮开始") && log.text().contains("第一轮结束"));
        android.text.Spanned styled=(android.text.Spanned)log.styled(1,2,3);
        android.text.style.ForegroundColorSpan[] colors=styled.getSpans(0,styled.length(),android.text.style.ForegroundColorSpan.class);
        int red=0;
        for(android.text.style.ForegroundColorSpan span:colors)if(span.getForegroundColor()==2){
            red++;
            check(log.text().substring(styled.getSpanStart(span),styled.getSpanEnd(span)).equals("已暂停："+reason));
        }
        check(red==1);
        int generation=log.generation();
        log.reset();
        check(log.generation()!=generation && log.text().isEmpty() && new RunLog(p).text().isEmpty());
        log.add("12-14 10:00:00","任务已停止");
        log.save();
        check(new RunLog(p).text().contains("任务已停止"));
        log.reset();
        check(Webhook.failureMessage(failure).equals("任务异常\n"+reason));
        check(Webhook.failureMessage("已暂停：未确认制造总览").equals("任务异常\n未确认制造总览"));
        long now=1700000000000L;
        check(new StationStatus(p,"game",0,now).status.equals("待同步"));
        p.edit().putLong("end0",now+18121000).putString(StationStatus.itemKey("game",0),"产物甲")
            .putString("state1","未解锁").putString("state2","空闲").putString(StationStatus.itemKey("game",2),"")
            .putString("state3","已领取").putString("recipe3","产物乙").putInt("manualLevel:3",2).apply();
        RecipeAccess.exclude(p,"game",2,3,"产物乙");
        String summary=StationStatus.summary(p,"game",new String[]{"技术中心","工作台","制药台","防具台"},now);
        check(summary.equals("成功完成一轮收菜\n技术中心：产物甲 · 制造中，剩余 05:02:01\n工作台：未解锁\n制药台：空闲\n防具台：产物乙 · 无法制造"));
        check(Webhook.payload("oapi.dingtalk.com",summary).getJSONObject("text").getString("content").equals("【特勤处助手】"+summary));
        check(Webhook.payload("open.feishu.cn",Webhook.failureMessage(failure)).getJSONObject("content").getString("text").equals("【特勤处助手】任务异常\n"+reason));
        check(Webhook.payload("example.org",summary).getString("text").endsWith(summary));
        StationStatus done=new StationStatus(p,"game",0,now+18121000);
        check(!done.running && done.warning && done.status.equals("待确认领取"));
        for(String key:p.getAll().keySet())p.edit().remove(key).apply();
    }
    private static void checkExclusions(SharedPreferences prefs){
        int before=checks;
        TaskPlan plan=new TaskPlan(prefs);
        check(!plan.exclude && plan.exclusions.isEmpty());
        plan.mode=TaskPlan.AUTO;plan.exclude=true;
        check(!plan.error().isEmpty());
        plan.exclusions.add("22:00-08:00");
        plan.exclusions.add("07:30-09:00");
        plan.exclusions.add("09:00-09:15");
        plan.exclusions.add("12:00-13:00");
        check(plan.error().isEmpty());
        plan.save(prefs.edit());
        TaskPlan copy=new TaskPlan(prefs);
        check(copy.exclude && copy.exclusions.equals(plan.exclusions));
        DailyExclusions d=TaskPlan.autoSchedule(prefs);
        long day=ms("2026-12-14T00:00:00");
        for(int i=0;i<1440;i++){
            long target=day+i*60000L+59999;
            int end=i<555?555:i>=1320?1440+555:i>=720 && i<780?780:-1;
            check(d.next(target,ZoneOffset.UTC)==(end<0?target:day+end*60000L));
        }
        check(d.next(day+1320*60000L,ZoneOffset.UTC)==day+1995*60000L);
        check(d.next(day+555*60000L,ZoneOffset.UTC)==day+555*60000L);
        check(d.next(ms("2026-12-14T04:20:00"),ZoneId.of("Asia/Shanghai"))==ms("2026-12-14T05:00:00"));
        check(d.next(day+LoginTiming.delay(12*3600000,90,true),ZoneOffset.UTC)==day+13*3600000L);
        check(d.next(day+LoginTiming.delay(12*3600000,90,false),ZoneOffset.UTC)==day+12*3600000L-90000);
        plan.exclude=false;
        plan.save(prefs.edit());
        check(TaskPlan.autoSchedule(prefs).next(day)==day && new TaskPlan(prefs).exclusions.size()==4);
        plan.exclude=true;plan.save(prefs.edit());
        for(int mode:new int[]{TaskPlan.ONCE,TaskPlan.TIMER}){
            plan.mode=mode;plan.save(prefs.edit());
            check(plan.schedule()==DailyExclusions.OFF && TaskPlan.autoSchedule(prefs)==DailyExclusions.OFF);
        }
        plan.mode=TaskPlan.AUTO;
        plan.exclusions.add("09:15-22:00");
        check(!plan.error().isEmpty() && plan.schedule().next(day)==Long.MAX_VALUE);
        for(String bad:new String[]{"00:00-00:00","24:00-01:10","10:60-12:00","broken"})
            check(!new DailyExclusions(Collections.singleton(bad)).error.isEmpty());
        DailyExclusions dst=new DailyExclusions(Collections.singleton("01:30-02:30"));
        ZoneId zone=ZoneId.of("America/New_York");
        check(dst.next(ms("2025-03-09T06:45:00"),zone)==ms("2025-03-09T07:00:00"));
        check(dst.next(ms("2025-11-02T05:45:00"),zone)==ms("2025-11-02T06:00:00"));
        check(dst.next(ms("2025-11-02T06:45:00"),zone)==ms("2025-11-02T07:30:00"));
        for(String key:prefs.getAll().keySet())prefs.edit().remove(key).apply();
        System.out.println("PASS "+(checks-before)+" exclusion checks");
    }
    public static void main(String[] args)throws Exception{
        check(ControlAccess.managerAction(false,true,false)==ControlAccess.ManagerAction.INSTALL);
        check(ControlAccess.managerAction(false,false,false)==ControlAccess.ManagerAction.INSTALL);
        check(ControlAccess.managerAction(false,true,true)==ControlAccess.ManagerAction.AUTHORIZE);
        check(ControlAccess.managerAction(true,false,false)==ControlAccess.ManagerAction.OPEN);
        check(ControlAccess.managerAction(true,true,false)==ControlAccess.ManagerAction.AUTHORIZE);
        check(ControlAccess.managerAction(true,true,true)==ControlAccess.ManagerAction.AUTHORIZE);
        check(ControlAccess.resolve(false,false,false,false)==ControlAccess.OFFLINE);
        check(ControlAccess.resolve(false,false,true,false)==ControlAccess.NONE);
        ControlAccess shizuku=ControlAccess.resolve(false,false,true,true);
        check(shizuku==ControlAccess.SHIZUKU && shizuku.rootAction.equals("可选") && shizuku.shizukuAction.isEmpty());
        ControlAccess root=ControlAccess.resolve(true,true,true,true);
        check(root==ControlAccess.ROOT && root.shizukuAction.equals("可选") && root.rootAction.isEmpty());
        check(ControlAccess.resolve(true,true,false,false)==ControlAccess.ROOT);
        check(ControlAccess.resolve(true,false,true,true)==ControlAccess.VERIFY_ROOT);
        check(ControlAccess.resolve(true,false,true,false)==ControlAccess.VERIFY_ONLY);
        check(ControlAccess.resolve(true,false,false,false)==ControlAccess.VERIFY_OFFLINE);
        check(LoginTiming.parse("0")==0 && LoginTiming.parse("3600")==3600);
        for(String bad:new String[]{"","-1","1.5","3601","2147483648"})check(LoginTiming.parse(bad)<0);
        check(LoginTiming.delay(200000,150,false)==50000);
        check(LoginTiming.delay(200000,150,true)==350000);
        check(LoginTiming.delay(200000,0,true)==200000);
        check(LoginTiming.delay(60000,150,false)==60000);
        check(LoginTiming.delay(-1000,0,false)>0);
        check(LoginTiming.canClose(0,Long.MAX_VALUE));
        check(!LoginTiming.canClose(10,12000));
        check(LoginTiming.canClose(5,30000));
        android.graphics.Bitmap testFrame=android.graphics.Bitmap.createBitmap(16,9,android.graphics.Bitmap.Config.ARGB_8888);
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        new FeedbackReport(testFrame,"测试反馈","停止步骤 · 正在检查工作台").write(out);
        try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(out.toByteArray()))){
            check(zip.getNextEntry().getName().equals("feedback.txt"));
            check(zip.getNextEntry().getName().equals("steps.log"));
            check(new java.io.BufferedReader(new java.io.InputStreamReader(zip,"UTF-8")).readLine().equals("停止步骤 · 正在检查工作台"));
            check(zip.getNextEntry().getName().equals("screen.png"));
            check(android.graphics.BitmapFactory.decodeStream(zip).getWidth()==16);
            check(zip.getNextEntry()==null);
        }
        out.reset();
        new FeedbackReport(null,"仅文字","").write(out);
        try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(out.toByteArray()))){
            check(zip.getNextEntry().getName().equals("feedback.txt") && zip.getNextEntry()==null);
        }
        RoundLockPolicy lock=new RoundLockPolicy();
        lock.start(false);
        check(!lock.shouldLock(false,false,false,60000));
        check(lock.shouldLock(true,false,false,Long.MAX_VALUE));
        check(!lock.shouldLock(true,true,false,60000));
        check(!lock.shouldLock(true,false,true,60000));
        check(!lock.shouldLock(true,false,false,3000));
        lock.interacted();
        check(!lock.shouldLock(true,false,false,60000));
        lock.start(true);
        check(!lock.shouldLock(true,false,false,60000));
        lock.start(false);
        check(lock.shouldLock(true,false,false,60000));
        check(LoginTiming.needsRecheck(false,"不进行制造","未解锁"));
        check(LoginTiming.needsRecheck(true,"","未解锁"));
        check(LoginTiming.needsRecheck(false,"最高时薪","未解锁"));
        check(!LoginTiming.needsRecheck(false,"不进行制造","空闲"));
        check(!LoginTiming.needsRecheck(false,"","已领取"));
        TaskPlan p=new TaskPlan();
        p.mode=TaskPlan.TIMER;p.days=1;
        check(!p.error().isEmpty());
        p.times.add(480);p.times.add(630);
        long monday=ms("2026-12-14T08:00:00");
        check(p.next(monday-1,0,ZoneOffset.UTC)==monday);
        check(p.next(monday,0,ZoneOffset.UTC)==monday+9000000);
        check(p.next(monday+9000000,0,ZoneOffset.UTC)==monday+604800000);
        p.interval=true;p.minutes=0;
        check(!p.error().isEmpty());
        p.minutes=15;
        check(p.next(monday,0,ZoneOffset.UTC)==monday+900000);
        check(p.next(monday+1999000,monday,ZoneOffset.UTC)==monday+2700000);
        check(p.next(ms("2026-12-13T23:55:00"),0,ZoneOffset.UTC)==ms("2026-12-14T00:10:00"));
        p.days=0;check(!p.error().isEmpty());
        Production.Queue q=new Production.Queue();
        check(q.recipe().equals(Production.NONE));
        q.rows.add(new Production.Entry("A",2));q.rows.add(new Production.Entry("B",1));
        q.loop=true;q.advance();check(q.current().left==1);
        q.advance();check(q.current().name.equals("B") && q.rows.size()==2);
        q=Production.Queue.read(new JSONObject().put("batch1",q.encode()),1);
        q.advance();check(q.current().left==2 && q.rows.get(1).left==1);
        q.advance();q.advance();q.loop=false;q.reset();check(q.rows.get(0).left==2);
        q.advance();q.advance();check(q.rows.size()==1 && q.recipe().equals("B"));
        q.advance();check(q.rows.isEmpty());
        q.rows.add(new Production.Entry("A",0));q.advance();check(q.recipe().equals("A"));
        q.rows.clear();q.rows.add(new Production.Entry(Production.TOP,2));
        Map<String,String> map=new HashMap<>();
        Map<String,Object> fields=new HashMap<>();
        SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(PlanChecks.class.getClassLoader(),
                new Class[]{SharedPreferences.class,SharedPreferences.Editor.class},(proxy,m,a)->{
                    switch(m.getName()){
                        case "contains":return fields.containsKey(a[0]) || map.containsKey(a[0]);
                        case "getLong":case "getInt":case "getBoolean":case "getStringSet":return fields.getOrDefault(a[0],a[1]);
                        case "putLong":case "putInt":case "putBoolean":case "putStringSet":fields.put((String)a[0],a[1]);return proxy;
                        case "getString":return map.getOrDefault(a[0],(String)a[1]);
                        case "edit":return proxy;
                        case "putString":map.put((String)a[0],(String)a[1]);return proxy;
                        case "getAll":Map<String,Object> all=new HashMap<>(fields);all.putAll(map);return all;
                        case "remove":map.remove(a[0]);fields.remove(a[0]);return proxy;
                        case "commit":return true;
                        case "apply":return null;
                        default:throw new UnsupportedOperationException(m.getName());
                    }
                });
        checkExclusions(prefs);
        check(!new LoginTiming(prefs).late && new LoginTiming(prefs).seconds==10);
        fields.put("lead",30);
        check(new LoginTiming(prefs).seconds==30);
        fields.put("lead",150);
        fields.put("loginLate",true);
        check(new LoginTiming(prefs).late && new LoginTiming(prefs).seconds==150);
        fields.remove("lead");fields.remove("loginLate");
        for(String invalid:Arrays.asList(null,"","未解锁","等级3解锁","Lv.0","Lv.4","Lv.12","1:","Lv.2 30")){
            StationLevel.Reading unchanged=new StationLevel.Reading(3);
            check(unchanged.accept(invalid) && unchanged.level==3);
        }
        StationLevel.Reading same=new StationLevel.Reading(2);
        check(same.accept("Lv.2") && same.level==2);
        StationLevel.Reading uncertain=new StationLevel.Reading(3);
        check(!uncertain.accept("Lv.2") && uncertain.accept("Lv.1") && uncertain.level==3);
        StationLevel.Reading missing=new StationLevel.Reading(3);
        check(!missing.accept("Lv.1") && missing.accept("") && missing.level==3);
        for(int actual=1;actual<=3;actual++){
            int before=actual==3?1:3;
            StationLevel.Reading scan=new StationLevel.Reading(before);
            check(!scan.accept("Lv."+actual) && scan.level==before);
            check(scan.accept("Lv"+actual) && scan.level==actual);
        }
        check(StationLevel.lockedAction("等级2解锁") && StationLevel.lockedAction("等级3解锁"));
        check(StationLevel.lockedAction("等级解锁") && StationLevel.lockedAction("等级不足"));
        check(!StationLevel.lockedAction("前往查看") && !StationLevel.lockedAction("已解锁") && !StationLevel.lockedAction("等级"));
        prefs.edit().putInt("stationLevel:game:3",1)
                .putStringSet(StationLevel.tier(3,2),Collections.singleton("A"))
                .putStringSet(StationLevel.tier(3,3),Collections.singleton("B")).apply();
        for(int i=0;i<4;i++)check(StationLevel.current(prefs,i)==3);
        List<String> order=Arrays.asList("B","A","C");
        check(RecipeAccess.remaining(prefs,"game",3,3,order).equals(order));
        StationLevel.markLocked(prefs,"game",3,"B");
        StationStatus failedStation=new StationStatus(prefs,"game",3,0);
        check(failedStation.warning && failedStation.status.equals("未解锁") && failedStation.item.equals("B"));
        check(!RecipeAccess.blocked(prefs,"game",3,3,"B"));
        check(LoginTiming.needsRecheck(false,"B",StationLevel.LOCKED));
        String[] sites={"甲","乙","丙","丁"};
        StationLevel.markLocked(prefs,"game",0,"物品甲");
        prefs.edit().putString("state1","空闲").putLong("end2",120000L).apply();
        String partial=StationStatus.summary(prefs,"game",sites,0);
        check(partial.startsWith("任务异常\n") && !partial.contains("成功完成") && !partial.contains("已暂停"));
        check(partial.contains("甲：物品甲 · 未解锁") && partial.contains("乙：空闲") && partial.contains("丙：制造中，剩余 00:02:00") && partial.contains("丁：B · 未解锁"));
        RunLog skipLog=new RunLog(prefs);
        skipLog.add("12-15 10:20:30",StationLevel.skipMessage("甲","物品甲"));
        android.text.Spanned formatted=(android.text.Spanned)skipLog.styled(1,2,3);
        int at=formatted.toString().indexOf("等级不足");
        check(formatted.getSpans(at,at+1,android.text.style.ForegroundColorSpan.class)[0].getForegroundColor()==3);
        prefs.edit().putString("state0","未解锁").apply();
        StationLevel.choose(prefs,"game",3,2);
        check(!StationStatus.hasLevelSkip(prefs,4));
        check(StationLevel.current(prefs,3)==2 && StationLevel.current(prefs,0)==3);
        check(!new StationStatus(prefs,"game",3,0).warning);
        check(RecipeAccess.remaining(prefs,"game",2,3,order).equals(Arrays.asList("A","C")));
        StationLevel.choose(prefs,"game",3,1);
        check(RecipeAccess.remaining(prefs,"game",1,3,order).equals(Collections.singletonList("C")));
        RecipeAccess.reset(prefs);
        check(StationLevel.current(prefs,3)==1);
        fields.clear();map.clear();
        checkTaskMessages(prefs);
        LoginTiming timingDefaults=new LoginTiming(prefs);
        check(timingDefaults.autoClose && timingDefaults.closeSeconds==5);
        check(!LoginTiming.canClose(timingDefaults.closeSeconds,8000));
        check(LoginTiming.canClose(timingDefaults.closeSeconds,8001));
        prefs.edit().putBoolean("closeGameAfterRound",false).putInt("closeSeconds",0).apply();
        LoginTiming savedTiming=new LoginTiming(prefs);
        check(!savedTiming.autoClose && savedTiming.closeSeconds==0);
        prefs.edit().remove("closeGameAfterRound").remove("closeSeconds").apply();
        StationBudget defaults=new StationBudget(prefs);
        check(!defaults.limited && defaults.reserve(0,1));
        prefs.edit().putBoolean("budgetLimited",true).apply();
        check(!new StationBudget(prefs).reserve(0,1));
        prefs.edit().putLong("budget",11).apply();
        StationBudget caps=new StationBudget(prefs);
        check(caps.left(0)==3 && caps.left(1)==3 && caps.left(2)==3 && caps.left(3)==2);
        check(!caps.reserve(3,3) && caps.left(3)==2);
        check(caps.reserve(0,3) && !caps.reserve(0,1) && caps.left(1)==3);
        prefs.edit().putLong(StationBudget.key(1),9999999).putLong(StationBudget.key(2),0).apply();
        caps=new StationBudget(prefs);
        check(caps.left(0)==3 && caps.reserve(1,9999999) && !caps.reserve(2,1));
        check(StationBudget.parse("0")==0 && StationBudget.parse("9999999")==9999999);
        check(StationBudget.parse("")<0 && StationBudget.parse("-1")<0 && StationBudget.parse("10000000")<0);
        prefs.edit().putBoolean("budgetLimited",false).apply();
        check(new StationBudget(prefs).reserve(2,10000000));
        prefs.edit().remove("budget").remove("budgetLimited").remove(StationBudget.key(1)).remove(StationBudget.key(2)).apply();
        map.put(Production.SAVED,new JSONObject().put("check",new JSONObject()
                .put("batchMode",true).put("batch1",q.encode())).toString());
        map.put(Production.ACTIVE,"check");
        String ding="oapi.dingtalk.com";
        check(Webhook.payload(ding,Webhook.TEST).getJSONObject("text").getString("content").contains("特勤处"));
        check(Webhook.payload(ding,"仓库空间不足").getJSONObject("text").getString("content").contains("特勤处"));
        check(Webhook.accepted(ding,"{'errcode':0}"));
        check(!Webhook.accepted(ding,"{'errcode':310000}") && !Webhook.accepted(ding,"{}"));
        check(!Webhook.valid("http://example.org/") && Webhook.valid("https://example.org/"));
        List<String> bundled=Arrays.asList("常驻B","限时","常驻A");
        check(Arrays.asList(RecipeAccess.catalog(prefs,0,bundled)).equals(bundled));
        prefs.edit().putStringSet("marketRecipes:0",new HashSet<>(Arrays.asList("常驻A","常驻B","新增"))).apply();
        check(Arrays.asList(RecipeAccess.catalog(prefs,0,bundled)).equals(Arrays.asList("常驻B","常驻A","新增")));
        check(Arrays.asList(RecipeAccess.catalog(prefs,1,bundled)).equals(bundled));
        prefs.edit().putStringSet("marketRecipes:0",new HashSet<>(Arrays.asList("常驻A","限时"))).apply();
        check(Arrays.asList(RecipeAccess.catalog(prefs,0,bundled)).equals(Arrays.asList("限时","常驻A")));
        check(RecipeAccess.restricted("前往查看"));
        check(!RecipeAccess.restricted("达到指定阶段可生产"));
        check(!RecipeAccess.restricted("生产"));
        String hvk="HVK旋风强化导气",stock="骨架狙击枪托";
        List<String> ranking=Arrays.asList(hvk,stock);
        check(RecipeAccess.restricted("无法制造") && RecipeAccess.restricted("等级不足") && RecipeAccess.restricted("未解锁"));
        check(!RecipeAccess.restricted("补齐材料") && !RecipeAccess.restricted("开始制造"));
        RecipeAccess.exclude(prefs,"game",2,0,hvk);
        check(RecipeAccess.remaining(prefs,"game",2,0,ranking).equals(Collections.singletonList(stock)));
        check(RecipeAccess.blocked(prefs,"game",2,0,hvk));
        check(!RecipeAccess.blocked(prefs,"game",3,0,hvk));
        check(!RecipeAccess.blocked(prefs,"game",2,1,hvk));
        check(!RecipeAccess.blocked(prefs,"other",2,0,hvk));
        List<String> labels=Arrays.asList("最高时薪",hvk,stock,"其他配方");
        List<Integer> visible=new ArrayList<>(Arrays.asList(0,1,2,3));
        check(RecipeAccess.moveBlockedLast(prefs,"game",2,0,labels,1,visible)==3);
        check(visible.equals(Arrays.asList(0,2,3,1)));
        visible=new ArrayList<>(Collections.singletonList(1));
        check(RecipeAccess.moveBlockedLast(prefs,"game",2,0,labels,1,visible)==0 && visible.equals(Collections.singletonList(1)));
        RecipeAccess.exclude(prefs,"game",2,0,stock);
        visible=new ArrayList<>(Arrays.asList(1,2,3));
        check(RecipeAccess.moveBlockedLast(prefs,"game",2,0,labels,1,visible)==1 && visible.equals(Arrays.asList(3,1,2)));
        check(RecipeAccess.remaining(prefs,"game",2,0,ranking).isEmpty());
        RecipeAccess.reset(prefs);
        visible=new ArrayList<>(Arrays.asList(0,1,2,3));
        check(RecipeAccess.moveBlockedLast(prefs,"game",2,0,labels,1,visible)==4 && visible.equals(Arrays.asList(0,1,2,3)));
        check(RecipeAccess.remaining(prefs,"game",2,0,ranking).equals(ranking));
        check(!RecipeAccess.blocked(prefs,"game",2,0,hvk));
        map.put("taskName","old");
        String saved=map.get(Production.SAVED);
        p.days=127;
        p.save(prefs.edit());
        TaskPlan loaded=new TaskPlan(prefs);
        check(!map.containsKey("taskName") && "check".equals(map.get(Production.ACTIVE)));
        check(saved.equals(map.get(Production.SAVED)));
        check(loaded.mode==TaskPlan.TIMER && loaded.interval && loaded.minutes==15 && loaded.days==127);
        check(loaded.times.equals(p.times));
        check(!WakeSecret.automatic(prefs));
        check(!prefs.contains("patrolUnlock") && WakeSecret.enabled(prefs));
        fields.put("patrolWake",true);
        WakeSecret.retireWakeSwitch(prefs);
        check(!prefs.contains("patrolWake"));
        check(WakeSecret.enabled(prefs));
        fields.put("patrolUnlock",true);
        check(!WakeSecret.automatic(prefs));
        fields.put("wakeMethod",WakeSecret.PIN);
        check(WakeSecret.automatic(prefs));
        fields.put("patrolUnlock",false);
        check(!WakeSecret.enabled(prefs));
        check(!WakeSecret.automatic(prefs));
        fields.put("wakeMethod",WakeSecret.GESTURE);
        fields.put("patrolUnlock",true);
        check(WakeSecret.automatic(prefs));
        // A failed unlock skips a round. Only three in a row switch it off, a success starts over.
        for(boolean unlocked:new boolean[]{false,false,true,false,false}){
            WakeSecret.outcome(prefs,unlocked);
            check(WakeSecret.automatic(prefs));
        }
        WakeSecret.outcome(prefs,false);
        check(!WakeSecret.automatic(prefs) && !prefs.contains("unlockFailures"));
        fields.put("patrolUnlock",true);
        fields.put("patrolWake",false);
        WakeSecret.retireWakeSwitch(prefs);
        check(!prefs.contains("patrolWake") && !prefs.getBoolean("patrolUnlock",true));
        check(!WakeSecret.automatic(prefs));
        map.put("token","current");
        check(!WakeSecret.reserveAttempt(prefs,"previous"));
        check(WakeSecret.reserveAttempt(prefs,"current"));
        check(!WakeSecret.reserveAttempt(prefs,"current"));
        map.put("token","next");
        fields.put("unlockTried",false);
        check(!WakeSecret.reserveAttempt(prefs,"current"));
        check(WakeSecret.reserveAttempt(prefs,"next"));
        String ap="4.6x30mm AP SX",m62="7.62x51mm M62";
        // Different winners of the same hourly queue must never share a tally.
        Production.confirmed(prefs,1,ap,Production.TOP,150,18000L);
        check(Production.TOP.equals(map.get("recipe1")));
        Production.confirmed(prefs,1,m62,Production.TOP,120,null);
        check(Production.NONE.equals(map.get("recipe1")));
        JSONObject starts=Production.counts(prefs).getJSONObject("1");
        check(starts.length()==2 && starts.getLong(ap)==1 && starts.getLong(m62)==1);
        JSONObject first=Production.quantities(prefs).getJSONObject("1");
        check(first.length()==2 && !first.has(Production.TOP));
        check(Production.estimate(first,ap,1).equals("预计产出 150 件"));
        check(Production.estimate(first,m62,1).equals("预计产出 120 件"));
        // A later explicit order for the same product belongs with just that product.
        Production.confirmed(prefs,1,ap,ap,150,20000L);
        starts=Production.counts(prefs).getJSONObject("1");
        check(starts.length()==2 && starts.getLong(ap)==2 && starts.getLong(m62)==1);
        first=Production.quantities(prefs).getJSONObject("1");
        check(first.getJSONObject(ap).getLong("batches")==2);
        check(first.getJSONObject(ap).getLong("net")==38000 && first.getJSONObject(ap).getLong("priced")==2);
        check(!first.getJSONObject(m62).has("net"));
        check(Production.estimate(first,ap,2).equals("预计产出 300 件"));
        check(Production.estimate(first,m62,1).equals("预计产出 120 件"));
        Production.confirmed(prefs,2,"A","A",0,null);
        check(Production.counts(prefs).getJSONObject("2").getLong("A")==1);
        check(!Production.quantities(prefs).has("2"));
        check(Production.estimate(null,"A",1).isEmpty());
        Production.confirmed(prefs,2,"A","A",4,0L);
        check(Production.counts(prefs).getJSONObject("2").getLong("A")==2);
        check(Production.estimate(Production.quantities(prefs).getJSONObject("2"),"A",2).equals("预计产出 4 件（仅 1 次有数量）"));
        String validPlans=map.put(Production.SAVED,"{");
        try{
            Production.confirmed(prefs,0,"B","B",12,-80L);
            throw new AssertionError("corrupt queue went unnoticed");
        }catch(org.json.JSONException expected){
            check(map.get(Production.SAVED).equals("{"));
            check(Production.counts(prefs).getJSONObject("0").getLong("B")==1);
            check(Production.quantities(prefs).getJSONObject("0").getJSONObject("B").getLong("units")==12);
        }
        map.put(Production.SAVED,validPlans);
        Production.clear(prefs);check(Production.counts(prefs).length()==0 && map.containsKey(Production.SAVED));
        check(Production.quantities(prefs).length()==0);
        System.out.println("PASS "+checks+" checks");
    }
}
