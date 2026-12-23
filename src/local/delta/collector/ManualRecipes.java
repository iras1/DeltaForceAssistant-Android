package local.delta.collector;

import android.content.SharedPreferences;
import java.util.*;
import org.json.*;

/** One private recipe file shared by all profiles, separate from market refreshes. */
final class ManualRecipes {
    static final String FILE="manual_recipes";
    private static String key(int station){
        if(station<0 || station>=RecipeAccess.STATION_COUNT)throw new IllegalArgumentException();
        return "station"+station;
    }
    static Set<String> names(SharedPreferences file,int station){
        return new TreeSet<>(file.getStringSet(key(station),Collections.emptySet()));
    }
    static String[] catalog(SharedPreferences file,int station,String[] regular){
        Set<String> all=new LinkedHashSet<>(Arrays.asList(regular));
        all.addAll(names(file,station));
        return all.toArray(new String[0]);
    }
    static String add(SharedPreferences file,int station,String name,Collection<String> known){
        if(name.replaceAll("[\\s\\p{Z}\\p{Cf}]","").isEmpty())return "请输入配方名称";
        if(name.matches("(?s).*[\\p{Cc}\\p{Zl}\\p{Zp}].*"))return "一次只能添加一个配方";
        if(Arrays.asList(Production.NONE,Production.TOP,"联机最高时薪","自定义队列","仅用现有材料").contains(name))
            return "请填写游戏内的物品名称";
        Set<String> local=names(file,station);
        if(known.contains(name) || !local.add(name))return "这个制造站已有该配方";
        file.edit().putStringSet(key(station),local).apply();
        return "";
    }

    private static String filter(String queue,Set<String> removed){
        List<String> keep=new ArrayList<>();
        for(String row:queue.split("\n",-1))if(!removed.contains(row.trim()))keep.add(row);
        return String.join("\n",keep);
    }
    private static String clean(String target,String queue,Set<String> removed){
        if(removed.contains(target) || ("自定义队列".equals(target) && queue.trim().isEmpty()))
            return Production.NONE;
        return target;
    }
    private static void cleanPlan(JSONObject plan,JSONArray recipes,int station,Set<String> removed)throws JSONException{
        JSONArray queues=plan==null?null:plan.optJSONArray("queues");
        String queue=queues==null?"":filter(queues.optString(station,""),removed);
        if(queues!=null && station<queues.length())queues.put(station,queue);
        if(recipes!=null && station<recipes.length())
            recipes.put(station,clean(recipes.optString(station,""),queue,removed));
        JSONObject batch=plan==null?null:plan.optJSONObject("batch"+station);
        JSONArray items=batch==null?null:batch.optJSONArray("items");
        if(items!=null)for(int i=items.length()-1;i>=0;i--){
            JSONObject item=items.optJSONObject(i);
            if(item!=null && removed.contains(item.optString("name")))items.remove(i);
        }
    }
    // Prepare all edits before applying any, so an unreadable preset cannot cause a partial reset.
    static void reset(SharedPreferences file,List<SharedPreferences> accounts)throws JSONException{
        List<SharedPreferences.Editor> edits=new ArrayList<>();
        for(SharedPreferences p:accounts){
            SharedPreferences.Editor edit=p.edit();
            JSONObject saved=null;
            for(int i=0;i<RecipeAccess.STATION_COUNT;i++){
                // Restore the bundled catalog until the next normal market refresh.
                edit.remove("marketRecipes:"+i);
                Set<String> removed=names(file,i);
                if(removed.isEmpty())continue;
                if(saved==null)saved=new JSONObject(p.getString(Production.SAVED,"{}"));
                for(Iterator<String> keys=saved.keys();keys.hasNext();){
                    String k=keys.next();
                    JSONObject plan=saved.optJSONObject(k);
                    cleanPlan(plan,plan==null?saved.optJSONArray(k):plan.optJSONArray("recipes"),i,removed);
                }
                String queue=filter(p.getString("queue"+i,""),removed);
                if(p.contains("queue"+i))edit.putString("queue"+i,queue);
                String old=p.getString("recipe"+i,"");
                String next=clean(old,queue,removed);
                JSONObject active=saved.optJSONObject(p.getString(Production.ACTIVE,""));
                if(Production.enabled(active) && removed.contains(old))
                    next=Production.Queue.read(active,i).recipe();
                if(!old.equals(next))edit.putString("recipe"+i,next);
            }
            if(saved!=null && p.contains(Production.SAVED))edit.putString(Production.SAVED,saved.toString());
            for(String key:p.getAll().keySet())
                if(key.startsWith("locked:"))edit.remove(key);
            edits.add(edit);
        }
        for(SharedPreferences.Editor edit:edits)edit.apply();
        file.edit().clear().apply();
    }
}
