package local.delta.collector;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import static local.delta.collector.PatrolAlarmReceiver.INTERRUPTION;

/** Per-profile evidence for the idle screen only. Never starts or reschedules a task. */
final class PatrolHistory {
    static final String RETRY="patrolRetryReason";
    private static final String START="patrolStartedAt", BOOT="patrolStartedBoot";

    static void track(Context app,SharedPreferences prefs,boolean active){
        SharedPreferences.Editor edit=prefs.edit().putBoolean(PatrolState.TRACKED,active)
                .remove(INTERRUPTION);
        if(active)edit.putLong(START,System.currentTimeMillis()).putInt(BOOT,boot(app));
        else edit.remove(START).remove(BOOT);
        edit.apply();
    }

    static void interrupted(SharedPreferences prefs,String reason){
        prefs.edit().putBoolean(PatrolState.TRACKED,true).putString(INTERRUPTION,reason)
                .remove(RETRY).apply();
    }

    private static int boot(Context app){
        try{return Settings.Global.getInt(app.getContentResolver(),Settings.Global.BOOT_COUNT,-1);}
        catch(RuntimeException ignored){return -1;}
    }

    static void explain(Context app,SharedPreferences prefs){
        if(!prefs.getBoolean(PatrolState.TRACKED,false) || prefs.contains(INTERRUPTION))return;
        long start=prefs.getLong(START,0);
        int before=prefs.getInt(BOOT,-1),now=boot(app);
        String reason="未找到可恢复的预约，具体原因未知";
        if(before>=0 && now>=0 && before!=now)reason="任务期间设备已重启";
        else if(start>0){
            long launched=System.currentTimeMillis()-(SystemClock.elapsedRealtime()-android.os.Process.getStartElapsedRealtime());
            try{
                for(ApplicationExitInfo exit:app.getSystemService(ActivityManager.class)
                        .getHistoricalProcessExitReasons(null,0,12)){
                    if(!app.getPackageName().equals(exit.getProcessName()))continue;
                    long time=exit.getTimestamp();
                    if(time>=start && time<=launched)reason=exitLabel(exit.getReason());
                    break;
                }
            }catch(RuntimeException ignored){} // Some ROMs do not expose exit records.
        }
        interrupted(prefs,reason);
    }

    static String exitLabel(int code){
        switch(code){
            case ApplicationExitInfo.REASON_PACKAGE_UPDATED:return "任务期间应用已更新，原进程退出";
            case ApplicationExitInfo.REASON_LOW_MEMORY:return "系统因内存不足结束了助手进程";
            case ApplicationExitInfo.REASON_CRASH:
            case ApplicationExitInfo.REASON_CRASH_NATIVE:return "助手进程崩溃";
            case ApplicationExitInfo.REASON_ANR:return "助手无响应，进程已退出";
            case ApplicationExitInfo.REASON_USER_REQUESTED:
            case ApplicationExitInfo.REASON_USER_STOPPED:return "系统记录为用户请求停止进程";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE:return "应用权限变化导致进程退出";
            default:return "助手进程已退出，具体原因未知";
        }
    }
}
