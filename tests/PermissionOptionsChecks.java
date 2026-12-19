package local.delta.collector;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** Run on the host with android.jar; only the preferences interfaces are used. */
public final class PermissionOptionsChecks {
    private static int tests;
    private static void check(boolean ok){
        if(!ok)throw new AssertionError("permission preference case "+tests);
        tests++;
    }

    private static SharedPreferences preferences(Map<String,Boolean> values){
        return (SharedPreferences)Proxy.newProxyInstance(PermissionOptionsChecks.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class,SharedPreferences.Editor.class},(self,method,args)->{
                    switch(method.getName()){
                        case "getBoolean":return values.getOrDefault((String)args[0],(Boolean)args[1]);
                        case "edit":return self;
                        case "putBoolean":values.put((String)args[0],(Boolean)args[1]);return self;
                        case "apply":return null;
                        default:throw new AssertionError(method);
                    }
                });
    }

    public static void main(String[] args){
        for(boolean openBefore:new boolean[]{false,true}){
            Map<String,Boolean> saved=new HashMap<>();
            PermissionOptions p=new PermissionOptions(preferences(saved));
            check(!p.automatic() && !p.expanded() && !p.revealOnce(false) && saved.isEmpty());
            p.setExpanded(openBefore);
            check(!p.revealOnce(false) && p.expanded()==openBefore);
            check(p.revealOnce(true) && p.expanded() && !p.automatic());
            check(!p.revealOnce(true) && !saved.containsKey(HelperSetup.ENABLED));
            for(boolean expanded:new boolean[]{false,true}){
                p.setExpanded(expanded);
                p=new PermissionOptions(preferences(saved));
                check(!p.revealOnce(false) && !p.revealOnce(true) && p.expanded()==expanded);
            }
            for(boolean on:new boolean[]{true,false}){
                p.setAutomatic(on);
                check(new PermissionOptions(preferences(saved)).automatic()==on);
                check(!p.shouldLoad(false) && p.shouldLoad(true)==on);
                Map<String,Boolean> old=new HashMap<>();
                old.put("autoSetupHelpers",on);
                PermissionOptions upgrade=new PermissionOptions(preferences(old));
                check(upgrade.revealOnce(true) && upgrade.automatic()==on);
            }
        }
        System.out.println(tests+" permission preference checks passed");
    }
}
