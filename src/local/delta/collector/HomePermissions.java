package local.delta.collector;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class HomePermissions {
    private static final int REQUEST_NOTIFICATIONS = 34;
    private static final String SAMPLE_TREE = "sampleTree";
    private static final String NOTIFICATIONS_REQUESTED = "notificationsRequested";
    private static final int TREE_ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    private final Main app;
    private final Console desk;
    private boolean expanded;
    private Button toggle;
    private TextView overlay, battery, accessibility, notifications, alarms;

    HomePermissions(Main app, Console desk) {
        this.app = app;
        this.desk = desk;
    }

    void show(LinearLayout parent) {
        LinearLayout toggleRow = new LinearLayout(app);
        parent.addView(toggleRow, -1, -2);
        LinearLayout details = desk.column();
        toggle = desk.action(toggleRow, expandLabel(), () -> {
            expanded = !expanded;
            details.setVisibility(expanded ? View.VISIBLE : View.GONE);
            styleToggle();
            refresh();
        });
        styleToggle();
        parent.addView(details, -1, -2);
        details.setVisibility(expanded ? View.VISIBLE : View.GONE);

        overlay = setting(details, "悬浮窗设置",
                () -> openSettings(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri())));
        battery = setting(details, "电池设置", this::showBatterySettings);
        accessibility = setting(details, "无障碍设置",
                () -> openSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        desk.label(details, "用于唤醒测试和收菜后自动锁屏，不读取窗口内容。", 13, desk.muted);
        notifications = setting(details, "通知权限", this::showNotificationSettings);
        if (Build.VERSION.SDK_INT >= 31) {
            alarms = setting(details, "闹钟设置",
                    () -> openSettings(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri())));
        } else {
            alarms = desk.label(details, "精确闹钟 · 系统允许", 14, desk.muted);
        }
    }

    void refresh() {
        if (!expanded || overlay == null) return;
        PowerManager power = app.getSystemService(PowerManager.class);
        NotificationManager notificationManager = app.getSystemService(NotificationManager.class);
        AlarmManager alarmManager = app.getSystemService(AlarmManager.class);
        desk.update(overlay, "悬浮窗 · " + (Settings.canDrawOverlays(app) ? "已授权" : "未授权"));
        desk.update(battery, "电池优化 · " + (power.isIgnoringBatteryOptimizations(app.getPackageName()) ? "已豁免" : "未豁免"));
        desk.update(accessibility, "巡检无障碍 · " + (accessibilityEnabled() ? "已开启" : "未开启"));
        desk.update(notifications, "本机通知 · " + (notificationManager.areNotificationsEnabled() ? "已开启" : "未开启"));
        desk.update(alarms, "精确闹钟 · " + (Build.VERSION.SDK_INT < 31 ? "系统允许"
                : alarmManager.canScheduleExactAlarms() ? "已授权" : "未授权"));
    }

    private void styleToggle() {
        toggle.setText(expandLabel());
        toggle.setTextColor(desk.muted);
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setPadding(0,0,0,0);
        toggle.setLayoutParams(new LinearLayout.LayoutParams(-1,desk.d(40)));
        desk.press(toggle,android.graphics.Color.TRANSPARENT,9);
        toggle.setCompoundDrawables(null,null,desk.icon(expanded?"up":"down",16,desk.muted),null);
    }

    private String expandLabel() {
        return expanded ? "收起其他权限" : "展开其他权限";
    }

    private TextView setting(LinearLayout parent, String button, Runnable open) {
        LinearLayout row = new LinearLayout(app);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row, -1, -2);
        TextView state = desk.label(null, "", 14, desk.muted);
        row.addView(state, new LinearLayout.LayoutParams(0, -2, 2));
        desk.compact(row, button, open);
        row.setMinimumHeight(desk.d(49));
        return state;
    }

    // Drop only our legacy sample-tree grant. Existing files stay untouched.
    static void retireSampleTree(Main app){
        String old=app.getPreferences(0).getString(SAMPLE_TREE,"");
        if(old.isEmpty())return;
        try{app.getContentResolver().releasePersistableUriPermission(Uri.parse(old),TREE_ACCESS);}
        catch(SecurityException ignored){}
        app.getPreferences(0).edit().remove(SAMPLE_TREE).apply();
    }

    private boolean accessibilityEnabled() {
        AccessibilityManager manager = app.getSystemService(AccessibilityManager.class);
        ComponentName expected = new ComponentName(app, PatrolAccessibility.class);
        for (AccessibilityServiceInfo enabled : manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            ServiceInfo service = enabled.getResolveInfo().serviceInfo;
            if (expected.equals(new ComponentName(service.packageName, service.name))) return true;
        }
        return false;
    }

    private void showBatterySettings() {
        PowerManager power = app.getSystemService(PowerManager.class);
        if (!power.isIgnoringBatteryOptimizations(app.getPackageName())) {
            try {
                app.startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri()));
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {
                // Some system builds only expose the battery optimization list.
            }
        }
        openSettings(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
    }

    private void showNotificationSettings() {
        if (Build.VERSION.SDK_INT >= 33
                && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && (!app.getPreferences(0).getBoolean(NOTIFICATIONS_REQUESTED, false)
                || app.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            app.getPreferences(0).edit().putBoolean(NOTIFICATIONS_REQUESTED, true).apply();
            app.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, app.getPackageName()));
    }

    private Uri packageUri() {
        return Uri.fromParts("package", app.getPackageName(), null);
    }

    private void openSettings(Intent intent) {
        try {
            app.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException ignored) {
            app.msg("系统未提供此设置入口");
        }
    }
}
