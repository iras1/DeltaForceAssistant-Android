package local.delta.collector;

import android.content.SharedPreferences;
import java.util.*;

final class StationLevel {
    static final String LOCKED="配方未解锁";
    // Only for the level label on an unlocked overview card, never the recipe button.
    static int parseLevel(String label){
        if(label==null || label.contains("解锁") || label.contains(":") || label.contains("："))return 0;
        String digits=label.replaceAll("[^0-9]","");
        return digits.matches("[1-3]")?digits.charAt(0)-'0':0;
    }
    static final class Reading {
        private int first;
        int level;
        Reading(int current){level=current;}
        // Returning false asks the overview poller for a second frame only on a change.
        boolean accept(String label){
            int detected=parseLevel(label);
            if(first!=0){
                if(detected==first)level=detected;
                return true;
            }
            if(detected==0 || detected==level)return true;
            first=detected;
            return false;
        }
    }
    static int current(SharedPreferences p,int dept){
        int level=p.getInt("manualLevel:"+dept,3);
        return level>=1 && level<=3?level:3;
    }
    static void choose(SharedPreferences p,String pkg,int dept,int level){
        if(level<1 || level>3)throw new IllegalArgumentException();
        if(level==current(p,dept))return;
        SharedPreferences.Editor edit=p.edit().putInt("manualLevel:"+dept,level);
        if(LOCKED.equals(p.getString("state"+dept,"")))edit.putString("state"+dept,"待同步").remove(StationStatus.itemKey(pkg,dept));
        edit.apply();
    }
    static String tier(int dept,int level){return "marketLevel:"+dept+":"+level;}
    static int required(SharedPreferences p,int dept,String name){
        for(int level=1;level<=3;level++)
            if(p.getStringSet(tier(dept,level),Collections.emptySet()).contains(name))return level;
        return 0;
    }
    static boolean allowed(SharedPreferences p,int dept,int level,String name){
        return required(p,dept,name)<=level;
    }
    static boolean lockedAction(String text){
        int marker=text.indexOf("等级");
        return text.contains("等级不足") || (marker>=0 && text.indexOf("解锁",marker+2)>=0);
    }
    static String skipMessage(String dept,String recipe){
        return "等级不足："+dept+" · "+recipe+" 未解锁，本轮已跳过该站";
    }
    static void markLocked(SharedPreferences p,String pkg,int dept,String name){
        SharedPreferences.Editor edit=p.edit().putString("state"+dept,LOCKED)
                .putString(StationStatus.itemKey(pkg,dept),name).putLong("end"+dept,0);
        edit.apply();
    }
}
