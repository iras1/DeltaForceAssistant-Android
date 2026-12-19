package local.delta.collector;

import android.content.SharedPreferences;
import android.content.res.AssetManager;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.io.IOException;
import java.util.*;

final class RecipeAccess {
    static final String BLOCKED="无法制造";
    static boolean restricted(String text){
        return text.contains("前往查看")
                || text.contains("未解锁") || text.contains("等级不足") || text.contains("无法制造")
                || text.contains("无法生产") || text.contains("不可制造") || text.contains("不可生产")
                || text.contains("尚未解锁") || text.contains("未开放");
    }
    private static final String[] KEYS={"tech","work","medical","armor"};
    static final int STATION_COUNT=KEYS.length;
    static void migrateAmmo(SharedPreferences prefs){
        if(prefs.getBoolean("ammoAliasesV1",false))return;
        SharedPreferences.Editor edit=prefs.edit();
        for(String k:new String[]{"recipe1","queue1"}){
            String old=prefs.getString(k,""),next=AmmoNames.saved(old);
            if(!old.equals(next))edit.putString(k,next);
        }
        for(int level=0;level<=3;level++){
            String k=level==0?"marketRecipes:1":StationLevel.tier(1,level);
            Set<String> names=prefs.getStringSet(k,Collections.emptySet());
            Set<String> next=new HashSet<>();
            for(String name:names)next.add(AmmoNames.game(name,""));
            if(!next.equals(names))edit.putStringSet(k,next);
        }
        String raw=prefs.getString(Production.SAVED,"{}");
        if(raw.contains("300BLK"))try{
            JSONObject plans=new JSONObject(raw);
            String before=plans.toString();
            for(Iterator<String> it=plans.keys();it.hasNext();){
                String key=it.next();
                JSONObject plan=plans.optJSONObject(key);
                if(plan==null){renameWork(plans.optJSONArray(key));continue;}
                renameWork(plan.optJSONArray("recipes"));
                renameWork(plan.optJSONArray("queues"));
                JSONObject batch=plan.optJSONObject("batch1");
                JSONArray items=batch==null?null:batch.optJSONArray("items");
                for(int i=0;items!=null && i<items.length();i++){
                    JSONObject row=items.optJSONObject(i);
                    if(row==null)continue;
                    String old=row.optString("name",""),next=AmmoNames.game(old,row.optString("output_object_id",""));
                    if(!old.equals(next))row.put("name",next);
                }
            }
            if(!before.equals(plans.toString()))edit.putString(Production.SAVED,plans.toString());
        }catch(JSONException malformed){ /* Keep damaged plan verbatim. */ }
        edit.putBoolean("ammoAliasesV1",true).apply();
    }
    private static void renameWork(JSONArray list)throws JSONException{
        if(list==null)return;
        String old=list.optString(1,""),next=AmmoNames.saved(old);
        if(!old.equals(next))list.put(1,next);
    }
    static List<List<String>> bundled(AssetManager assets)throws IOException,JSONException{
        try(Scanner scanner=new Scanner(assets.open("recipes.json"),"UTF-8")){
            JSONObject source=new JSONObject(scanner.useDelimiter("\\A").next().replace("\uFEFF",""));
            List<List<String>> options=new ArrayList<>();
            for(String key:KEYS){
                JSONArray items=source.getJSONArray(key);
                if(items.length()==0)throw new JSONException("Empty department");
                List<String> names=new ArrayList<>();
                for(int i=0;i<items.length();i++)names.add(items.getString(i));
                options.add(names);
            }
            return options;
        }
    }
    // The bundled list defines the familiar order, not membership after the first sync.
    static String[] catalog(SharedPreferences p,int station,List<String> bundled){
        Set<String> cached=p.getStringSet("marketRecipes:"+station,null);
        Set<String> names=new LinkedHashSet<>(bundled);
        if(cached!=null && !cached.isEmpty()){
            names.retainAll(cached);
            names.addAll(new TreeSet<>(cached));
        }
        return names.toArray(new String[0]);
    }
    static String key(String pkg,int level,int station,String name){
        return "locked:"+pkg+":"+level+":"+station+":"+name;
    }
    static boolean blocked(SharedPreferences p,String pkg,int level,int station,String name){
        return p.getBoolean(key(pkg,level,station,name),false);
    }
    static void exclude(SharedPreferences p,String pkg,int level,int station,String name){
        p.edit().putBoolean(key(pkg,level,station,name),true).apply();
    }
    static List<String> remaining(SharedPreferences p,String pkg,int level,int station,Iterable<String> ranked){
        List<String> result=new ArrayList<>();
        for(String name:ranked)if(StationLevel.allowed(p,station,level,name) && !blocked(p,pkg,level,station,name))result.add(name);
        return result;
    }
    // Preserve original indices for the picker callbacks. Return the number of enabled rows.
    static int moveBlockedLast(SharedPreferences p,String pkg,int level,int station,
                               List<String> labels,int specials,List<Integer> matches){
        List<Integer> disabled=new ArrayList<>();
        matches.removeIf(i -> {
            if(i<specials || !blocked(p,pkg,level,station,labels.get(i)))return false;
            disabled.add(i);
            return true;
        });
        int enabled=matches.size();
        matches.addAll(disabled);
        return enabled;
    }
    static void reset(SharedPreferences p){
        SharedPreferences.Editor edit=p.edit();
        for(String key:p.getAll().keySet())if(key.startsWith("locked:"))edit.remove(key);
        edit.apply();
    }
}
