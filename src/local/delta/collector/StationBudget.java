package local.delta.collector;

import android.content.SharedPreferences;

/** A fresh spending limit for each station on each round. */
final class StationBudget {
    static final long MAX=9_999_999L;
    final boolean limited;
    private final long[] remaining=new long[4];

    StationBudget(SharedPreferences prefs){
        limited=isLimited(prefs);
        long shared=Math.max(0,prefs.getLong("budget",0));
        for(int i=0;i<remaining.length;i++){
            long share=shared/4+(i<shared%4?1:0);
            remaining[i]=Math.max(0,Math.min(MAX,prefs.getLong(key(i),share)));
        }
    }
    static boolean isLimited(SharedPreferences prefs){return prefs.getBoolean("budgetLimited",false);}
    static String key(int dept){return "stationBudget:"+dept;}
    static long parse(String text){
        if(!text.matches("[0-9]{1,7}"))return -1;
        return Long.parseLong(text);
    }
    long left(int dept){return remaining[dept];}
    boolean reserve(int dept,long amount){
        if(amount<0)return false;
        if(!limited)return true;
        if(amount>remaining[dept] || remaining[dept]==0)return false;
        remaining[dept]-=amount;
        return true;
    }
}
