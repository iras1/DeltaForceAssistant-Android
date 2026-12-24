package local.delta.collector;

import android.content.*;
import android.widget.*;
import java.util.*;

final class Profiles {
    static SharedPreferences index(Context c){return c.getSharedPreferences("profile_index",0);}
    static String id(Context c){return index(c).getString("active","legacy");}
    static SharedPreferences prefs(Context c,String id){
        return c.getSharedPreferences(ProfileQueue.file("Main",id),0);
    }
    static SharedPreferences current(Context c){return prefs(c,id(c));}
    static List<String> ids(Context c){
        return Arrays.asList(index(c).getString("ids","legacy").split(","));
    }
    static String name(Main a){return label(a,a.profileId());}
    static String label(Context c,String id){
        SharedPreferences p=prefs(c,id);
        int n=p.getBoolean("visualPicker",false)?p.getInt("pickerOrdinal",1):index(c).getInt("order."+id,1);
        return "三角洲行动 · "+HomePanel.number(Math.max(1,n));
    }
    static List<String> visible(Main a){
        String active=a.profileId();
        List<String> one=Collections.singletonList(active);
        String selection=index(a).getString("enabled","");
        if(selection.isEmpty())return one;
        List<String> list=new ArrayList<>(Arrays.asList(selection.split(",")));
        if(!list.contains(active) || list.size()<2)return one;
        for(String id:list){
            SharedPreferences p=prefs(a,id);
            if(!valid(p))return one;
            if(!a.taskActive() && !p.getBoolean("visualPicker",false) && a.catalog.missing(p.getString("entry","")))return one;
        }
        return list;
    }
    static boolean selected(Main a,String key){
        if(key.isEmpty())return false;
        for(String id:visible(a)){
            SharedPreferences p=prefs(a,id);
            if(key.equals(target(p)) && key.equals(p.getString("boundTarget",key)))return true;
        }
        return false;
    }
    private static String find(Main a,String key){
        for(String id:ids(a)){
            SharedPreferences p=prefs(a,id);
            if(key.equals(p.getString("boundTarget",target(p))))return id;
        }
        return null;
    }
    static void rememberOrder(Main a,String key,int order){
        String id=find(a,key);
        if(id!=null && index(a).getInt("order."+id,0)!=order)
            index(a).edit().putInt("order."+id,order).apply();
    }
    static void toggle(Main a,ProfileEntries.Entry item,int order,boolean on){
        select(a,item,order,on,false);
    }
    static void select(Main a,ProfileEntries.Entry item,int order,boolean on,boolean only){
        if(!a.canChangeEntry())return;
        SharedPreferences idx=index(a), current=a.getPreferences(0);
        List<String> selected=new ArrayList<>(visible(a));
        int before=selected.size();
        String active=a.profileId(),id=find(a,item.key);
        SharedPreferences.Editor edit=idx.edit();
        if(on){
            String key=target(current);
            if(only)selected.clear();
            if(key.isEmpty() || !key.equals(current.getString("boundTarget",key))){
                selected.clear();
                if(id==null && !current.contains("boundTarget"))id=active;
            }else if(!bind(current)){a.msg("保存入口失败");return;}
            if(id==null){
                id=UUID.randomUUID().toString();
                edit.putString("ids",String.join(",",ids(a))+","+id);
            }
            SharedPreferences p=prefs(a,id);
            if(!item.save(p)){a.msg("保存入口失败");return;}
            p.edit().remove("confirmDirect").apply();
            edit.putInt("order."+id,order);
            if(!selected.contains(id))selected.add(id);
        }else{
            if(selected.size()==1){a.msg("请先开启另一个入口");return;}
            selected.remove(id);
        }
        final String changed=id;
        selected.sort(Comparator.comparingInt(x->x.equals(changed)?order:idx.getInt("order."+x,1)));
        edit.putString("enabled",String.join(",",selected)).apply();
        if(!selected.contains(active))a.selectProfile(selected.get(0));
        else{
            a.entry=current.getString("entry","");
            a.desk.home.refresh();
        }
        if(before<2 && selected.size()>1)
            Toast.makeText(a,"已启用多分身托管",Toast.LENGTH_SHORT).show();
    }
    static String target(SharedPreferences p){
        String entry=p.getString("entry","");
        if(!entry.startsWith(GuidePolicy.GAME+"/") || !p.getBoolean("visualPicker",false)){
            if(p.getBoolean("confirmDirect",false))return "";
            return ProfileEntries.direct(entry);
        }
        int count=p.getInt("pickerCount",0), ordinal=p.getInt("pickerOrdinal",0);
        String signature=p.getString("pickerSignature","");
        return ProfileEntries.picker(count,signature,ordinal);
    }
    static boolean valid(SharedPreferences p){
        String key=target(p);
        return !key.isEmpty() && key.equals(p.getString("boundTarget",""));
    }
    static boolean ready(SharedPreferences p){
        return valid(p);
    }
    static boolean bindCurrent(Main app,SharedPreferences p){
        if(p!=app.getPreferences(0))return false;
        String key=target(p);
        if(key.isEmpty())return false;
        for(String id:ids(app)){
            if(id.equals(app.profileId()))continue;
            SharedPreferences other=prefs(app,id);
            if(key.equals(other.getString("boundTarget","")))return false;
        }
        return bind(p);
    }
    private static boolean bind(SharedPreferences p){
        String value=target(p);
        if(value.isEmpty())return false;
        if(p.contains("boundTarget"))return valid(p);
        return p.edit().putString("boundTarget",value).commit();
    }
    static long allowed(SharedPreferences p,long time){
        return TaskPlan.autoSchedule(p).next(time);
    }
    static final class Next {
        final String id;
        final long time;
        Next(String id,long time){this.id=id;this.time=time;}
    }
    static Next next(Context context,String previous){
        List<String> ids=Profiles.ids(context);
        Map<String,Long> due=new HashMap<>();
        long now=System.currentTimeMillis();
        for(String id:ids){
            SharedPreferences p=Profiles.prefs(context,id);
            long at=p.getLong("rotationDue",0);
            if(at<=0)continue;
            try{
                if(!Profiles.ready(p))throw new IllegalStateException();
                long allowed=Profiles.allowed(p,Math.max(now,at));
                if(allowed==Long.MAX_VALUE)throw new IllegalStateException();
                due.put(id,allowed);
            }catch(RuntimeException invalid){
                p.edit().remove("rotationDue").putString("rotationStatus","暂停 · 请核实").apply();
            }
        }
        String next=ProfileQueue.choose(ids,due,previous,now);
        return next==null?null:new Next(next,due.get(next));
    }
    static String summary(SharedPreferences p){
        TaskPlan plan=new TaskPlan(p);
        if(plan.mode!=TaskPlan.TIMER)return TaskPlan.MODES[plan.mode];
        if(!plan.error().isEmpty())return plan.error();
        StringJoiner days=new StringJoiner("、"),times=new StringJoiner("、");
        for(int i=0;i<7;i++)if((plan.days&(1<<i))!=0)days.add("一二三四五六日".substring(i,i+1));
        for(int t:plan.times)times.add(plan.format(t));
        return (plan.days==127?"每天":"周"+days)+" · "+
                (plan.interval?"每 "+plan.minutes+" 分钟":times.toString());
    }
    static int choice(SharedPreferences index,String id,SharedPreferences profile){
        int fallback=TaskPlan.mode(profile)==TaskPlan.TIMER?TaskPlan.TIMER:TaskPlan.AUTO;
        return index.getInt("mode."+id,fallback);
    }
    static String planLabel(Main a,List<String> ids){
        SharedPreferences idx=index(a);
        if(ids.size()==1)return TaskPlan.MODES[TaskPlan.mode(prefs(a,ids.get(0)))];
        if(idx.getInt("multiTab",TaskPlan.ONCE)==TaskPlan.ONCE)return TaskPlan.MODES[TaskPlan.ONCE];
        int auto=0,timer=0;
        for(String id:ids){
            if(a.taskActive() && !a.hasWork(id))continue;
            int chosen=choice(idx,id,prefs(a,id));
            if(chosen==TaskPlan.AUTO)auto++;
            if(chosen==TaskPlan.TIMER)timer++;
        }
        return "循环 "+auto+" · 定时 "+timer;
    }
    static void prepare(Main a,List<String> list){
        SharedPreferences idx=index(a);
        boolean once=idx.getInt("multiTab",TaskPlan.ONCE)==TaskPlan.ONCE;
        Map<String,Integer> modes=new HashMap<>();
        long now=System.currentTimeMillis();
        Set<String> targets=new HashSet<>();
        String family=null;
        Map<String,Long> due=new LinkedHashMap<>();
        for(String id:list){
            SharedPreferences p=prefs(a,id);
            int mode=once?TaskPlan.ONCE:choice(idx,id,p);
            if(!once && mode==TaskPlan.ONCE)continue;
            modes.put(id,mode);
            String key=target(p);
            if(key.isEmpty() || !key.equals(p.getString("boundTarget",key)) || !targets.add(key))
                throw new IllegalArgumentException(label(a,id)+" · 请检查入口是否已确认、重复或变更");
            for(String other:ids(a)){
                if(id.equals(other))continue;
                SharedPreferences existing=prefs(a,other);
                if(key.equals(existing.getString("boundTarget","")))
                    throw new IllegalArgumentException("入口已绑定，请检查 "+label(a,other));
            }
            String type=key.substring(0,key.lastIndexOf(':'));
            if(family!=null && !family.equals(type))
                throw new IllegalArgumentException("请统一使用直启或同一组兼容模式入口");
            family=type;
            TaskPlan plan=new TaskPlan(p);
            plan.mode=mode;
            if(!plan.error().isEmpty())throw new IllegalArgumentException(label(a,id)+" · "+plan.error());
            long time=plan.mode==TaskPlan.TIMER?plan.next(now,0,java.time.ZoneId.systemDefault()):now;
            due.put(id,time);
        }
        if(due.isEmpty())throw new IllegalArgumentException("请在任务计划中至少开启一个分身");
        for(String id:ids(a)){
            SharedPreferences p=prefs(a,id);
            SharedPreferences.Editor edit=p.edit().remove("rotationDue").remove("patrolRetryReason");
            if(!due.containsKey(id))edit.remove("rotationStatus");
            if(due.containsKey(id))edit.putInt("taskMode",modes.get(id)).putString("boundTarget",target(p)).putLong("rotationDue",due.get(id))
                    .putString("rotationStatus","排队中");
            if(!edit.commit())throw new IllegalStateException("计划保存失败");
        }
    }
}
