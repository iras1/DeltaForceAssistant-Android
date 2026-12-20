package local.delta.collector;

import android.content.SharedPreferences;

/** Opening the permission list never grants permissions. */
final class PermissionOptions {
    private static final String REVEALED="otherPermissionsRevealed";
    private static final String EXPANDED="otherPermissionsExpanded";
    private final SharedPreferences prefs;

    PermissionOptions(SharedPreferences prefs){this.prefs=prefs;}

    static String autoAction(boolean known,boolean allowed,boolean automatic){
        return !known?"去设置":!allowed?"授权":automatic?"已自动获取":"已授权";
    }

    boolean automatic(){return prefs.getBoolean(HelperSetup.ENABLED,false);}
    void setAutomatic(boolean on){prefs.edit().putBoolean(HelperSetup.ENABLED,on).apply();}

    boolean shouldLoad(boolean authorized){return authorized && automatic();}

    boolean expanded(){return prefs.getBoolean(EXPANDED,false);}
    void setExpanded(boolean open){prefs.edit().putBoolean(EXPANDED,open).apply();}

    boolean revealOnce(boolean authorized){
        if(!authorized || prefs.getBoolean(REVEALED,false))return false;
        prefs.edit().putBoolean(REVEALED,true).putBoolean(EXPANDED,true).apply();
        return true;
    }
}
