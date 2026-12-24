package local.delta.collector;

import android.content.SharedPreferences;

final class LoginTiming {
    static final int MAX=3600;
    final int seconds, closeSeconds;
    final boolean late, autoClose;
    LoginTiming(SharedPreferences p){
        seconds=bounded(p.getInt("lead",10));
        late=p.getBoolean("loginLate",false);
        autoClose=p.getBoolean("closeGameAfterRound",true);
        closeSeconds=bounded(p.getInt("closeSeconds",5));
    }
    static int bounded(int value){return Math.max(0,Math.min(MAX,value));}
    static int parse(String value){
        if(!value.matches("[0-9]{1,4}"))return -1;
        int n=Integer.parseInt(value);
        return n>MAX?-1:n;
    }
    static long delay(long remaining,int seconds,boolean late){
        long offset=seconds*1000L;
        // Already online inside the lead window. Recheck at completion, not every few seconds.
        long due=late?remaining+offset:remaining>offset?remaining-offset:remaining;
        return due>0?due:3000L;
    }
    // With no completion time, only an idle collection-only station is finished.
    static boolean needsRecheck(boolean online,String recipe,String state){
        boolean collectOnly=!online && (recipe.isEmpty() || recipe.equals("不进行制造"));
        return !collectOnly || (!state.equals("空闲") && !state.equals("已领取"));
    }
    static final long RETRY_MS=30L*60_000;
    static long nextDelay(long now,long first,boolean unknown,int seconds,boolean late){
        if(first==Long.MAX_VALUE)return RETRY_MS;
        long due=delay(first-now,seconds,late);
        return unknown?Math.min(due,RETRY_MS):due;
    }
    // Past-due stations may still be waiting to be claimed. They cannot create a tight loop.
    static long retryDelay(long now,long[] ends,int seconds,boolean late){
        long best=RETRY_MS;
        for(long end:ends){
            if(end<=now)continue;
            best=Math.min(best,delay(end-now,seconds,late));
        }
        return best;
    }
    static boolean canClose(int seconds,long untilNext){
        return untilNext==Long.MAX_VALUE || untilNext>seconds*1000L+3000L;
    }
}
