// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/ActivityUtils.kt
// Per-user launch, selected-user cold launch on verified display changes and opt-in package-scope exit for the game's system chooser.
// Preserve DIYgod/pinky (Apache-2.0) launcher flags and explicit Android users on command fallback.
package com.aliothmoon.maafw.remote.internal;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.Display;
import java.lang.reflect.Field;
import java.util.function.BooleanSupplier;

public final class ActivityUtils {
    private ActivityUtils() {}

    public interface Commands {
        String run(BooleanSupplier cancelled, String... argv) throws Exception;
    }

    public static final String STALE = "启动会话已更换，未关闭当前游戏";

    private static ActivityOptions options(int display) {
        ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(display);
        if (display != Display.DEFAULT_DISPLAY) {
            try {
                ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class).invoke(options, 1);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Fullscreen is optional. Retain the selected display on older/vendor systems.
            }
        }
        return options;
    }

    /** App caller, not Shell: allow the system's own chooser and issue just one launch. */
    public static boolean startApp(Activity host, String packageName, int displayId) {
        if (displayId < 0) return false;
        Intent intent = host.getPackageManager().getLaunchIntentForPackage(packageName);
        if (intent == null || intent.getComponent() == null ||
                !packageName.equals(intent.getComponent().getPackageName())) return false;
        boolean primary = displayId == Display.DEFAULT_DISPLAY;
        if (!primary && !host.getSystemService(ActivityManager.class)
                .isActivityStartAllowedOnDisplay(host, displayId, intent)) return false;
        Context caller = primary ? host : host.getApplicationContext();
        caller.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options(displayId).toBundle());
        Log.i("MaaActivity", "start=chooser display=" + displayId);
        return true;
    }

    /** Shell caller, explicit entry already validated for this Android user. */
    public static void startApp(Context context, ComponentName component, int user, int display,
            BooleanSupplier cancelled, Commands commands) throws Exception {
        if (user < 0 || display < 0) throw new IllegalArgumentException("无效启动入口");
        if (cancelled.getAsBoolean()) throw new InterruptedException();
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        ActivityOptions launch = options(display);
        boolean binder = ActivityManagerBridge.start(intent, launch, user, cancelled);
        if (!binder) {
            if (cancelled.getAsBoolean()) throw new InterruptedException();
            commands.run(cancelled, "/system/bin/am", "start", "--user", String.valueOf(user),
                    "--display", String.valueOf(display), "-a", Intent.ACTION_MAIN,
                    "-c", Intent.CATEGORY_LAUNCHER, "-f", "0x10200000", "-n", component.flattenToString());
        }
        Log.i("MaaActivity", "start=" + (binder ? "binder" : "command")
                + " display=" + display);
    }

    // Optional pre-launch evidence only. Never examine focus during play.
    @SuppressWarnings("deprecation")
    public static boolean changesDisplay(Context context,ComponentName entry,int user,int display) {
        Integer task = ActivityManagerBridge.read(() -> {
            ActivityManager am = context.getSystemService(ActivityManager.class);
            Field u = ActivityManager.RunningTaskInfo.class.getField("userId");
            Field d = ActivityManager.RunningTaskInfo.class.getField("displayId");
            Integer match = null;
            for (ActivityManager.RunningTaskInfo t : am.getRunningTasks(100)) {
                if (t.baseActivity == null || !entry.getPackageName().equals(t.baseActivity.getPackageName())
                        || u.getInt(t) != user) continue;
                if (match != null || d.getInt(t) < 0 || d.getInt(t) == display || t.taskId < 0
                        || t.baseIntent == null || !entry.equals(t.baseIntent.getComponent())) return null;
                match = t.taskId;
            }
            return match;
        });
        return task != null;
    }

    /** No promotion to a broader stop if the selected profile or launcher disappears. */
    public static String stopApp(ComponentName component, int user, Commands commands) throws Exception {
        if (user < 0) throw new IllegalArgumentException("未确认游戏所属用户");
        String pkg = component.getPackageName();
        String id = String.valueOf(user);
        String launchers = commands.run(null, "/system/bin/cmd", "package", "query-activities",
                "--components", "--user", id, "-a", Intent.ACTION_MAIN, "-c", Intent.CATEGORY_LAUNCHER, "-p", pkg);
        boolean found = false;
        for (String line : launchers.split("\\R")) {
            if (component.equals(ComponentName.unflattenFromString(line.trim()))) { found = true; break; }
        }
        if (!found) return "指定用户下找不到所选游戏的桌面入口";
        boolean binder = ActivityManagerBridge.stop(pkg, user);
        if (!binder) commands.run(null, "/system/bin/am", "force-stop", "--user", id, pkg);
        Log.i("MaaActivity", "stop=" + (binder ? "binder" : "command") + " scope=user");
        return "";
    }

    /** Explicit compatibility policy only. A system picker ordinal is NOT an Android user ID. */
    public static String stopPickerGame(ComponentName component, String allowedGame, Commands commands)
            throws Exception {
        if (!component.getPackageName().equals(allowedGame)) throw new IllegalArgumentException("无效游戏入口");
        commands.run(null, "/system/bin/am", "force-stop", allowedGame);
        Log.i("MaaActivity", "stop=command scope=picker-package");
        return "";
    }
}
