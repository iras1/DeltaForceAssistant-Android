package local.delta.collector;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.*;
import org.json.JSONObject;

/** Exercise the lab UI policy and the real production ledger with an in-memory preference store. */
public final class CraftSettingsTest implements CraftSettings.Catalog {
    int checks,changed;
    boolean pricesReady=true;
    final Map<String,Object> data=new HashMap<>();
    final SharedPreferences prefs=(SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{SharedPreferences.class},(proxy,method,args)->{
            String op=method.getName();
            if(op.equals("contains"))return data.containsKey(args[0]);
            if(op.equals("getAll"))return new HashMap<>(data);
            if(op.equals("edit")){
                Map<String,Object> updates=new HashMap<>();
                Set<String> removed=new HashSet<>();
                return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{SharedPreferences.Editor.class},
                    (editor,action,params)->{
                        if(action.getName().equals("apply")){for(String key:removed)data.remove(key);data.putAll(updates);return null;}
                        if(action.getName().equals("remove")){
                            updates.remove(params[0]);removed.add((String)params[0]);return editor;
                        }
                        if(!action.getName().startsWith("put"))throw new AssertionError(action);
                        updates.put((String)params[0],params[1]);return editor;
                    });
            }
            if(op.startsWith("get") && args.length==2)return data.getOrDefault(args[0],args[1]);
            throw new AssertionError(method);
        });
    final CraftSettings settings=new CraftSettings(prefs,this);
    public Iterable<String> ranked(int station){return Arrays.asList("乙","锁定","丙","乙");}
    public boolean current(){return pricesReady;}
    public boolean allowed(int station,String recipe){return !recipe.equals("锁定");}
    public Long estimatedNet(int station,String name){return null;}
    public void changed(){changed++;}
    void ok(boolean pass){if(!pass)throw new AssertionError("settings assertion "+(checks+1));checks++;}
    void create(int station,String name,int n,String second,int count,boolean loop)throws Exception{
        data.put(Production.ACTIVE,"日常");
        Production.Queue q=new Production.Queue();q.loop=loop;
        q.rows.add(new Production.Entry(name,n));q.rows.add(new Production.Entry(second,count));
        data.put("recipe"+station,q.recipe());
        data.put(Production.SAVED,new JSONObject().put("日常",new JSONObject()
            .put("batchMode",true).put("batch"+station,q.encode())).toString());
    }
    Production.Queue read(int station)throws Exception{
        return Production.Queue.read(new JSONObject(prefs.getString(Production.SAVED,"{}")).getJSONObject("日常"),station);
    }
    void run()throws Exception{
        for(int mask=0;mask<16;mask++)for(boolean enabled:new boolean[]{true,false}){
            data.clear();data.put("budgetLimited",enabled);
            for(int i=0;i<4;i++){
                data.put("recipe"+i,(mask&(1<<i))==0?"甲":Production.TOP);
                data.put(StationBudget.key(i),100000L+i);
            }
            ok(CraftBudget.rankMask(prefs)==mask);
            for(int i=0;i<4;i++){
                boolean best=(mask&(1<<i))!=0;
                boolean edit=CraftBudget.editable(enabled,mask,i);
                ok(edit==(enabled && !best));
                CraftPass.Plan p=settings.planFor(i);
                ok(p.caps[0]==(edit?100000+i:Long.MAX_VALUE));
                ok(p.candidates.length==(best?2:1));
                if(best)ok(Arrays.equals(p.candidates,new String[]{"乙","丙"}));
                ok(prefs.getLong(StationBudget.key(i),-1)==100000+i);
            }
        }
        data.clear();data.put(Production.ACTIVE,CraftBudget.ONLINE);
        data.put("budgetLimited",true);data.put("budget",400003L);
        ok(CraftBudget.rankMask(prefs)==15);
        for(int i=0;i<4;i++)ok(settings.planFor(i).caps[0]==Long.MAX_VALUE);
        for(int i=0;i<4;i++){
            data.clear();data.put("budgetLimited",true);data.put(StationBudget.key(i),0L);
            create(i,Production.TOP,1,"甲",2,false);
            CraftPass.Plan p=settings.planFor(i);
            ok(Arrays.equals(p.candidates,new String[]{"乙","丙","甲"}));
            ok(Arrays.equals(p.caps,new long[]{Long.MAX_VALUE,Long.MAX_VALUE,0}));
            pricesReady=false;
            ok(!settings.quoteValid(0) && !settings.quoteValid(1) && settings.quoteValid(2));
            pricesReady=true;
            ok(!CraftBudget.editable(true,CraftBudget.rankMask(prefs),i));
            settings.started(i,1,"丙",150);
            ok(read(i).recipe().equals("甲") && read(i).rows.size()==1);
            ok(CraftBudget.editable(true,CraftBudget.rankMask(prefs),i));
            ok(settings.planFor(i).caps[0]==0);
            String key=String.valueOf(i);
            ok(Production.counts(prefs).getJSONObject(key).getInt("丙")==1);
            ok(Production.quantities(prefs).getJSONObject(key).getJSONObject("丙").getInt("units")==150);
            create(i,"甲",3,"乙",2,false);
            settings.planFor(i);
            settings.started(i,1,"乙",4);
            Production.Queue q=read(i);
            ok(q.rows.get(0).left==3 && q.rows.get(1).left==1 && q.recipe().equals("甲"));
            ok(settings.planFor(i).candidates[0].equals("甲") && prefs.getString("recipe"+i,"").equals("甲"));
            settings.started(i,1,"乙",4);
            ok(read(i).rows.size()==1 && read(i).rows.get(0).left==3);
            try{settings.started(i,1,"乙",4);throw new AssertionError();}catch(IllegalStateException expected){checks++;}
            create(i,"甲",1,"乙",1,true);
            settings.planFor(i);settings.started(i,1,"乙",0);
            ok(read(i).rows.get(1).left==0 && read(i).rows.get(0).left==1);
            ok(settings.planFor(i).candidates.length==1);
            settings.started(i,0,"甲",0);
            ok(read(i).rows.get(1).left==1 && read(i).rows.get(0).left==1);
            create(i,"甲",0,Production.TOP,2,false);
            p=settings.planFor(i);
            ok(p.caps[0]==0 && p.caps[1]==Long.MAX_VALUE);
            settings.started(i,0,"甲",0);ok(read(i).current().total==0);
        }
        data.clear();data.put("recipe0","仅用现有材料");
        ok(settings.planFor(0).candidates.length==0);
        data.put("recipe0","自定义队列");data.put("queue0","甲\n乙");
        ok(Arrays.equals(settings.planFor(0).candidates,new String[]{"甲","乙"}));
        ok(changed==24);
        System.out.println("PASS "+checks+" settings, per-candidate budget and queue assertions");
    }
    public static void main(String[] args)throws Exception{new CraftSettingsTest().run();}
}
