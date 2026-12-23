package local.delta.collector;

import android.app.Activity;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import com.aliothmoon.maafw.schedule.ScheduleWakeLock;

final class PatrolWake {
    static final String ACTION_OPEN_DUE = "local.delta.collector.OPEN_PATROL_DUE";
    static final String EXTRA_PASS = "local.delta.collector.PASS_TOKEN";
    private static final String CHANNEL = "patrol_due";
    private static final int NOTICE_ID = 34;
    private static final int NOTICE_REQUEST = 34;
    private static final long WAKE_MS = 15_000;
    private static final long WAIT_MS = 120_000;
    private static final long RECHECK_MS = 400;
    private static Attempt active;
    private static PowerManager.WakeLock scheduledWake;

    private PatrolWake() {}

    static boolean isReady(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return power.isInteractive() && !keyguard.isKeyguardLocked() && !keyguard.isDeviceLocked();
    }

    static void wake(Context context) {
        if (ScheduleWakeLock.held(scheduledWake)) return;
        try {
            PowerManager power = context.getSystemService(PowerManager.class);
            if (power == null || power.isInteractive()) return;
            scheduledWake = ScheduleWakeLock.screen(context, WAKE_MS, "delta:scheduledPatrol", true);
        } catch (RuntimeException denied) {
            Diagnostics.event("patrol.alarm.wake.unavailable");
        }
    }

    static void releaseWake() {
        ScheduleWakeLock.release(scheduledWake);
        scheduledWake = null;
    }

    static void openIfLocked(Context context, PatrolAlarmReceiver.Pass pass) {
        if (isReady(context)) return;
        openDue(context,pass);
    }

    static void openDue(Context context, PatrolAlarmReceiver.Pass pass) {
        if(pass.test && isReady(context))return;
        try {
            context.startActivity(deskIntent(context, pass));
            Diagnostics.event("patrol.resume.requested");
        } catch (RuntimeException ignored) {
            Diagnostics.event("patrol.resume.blocked");
            // Android may deny a background launch. The alarm also posts an actionable notice.
        }
    }

    static void notifyDue(Context context, PatrolAlarmReceiver.Pass pass) {
        try { postNotice(context, pass); }
        catch (RuntimeException ignored) { Diagnostics.event("patrol.notice.unavailable"); }
    }

    private static void postNotice(Context context, PatrolAlarmReceiver.Pass pass) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return;
        manager.createNotificationChannel(new NotificationChannel(
                CHANNEL, "定时巡查待处理", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent openDesk = PendingIntent.getActivity(
                context, NOTICE_REQUEST, deskIntent(context, pass),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        boolean locked = keyguard.isKeyguardLocked() || keyguard.isDeviceLocked();
        String message;
        if (pass.test) message = locked ? "请完成系统解锁，查看唤醒测试结果。" : "点此查看唤醒测试结果。";
        else message = ScheduleHints.action(locked);
        String detail = pass.test ? message : message+"\n"+ScheduleHints.recovery(
                AutoStartTargets.popupSettings(android.os.Build.MANUFACTURER,android.os.Build.BRAND));
        Notification notice = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle(pass.test ? "定时唤醒测试已到时" : pass.flowTest ? "流程测试已到时" : "定时巡查待处理")
                .setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(detail))
                .setContentIntent(openDesk)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build();
        manager.notify(NOTICE_ID, notice);
    }

    static void clearNotice(Context context) {
        try { context.getSystemService(NotificationManager.class).cancel(NOTICE_ID); }
        catch (RuntimeException ignored) { Diagnostics.event("patrol.notice.cancel.unavailable"); }
    }

    // Activity entry points run on the main thread.
    static void ensureReady(Activity activity, PatrolAlarmReceiver.Pass pass, Runnable onReady, Runnable onBlocked) {
        if (active != null) active.stop();
        if (isReady(activity)) {
            clearNotice(activity);
            onReady.run();
            return;
        }
        active = new Attempt(activity, pass, onReady, onBlocked);
        active.start();
    }

    static void cancel(Activity activity) {
        if (active != null && active.activity == activity) active.stop();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(Main.class.getSimpleName(), Context.MODE_PRIVATE);
    }

    private static Intent deskIntent(Context context, PatrolAlarmReceiver.Pass pass) {
        return new Intent(context, Main.class).setAction(ACTION_OPEN_DUE).putExtra(EXTRA_PASS, pass.token)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private static final class Attempt {
        private final Activity activity;
        private final PatrolAlarmReceiver.Pass pass;
        private final Runnable onReady;
        private final Runnable onBlocked;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final PowerManager power;
        private final KeyguardManager keyguard;
        private final Runnable recheck = this::check;
        private final long deadline = SystemClock.elapsedRealtime() + WAIT_MS;
        private final boolean dismissEnabled;
        private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                check();
            }
        };
        private boolean observingScreen;
        private boolean requestedDismissal;

        Attempt(Activity activity, PatrolAlarmReceiver.Pass pass, Runnable onReady, Runnable onBlocked) {
            this.activity = activity;
            this.pass = pass;
            this.onReady = onReady;
            this.onBlocked = onBlocked;
            power = activity.getSystemService(PowerManager.class);
            keyguard = activity.getSystemService(KeyguardManager.class);
            SharedPreferences preferences = prefs(activity);
            dismissEnabled = WakeSecret.enabled(preferences);
        }

        void start() {
            try {
                IntentFilter screenFilter = new IntentFilter(Intent.ACTION_USER_PRESENT);
                screenFilter.addAction(Intent.ACTION_SCREEN_ON);
                activity.registerReceiver(screenEvents, screenFilter);
                observingScreen = true;
            } catch (SecurityException ignored) {
                // Polling still rechecks the keyguard state.
            }
            if (dismissEnabled && !keyguard.isDeviceSecure()) activity.setShowWhenLocked(true);
            activity.setTurnScreenOn(true);
            wake(activity);
            if (keyguard.isKeyguardLocked() || keyguard.isDeviceLocked()) {
                PatrolWakeOverlay.show(activity);
            }
            check();
        }

        void check() {
            if (active != this) return;
            handler.removeCallbacks(recheck);
            if (activity.isFinishing() || activity.isDestroyed()) {
                stop();
                return;
            }
            if (SystemClock.elapsedRealtime() >= deadline) {
                block();
                return;
            }
            if (isReady(activity)) {
                stop();
                clearNotice(activity);
                onReady.run();
                return;
            }
            if (dismissEnabled && power.isInteractive() && activity.hasWindowFocus()
                    && (keyguard.isKeyguardLocked() || keyguard.isDeviceLocked())
                    && !requestedDismissal) {
                requestDismissal();
            }
            if (active == this) handler.postDelayed(recheck, RECHECK_MS);
        }

        private void requestDismissal() {
            requestedDismissal = true;
            try {
                keyguard.requestDismissKeyguard(activity, new KeyguardManager.KeyguardDismissCallback() {
                    @Override public void onDismissSucceeded() {
                        check();
                    }

                    @Override public void onDismissCancelled() {
                        block();
                    }

                    @Override public void onDismissError() {
                        block();
                    }
                });
            } catch (SecurityException error) {
                block();
            }
        }

        private void block() {
            if (active != this) return;
            stop();
            notifyDue(activity, pass);
            onBlocked.run();
        }

        private void stop() {
            if (active != this) return;
            active = null;
            handler.removeCallbacks(recheck);
            if (observingScreen) activity.unregisterReceiver(screenEvents);
            PatrolWakeOverlay.hide();
            if (dismissEnabled) activity.setShowWhenLocked(false);
            activity.setTurnScreenOn(false);
        }
    }
}
