package local.delta.collector;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.*;
import org.json.*;

/** Exercises the APK classes with isolated, in-memory preference files. */
public final class ManualRecipesChecks {
    private static int count;
    private static void check(boolean result,String message){
        if(!result)throw new AssertionError(message);
        count++;
    }
    private static SharedPreferences prefs(){
        Map<String,Object> data=new HashMap<>();
        ClassLoader loader=ManualRecipesChecks.class.getClassLoader();
        return (SharedPreferences)Proxy.newProxyInstance(loader,new Class[]{SharedPreferences.class},(self,m,a)->{
            switch(m.getName()){
                case "getAll":return new HashMap<>(data);
                case "getBoolean":case "getString":case "getStringSet":return data.getOrDefault(a[0],a[1]);
                case "contains":return data.containsKey(a[0]);
                case "edit":
                    Map<String,Object> delta=new HashMap<>();
                    return Proxy.newProxyInstance(loader,new Class[]{SharedPreferences.Editor.class},(e,fn,args)->{
                        switch(fn.getName()){
                            case "remove":delta.put((String)args[0],null);break;
                            case "putBoolean":case "putString":case "putStringSet":delta.put((String)args[0],args[1]);break;
                            case "clear":for(String k:data.keySet())delta.put(k,null);break;
                            case "apply":delta.forEach((k,v)->{if(v==null)data.remove(k);else data.put(k,v);});return null;
                            default:throw new AssertionError(fn);
                        }
                        return e;
                    });
                default:throw new AssertionError(m);
            }
        });
    }
    public static void main(String[] args)throws Exception{
        SharedPreferences file=prefs(),one=prefs(),two=prefs();
        List<String> bundled=Arrays.asList("甲","乙");
        String custom="新 型-A.1";
        for(String invalid:new String[]{"","　","甲","一\n二",Production.NONE,Production.TOP})
            check(!ManualRecipes.add(file,0,invalid,bundled).isEmpty(),"invalid "+invalid);
        for(int i=0;i<4;i++){
            String name=i==0?custom:"新"+i;
            check(ManualRecipes.add(file,i,name,bundled).isEmpty(),"add");
            check(!ManualRecipes.add(file,i,name,bundled).isEmpty(),"duplicate");
            check(Arrays.equals(ManualRecipes.catalog(file,i,new String[]{"乙"}),new String[]{"乙",name}),"by station");
            check(ManualRecipes.catalog(file,i,new String[]{"乙",name}).length==2,"market duplicate");
        }
        Production.Queue q=new Production.Queue();
        q.loop=true;
        q.rows.add(new Production.Entry(custom,2));
        Production.Entry rest=new Production.Entry("乙",7);
        rest.left=3;
        q.rows.add(rest);
        q.rows.add(new Production.Entry(Production.TOP,0));
        JSONObject batch=new JSONObject().put("batchMode",true).put("batch0",q.encode());
        JSONObject old=new JSONObject().put("recipes",new JSONArray().put(custom).put("新1"))
                .put("queues",new JSONArray().put("甲\n"+custom+"\n乙").put("新1"));
        String raw=new JSONObject().put("批量",batch).put("普通",old)
                .put("旧版",new JSONArray().put(custom).put(custom)).toString();
        List<SharedPreferences> accounts=Arrays.asList(one,two);
        for(SharedPreferences p:accounts){
            p.edit().putString(Production.SAVED,raw).putString(Production.ACTIVE,p==one?"批量":"普通")
                .putString("queue0","甲\n"+custom+"\n乙").putString("recipe0",custom)
                .putString("recipe1",custom).putString("recipe2","甲").putString("budget0","3000")
                .putString(Production.OUTPUT,"history").putStringSet("marketRecipes:0",Collections.singleton("乙")).apply();
            RecipeAccess.exclude(p,"app",3,0,"乙");
            RecipeAccess.exclude(p,"clone",1,2,"甲");
            check(ManualRecipes.catalog(file,0,RecipeAccess.catalog(p,0,bundled))[1].equals(custom),"shared");
        }
        two.edit().putString(Production.SAVED,"{").apply();
        try{ManualRecipes.reset(file,accounts);throw new AssertionError("bad plan");}
        catch(JSONException expected){
            check(raw.equals(one.getString(Production.SAVED,"")) && ManualRecipes.names(file,0).contains(custom)
                    && RecipeAccess.blocked(one,"app",3,0,"乙"),"no partial reset");
        }
        two.edit().putString(Production.SAVED,raw).apply();
        ManualRecipes.reset(file,accounts);
        check(file.getAll().isEmpty(),"custom file");
        for(SharedPreferences p:accounts){
            check(!RecipeAccess.blocked(p,"app",3,0,"乙") && !RecipeAccess.blocked(p,"clone",1,2,"甲"),"clear exclusions");
            check(Arrays.asList(RecipeAccess.catalog(p,0,bundled)).equals(bundled),"bundled catalog");
            check((p==one?"乙":Production.NONE).equals(p.getString("recipe0","")),"active");
            check(custom.equals(p.getString("recipe1","")) && "甲".equals(p.getString("recipe2","")),"other stations");
            check("甲\n乙".equals(p.getString("queue0","")),"legacy queue");
            JSONObject plans=new JSONObject(p.getString(Production.SAVED,""));
            Production.Queue after=Production.Queue.read(plans.getJSONObject("批量"),0);
            check(after.loop && after.rows.size()==2 && after.current().left==3 && after.current().total==7,"progress");
            check(after.rows.get(1).name.equals(Production.TOP) && after.rows.get(1).total==0,"unlimited");
            check(Production.NONE.equals(plans.getJSONArray("旧版").getString(0))
                    && custom.equals(plans.getJSONArray("旧版").getString(1)),"legacy targets");
            check(Production.NONE.equals(plans.getJSONObject("普通").getJSONArray("recipes").getString(1))
                    && plans.getJSONObject("普通").getJSONArray("queues").getString(1).isEmpty(),"other plans");
            check("3000".equals(p.getString("budget0","")) && "history".equals(p.getString(Production.OUTPUT,"")),"unrelated");
        }
        Map<String,?> before=one.getAll();
        ManualRecipes.reset(file,accounts);
        check(before.equals(one.getAll()),"repeat reset");
        System.out.println("PASS "+count+" manual recipe and multi-account reset checks");
    }
}
