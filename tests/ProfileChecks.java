package local.delta.collector;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.time.*;
import java.util.*;

final class ProfileChecks {
    static int count;
    static void check(boolean value){
        if(!value)throw new AssertionError("check "+(count+1));
        count++;
    }
    static SharedPreferences view(Map<String,Object> values){
        return (SharedPreferences)Proxy.newProxyInstance(ProfileChecks.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class,SharedPreferences.Editor.class},(proxy,method,args)->{
                    if(method.getName().equals("edit"))return proxy;
                    if(method.getName().equals("commit"))return true;
                    if(method.getName().equals("apply"))return null;
                    if(method.getName().equals("remove")){values.remove(args[0]);return proxy;}
                    if(method.getName().startsWith("put")){values.put((String)args[0],args[1]);return proxy;}
                    if(method.getName().equals("contains"))return values.containsKey(args[0]);
                    return values.getOrDefault(args[0],args[1]);
                });
    }
    static void entries(){
        String base=GuidePolicy.GAME+"/.Main";
        Map<String,Object> old=new HashMap<>();
        old.put("entry",base);old.put("budget",23L);old.put("included",false);
        SharedPreferences source=view(old);
        Map<String,String> rows=new LinkedHashMap<>();
        Set<String> used=new HashSet<>();
        rows.put(base,"本体");
        check(ProfileEntries.available(source,rows,used).isEmpty());
        for(int id:new int[]{10,128,999,1001})rows.put(base+"@"+id,"分身"+id);
        rows.put(GuidePolicy.GAME+"/.Alias@128","别名");
        Map<String,ProfileEntries.Entry> free=ProfileEntries.available(source,rows,used);
        check(free.size()==4);
        for(ProfileEntries.Entry entry:free.values()){
            Map<String,Object> saved=new HashMap<>();
            check(entry.save(view(saved)));
            check(Profiles.ready(view(saved)) && entry.key.equals(Profiles.target(view(saved))));
            check(!saved.containsKey("budget") && !saved.containsKey("included"));
            used.add(entry.key);
        }
        check(!source.getBoolean("included",true) && old.size()==3);
        check(ProfileEntries.available(source,rows,used).isEmpty());
        used.remove("direct:999");rows.remove(base+"@999");
        check(ProfileEntries.available(source,rows,used).isEmpty());
        old.put("visualPicker",true);old.put("pickerCount",4);old.put("pickerSignature","bb");old.put("pickerOrdinal",2);
        check(ProfileEntries.available(source,rows,used).isEmpty());
        used.clear();used.add("picker:4:bb:3");
        free=ProfileEntries.available(source,rows,used);
        check(free.size()==2 && free.containsKey("picker:4:bb:1") && free.containsKey("picker:4:bb:4"));
        Map<String,Object> output=new HashMap<>();
        check(free.get("picker:4:bb:4").save(view(output)) && Profiles.valid(view(output)));
        old.put("pickerSignature","aa");
        check(ProfileEntries.available(source,rows,used).isEmpty());
        old.clear();old.put("entry","other.app/.Home");
        rows.clear();rows.put("other.app/.Home","原入口");rows.put("other.app/.Home@12","其他入口");
        check(ProfileEntries.available(source,rows,Collections.emptySet()).size()==1);
        old.put("taskMode",TaskPlan.TIMER);old.put("taskInterval",true);old.put("taskMinutes",15);
        check(Profiles.summary(source).contains("15 分钟"));
        old.put("taskInterval",false);old.put("taskTimes",Collections.singleton("545"));
        check(Profiles.summary(source).contains("09:05"));
    }
    static void run(String screen)throws Exception{
        Map<String,Object> a=new HashMap<>(),b=new HashMap<>();
        a.put("runDisplay",screen);
        a.put("entry",GuidePolicy.GAME+"/.Launcher");
        b.put("entry",GuidePolicy.GAME+"/.Launcher@999");
        SharedPreferences first=view(a),second=view(b);
        a.put("boundTarget",Profiles.target(first));b.put("boundTarget",Profiles.target(second));
        check(Profiles.ready(first) && Profiles.ready(second));
        check(!Profiles.target(first).equals(Profiles.target(second)));
        b.put("unsettled","BUY · 0");
        check(Profiles.ready(second) && Profiles.ready(first));
        b.put("entry",a.get("entry"));
        check(!Profiles.ready(second));
        b.put("visualPicker",true);b.put("pickerCount",2);b.put("pickerOrdinal",2);
        b.put("pickerSignature","0");
        check(Profiles.target(second).isEmpty());
        b.put("pickerSignature","abcd");b.put("boundTarget",Profiles.target(second));
        check(Profiles.ready(second));
        b.put("pickerOrdinal",1);check(!Profiles.ready(second));
        b.put("pickerOrdinal",2);b.put("pickerSignature","dcba");check(!Profiles.ready(second));
        a.put("budgetLimited",true);a.put("budget",400L);b.put("budgetLimited",true);b.put("budget",100L);
        check(new StationBudget(first).reserve(0,90) && !new StationBudget(second).reserve(0,90));
        a.put("taskMode",TaskPlan.AUTO);a.put(TaskPlan.EXCLUDE,true);
        a.put(TaskPlan.RANGES,Collections.singleton("23:00-03:00"));
        long now=Instant.parse("2026-12-20T23:45:00Z").toEpochMilli();
        check(Profiles.allowed(first,now)==now+195*60000L);
        check(Profiles.allowed(second,now)==now);
        String entry=first.getString("entry","");
        a.put("haff.v1/"+entry+"/0/0",now+"/49,224K");
        check(HaffBalance.latest(first,entry,now)==null);
        a.put("haff.v1/"+entry+"/0/",now+"/49,224K");
        check("49,224K".equals(HaffBalance.latest(first,entry,now).display));
        check(HaffBalance.latest(second,entry,now)==null);
        check(HaffBalance.latest(first,entry,now-1)==null);
        check(!HaffBalance.label(first,entry,now+300000).contains("已过期"));
        check("49,224K".equals(HaffBalance.latest(first,entry,now+86400000).display));
        b.put("haff.v1/"+entry+"/2/dcba",now+"/156M");
        check("156M".equals(HaffBalance.latest(second,entry,now).display));
        b.put("pickerOrdinal",1);
        check(HaffBalance.latest(second,entry,now)==null);
        check("49,224K".equals(HaffBalance.latest(first,entry,now).display));
        b.put("taskMode",TaskPlan.TIMER);b.put("taskInterval",true);b.put("taskMinutes",30);
        check(new TaskPlan(second).next(now,now-3600000L,ZoneOffset.UTC)==now+1800000L);
        Production.confirmed(first,1,"A","A",150,null);
        check("—".equals(BatchIncome.logTotal(Production.counts(first),Production.quantities(first))));
        Production.confirmed(first,1,"A","A",150,900000L);
        Production.confirmed(first,1,"A","A",0,-5000L);
        Production.confirmed(first,1,"B","B",0,0L);
        Production.confirmed(second,1,"A","A",2,-100L);
        org.json.JSONObject rows=Production.quantities(first).getJSONObject("1");
        check("+89.5万".equals(BatchIncome.logTotal(Production.counts(first),Production.quantities(first))));
        check("预计产出 300 件（仅 2 次有数量）".equals(Production.estimate(rows,"A",3)));
        Production.confirmed(first,0,"A","A",10,8000L);
        Production.confirmed(first,2,"C","C",1,-3000L);
        Production.confirmed(first,3,"D","D",1,1000L);
        check("+90.1万".equals(BatchIncome.logTotal(Production.counts(first),Production.quantities(first))));
        Production.confirmed(first,1,"B","B",0,-901000L);
        check("0".equals(BatchIncome.logTotal(Production.counts(first),Production.quantities(first))));
        org.json.JSONObject oldRows=Production.quantities(first);
        Production.clear(first);
        check(Production.quantities(first).length()==0);
        check("—".equals(BatchIncome.logTotal(Production.counts(first),oldRows)));
        check("−100".equals(BatchIncome.logTotal(Production.counts(second),Production.quantities(second))));
        System.out.println(screen+" profile data checks passed");
    }
    public static void main(String[] args)throws Exception{
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        Map<String,Object> selected=new HashMap<>(),stored=new HashMap<>();
        SharedPreferences index=view(selected),profile=view(stored);
        check(Profiles.choice(index,"a",profile)==TaskPlan.AUTO);
        stored.put("taskMode",TaskPlan.TIMER);
        check(Profiles.choice(index,"b",profile)==TaskPlan.TIMER);
        selected.put("mode.a",TaskPlan.ONCE);
        selected.put("mode.b",TaskPlan.AUTO);
        check(Profiles.choice(index,"a",profile)==TaskPlan.ONCE);
        check(Profiles.choice(index,"b",profile)==TaskPlan.AUTO);
        selected.put("mode.b",TaskPlan.TIMER);
        check(Profiles.choice(index,"b",profile)==TaskPlan.TIMER);
        check(Profiles.choice(index,"a",profile)==TaskPlan.ONCE);
        for(String key:Arrays.asList("Main","secondary_game","run_log",GameSecret.ALIAS)){
            check(ProfileQueue.file(key,"legacy").equals(key));
            check(!ProfileQueue.file(key,"a").equals(ProfileQueue.file(key,"b")));
            check(!ProfileQueue.file(key,"a").equals(key));
        }
        List<String> ids=Arrays.asList("a","b","c");
        Map<String,Long> due=new HashMap<>();
        check(ProfileQueue.choose(ids,due,null,10)==null);
        due.put("a",5L);due.put("b",8L);due.put("c",10L);
        for(int i=0;i<3;i++)check(ProfileQueue.choose(ids,due,ids.get(i),10).equals(ids.get((i+1)%3)));
        due.put("a",Long.MAX_VALUE);due.put("b",20L);due.put("c",15L);
        check(ProfileQueue.choose(ids,due,null,10).equals("c"));
        due.put("b",0L);due.put("c",-1L);check(ProfileQueue.choose(ids,due,null,10)==null);
        entries();
        run("native");
        check(NativeScreen.reason(-7).contains("取图失败"));
        check(NativeScreen.reason(-1).contains("横屏"));
        run("virtual");
        VirtualStart start=new VirtualStart();
        start.opened(100);
        check(start.inspect(101,false)==VirtualStart.WAITING);
        check(start.inspect(101+VirtualStart.WAIT,false)==VirtualStart.WARN);
        check(start.inspect(102+VirtualStart.WAIT,true)==VirtualStart.READY);
        System.out.println(count+" profile checks passed");
    }
}
