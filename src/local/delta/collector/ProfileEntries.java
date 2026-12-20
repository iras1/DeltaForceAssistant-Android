package local.delta.collector;

import android.content.SharedPreferences;
import java.util.*;

/** Reuse the existing home list and picker result without probing a second time. */
final class ProfileEntries {
    static final class Entry {
        final String key,component,label;
        final int ordinal,count;
        final String signature;
        Entry(String component,String key,String label,int ordinal,int count,String signature){
            this.component=component;this.key=key;this.label=label;
            this.ordinal=ordinal;this.count=count;this.signature=signature;
        }
        boolean save(SharedPreferences p){
            // Never copy credentials, budgets, statistics or outstanding work from the source.
            return p.edit().putString("entry",component).putString("entryLabel",label)
                    .putBoolean("visualPicker",ordinal>0).putInt("pickerOrdinal",ordinal)
                    .putInt("pickerCount",count).putString("pickerSignature",signature)
                    .putString("boundTarget",key).commit();
        }
    }
    static String direct(String entry){
        int slash=entry.indexOf('/');
        if(slash<=0)return "";
        String user=Pinky.user(entry);
        String pkg=entry.substring(0,slash);
        return "direct:"+(pkg.equals(GuidePolicy.GAME)?"":pkg+"@")+(user.isEmpty()?"0":user);
    }
    static String picker(int count,String signature,int ordinal){
        if(count<2 || count>99 || ordinal<1 || ordinal>count || signature.isEmpty() || signature.equals("0"))return "";
        return "picker:"+count+":"+signature+":"+ordinal;
    }
    static Map<String,Entry> available(SharedPreferences source,Map<String,String> rows,Set<String> reserved){
        Map<String,Entry> result=new LinkedHashMap<>();
        String current=Profiles.target(source);
        if(current.isEmpty() || !current.equals(source.getString("boundTarget",current)))return result;
        String family=current.substring(0,current.lastIndexOf(':')+1);
        for(String key:reserved)if(!key.startsWith(family))return result;
        if(current.startsWith("picker:")){
            int count=source.getInt("pickerCount",0);
            String signature=source.getString("pickerSignature","");
            String component=Pinky.component(source.getString("entry",""));
            for(int i=1;i<=count;i++){
                String key=picker(count,signature,i);
                result.put(key,new Entry(component,key,"弹窗第 "+i+" 项",i,count,signature));
            }
        }else{
            for(String row:rows.keySet()){
                String key=direct(row);
                if(key.isEmpty())continue;
                String label=rows.get(row);
                result.putIfAbsent(key,new Entry(row,key,label,0,0,""));
            }
        }
        result.remove(current);
        result.keySet().removeAll(reserved);
        return result;
    }
}
