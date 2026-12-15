package local.delta.collector;

import android.content.SharedPreferences;
import java.util.*;

final class RecipeAccess {
    static final String BLOCKED="无法制造";
    static boolean restricted(String text){
        return text.contains("前往查看")
                || text.contains("未解锁") || text.contains("等级不足") || text.contains("无法制造")
                || text.contains("无法生产") || text.contains("不可制造") || text.contains("不可生产")
                || text.contains("尚未解锁") || text.contains("未开放");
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
