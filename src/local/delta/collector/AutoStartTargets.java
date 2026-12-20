package local.delta.collector;

final class AutoStartTargets {
    static boolean xiaomi(String maker,String brand){
        return (maker+" "+brand).toLowerCase(java.util.Locale.ROOT).matches(".*(xiaomi|redmi|poco).*");
    }
    static boolean popupSettings(String maker,String brand){
        return xiaomi(maker,brand) || (maker+" "+brand).toLowerCase(java.util.Locale.ROOT)
                .matches(".*(vivo|iqoo|oppo|oneplus|realme).*");
    }
    static String[] forBrand(String maker,String brand){
        String names=(maker+" "+brand).toLowerCase(java.util.Locale.ROOT);
        if(xiaomi(maker,brand))
            return new String[]{"com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity"};
        if(names.matches(".*(huawei|honor).*"))
            return new String[]{"com.hihonor.systemmanager/.startupmgr.ui.StartupNormalAppListActivity",
                    "com.huawei.systemmanager/.startupmgr.ui.StartupNormalAppListActivity",
                    "com.huawei.systemmanager/.appcontrol.activity.StartupAppControlActivity",
                    "com.huawei.systemmanager/.optimize.process.ProtectActivity"};
        if(names.matches(".*(oppo|oneplus|realme).*"))
            return new String[]{"com.oplus.battery/.startupapp.view.StartupAppListActivity",
                    "com.coloros.safecenter/.startupapp.StartupAppListActivity",
                    "com.coloros.safecenter/.permission.startup.StartupAppListActivity",
                    "com.oppo.safe/.permission.startup.StartupAppListActivity",
                    "com.oneplus.security/.chainlaunch.view.ChainLaunchAppListActivity"};
        if(names.matches(".*(vivo|iqoo).*"))
            return new String[]{"com.vivo.permissionmanager/.activity.BgStartUpManagerActivity",
                    "com.iqoo.secure/.ui.phoneoptimize.BgStartUpManager"};
        if(names.contains("samsung"))return new String[]{"com.samsung.android.lool/.activity.applist.AppListActivity"};
        if(names.contains("meizu"))return new String[]{"com.meizu.safe/.permission.SmartBGActivity"};
        if(names.matches(".*(zte|nubia|redmagic).*"))
            return new String[]{"com.zte.heartyservice/.autorun.AppAutoRunManager",
                    "com.zte.heartyservice/.autostart.HeartifyAutoStartActivity"};
        return new String[0];
    }
}
