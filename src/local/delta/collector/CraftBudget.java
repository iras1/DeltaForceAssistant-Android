package local.delta.collector;

import android.content.SharedPreferences;

/** A disabled cap and a zero cap have opposite effects. Keep the stored amount when switching. */
final class CraftBudget {
    static final String ONLINE="联机最高时薪";
    private CraftBudget(){}
    static int rankMask(SharedPreferences prefs){
        if(ONLINE.equals(prefs.getString(Production.ACTIVE,"")))return 15;
        int mask=0;
        for(int i=0;i<4;i++)if(Production.TOP.equals(prefs.getString("recipe"+i,"")))mask|=1<<i;
        return mask;
    }
    static boolean editable(boolean enabled,int ranked,int dept){
        return enabled && (ranked & (1<<dept))==0;
    }
    // Use each candidate's own origin. The queue head may not be the recipe being tried.
    static long limit(StationBudget budget,int station,boolean ranked){
        return !budget.limited || ranked?Long.MAX_VALUE:budget.left(station);
    }
}
