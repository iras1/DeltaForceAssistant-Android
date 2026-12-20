package local.delta.collector;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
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
    private final PermissionOptions options;
    private LinearLayout details;
    private boolean expanded;
    private static final boolean MI=AutoStartTargets.xiaomi(Build.MANUFACTURER,Build.BRAND);
    private static final int EXTRA=HelperSetup.BACKGROUND|(MI?HelperSetup.VENDOR:0);
    private int generation,verified,connectionId;
    private IScreen checked;
    private boolean configuring;
    private Button autoState,popupState;
    private TextView result;
    private String status="";
    private Button toggle;
    private Button overlay, battery, notifications, alarms, accessibility;

    HomePermissions(Main app, Console desk) {
        this.app = app;
        this.desk = desk;
        options=new PermissionOptions(desk.prefs);
    }

    void showAccessibility(LinearLayout parent) {
        accessibility=setting(parent,"无障碍辅助","自动亮屏不稳定时可尝试开启，此服务不读取屏幕内容，也不执行手势。",
                ()->openSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
    }

    void show(LinearLayout parent) {
        LinearLayout toggleRow = new LinearLayout(app);
        parent.addView(toggleRow, -1, -2);
        details = desk.column();
        expanded=options.expanded();
        toggle = desk.action(toggleRow, expandLabel(), () -> {
            options.setExpanded(!expanded);
            renderExpansion();
        });
        styleToggle();
        parent.addView(details, -1, -2);
        details.setVisibility(expanded ? View.VISIBLE : View.GONE);

        android.widget.Switch automatic=desk.toggle(details,"授权后自动配置其他权限",
                options.automatic());
        automatic.setOnCheckedChangeListener((view,on)->{
            options.setAutomatic(on);
            if(app.service!=null)connected(app.service);
            else {
                status="";
                showResult();
                if(on)loadIfAuthorized();
            }
        });
        hint(details,"开启后，助手会在获得 Shizuku 或 Root 授权并连接服务后，尝试配置下列权限和后台运行权限。关闭开关不会撤销已有授权。");
        result=desk.label(details,"",12,desk.accent);
        showResult();
        desk.gap(details,5);
        String backgroundHint="清理后台也能按时上号的核心权限";
        autoState=setting(details,"后台自启动",backgroundHint+"。请务必手动确认是否开启。",this::autoStart);
        if(AutoStartTargets.popupSettings(Build.MANUFACTURER,Build.BRAND))
            popupState=setting(details,"后台弹出界面",backgroundHint,this::backgroundWindow);
        updateExtra();
        overlay = setting(details, "悬浮窗","在部分使用情况提供悬浮窗口",
                () -> openSettings(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri())));
        battery = setting(details, "电池优化豁免","减少系统省电限制，降低助手在后台等待时被中断的可能。", this::showBatterySettings);
        notifications = setting(details, "本机通知","显示任务进度，方便从通知栏停止任务。", this::showNotificationSettings);
        alarms=setting(details,"精确闹钟","让定时任务尽量准时唤醒手机，未开启时可能延迟。",
                Build.VERSION.SDK_INT<31?null:()->openSettings(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,packageUri())));
        refresh();
    }

    void onAuthorization(boolean authorized){
        if(!options.revealOnce(authorized))return;
        if(details!=null)renderExpansion();
        if(app.service==null && options.automatic())app.timer.post(this::loadIfAuthorized);
    }

    private void loadIfAuthorized(){
        // Never prompt for the control permission on behalf of an optional switch.
        if(app.isFinishing() || app.isDestroyed() || app.service!=null || !app.canStartTask())return;
        if(options.shouldLoad(app.usingRoot()?app.rootVerified:app.shizukuGranted()))app.loadScreenService();
    }

    private void renderExpansion(){
        expanded=options.expanded();
        details.setVisibility(expanded ? View.VISIBLE : View.GONE);
        styleToggle();
        refresh();
    }

    void refresh() {
        if (accessibility != null) permission(accessibility,WakeSupport.connected);
        if (!expanded || overlay == null) return;
        updateExtra();
        PowerManager power = app.getSystemService(PowerManager.class);
        NotificationManager notificationManager = app.getSystemService(NotificationManager.class);
        AlarmManager alarmManager = app.getSystemService(AlarmManager.class);
        permission(overlay,Settings.canDrawOverlays(app));
        permission(battery,power.isIgnoringBatteryOptimizations(app.getPackageName()));
        permission(notifications,notificationManager.areNotificationsEnabled());
        permission(alarms,Build.VERSION.SDK_INT<31 || alarmManager.canScheduleExactAlarms());
        if(!configuring && !status.isEmpty() && (verified&EXTRA)==EXTRA && Settings.canDrawOverlays(app)
                && power.isIgnoringBatteryOptimizations(app.getPackageName())
                && notificationManager.areNotificationsEnabled()
                && (Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms())){
            status="";showResult();
        }
    }

    private void styleToggle() {
        toggle.setText(expandLabel());
        styleDrawer(desk,toggle,expanded);
    }
    static void styleDrawer(Console desk,Button toggle,boolean expanded){
        toggle.setTextColor(desk.muted);
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setPadding(0,0,0,0);
        toggle.setTextSize(13);
        toggle.setMinimumHeight(desk.d(44));
        toggle.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        desk.press(toggle,android.graphics.Color.TRANSPARENT,9);
        toggle.setCompoundDrawables(null,null,desk.icon(expanded?"up":"down",16,desk.muted),null);
    }

    private String expandLabel() {
        return expanded ? "收起其他权限" : "展开其他权限（按需开启）";
    }

    private void showResult(){
        if(result==null)return;
        result.setVisibility(status.isEmpty()?View.GONE:View.VISIBLE);
        desk.update(result,status);
    }
    private int missing(){
        int mask=0;
        if(!Settings.canDrawOverlays(app))mask|=HelperSetup.OVERLAY;
        if(!app.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(app.getPackageName()))
            mask|=HelperSetup.POWER;
        if(Build.VERSION.SDK_INT>=33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                !=PackageManager.PERMISSION_GRANTED)mask|=HelperSetup.NOTIFICATIONS;
        if(Build.VERSION.SDK_INT>=31 && !app.getSystemService(AlarmManager.class).canScheduleExactAlarms())
            mask|=HelperSetup.ALARMS;
        return mask;
    }
    private void vendor(Button button,int bit){
        if(button==null)return;
        boolean known=MI && checked!=null && app.service==checked && (verified&(bit<<8))!=0;
        boolean allowed=known && (verified&bit)!=0;
        renderStatus(button,PermissionOptions.autoAction(known,allowed,options.automatic()),allowed,true);
    }
    private void updateExtra(){
        vendor(autoState,HelperSetup.AUTO);
        vendor(popupState,HelperSetup.POPUP);
    }
    void readStatus(IScreen remote){
        if(remote!=null && !configuring)configure(remote,false);
    }
    void connected(IScreen remote){
        onAuthorization(true);
        int id=++connectionId;
        boolean write=options.automatic();
        configure(remote,write);
        // Some ROMs restore their own policy after the AppOps call returns.
        // Check again without re-applying a revoked permission.
        if(write && MI){
            Runnable verify=()->{
                if(id==connectionId && !app.isDestroyed() && app.service==remote)readStatus(remote);
            };
            app.timer.postDelayed(verify,6000);
            app.timer.postDelayed(verify,30000);
        }
    }
    private void configure(IScreen remote,boolean write){
        final int ticket=++generation;
        if(write || checked!=remote)checked=null;
        configuring=false;
        final int mask;
        try{mask=EXTRA|(write?missing():HelperSetup.READ_ONLY);}
        catch(RuntimeException e){Diagnostics.error("setup.check",e);return;}
        configuring=true;
        if(write || checked==null){
            status=write?"正在配置其他权限…":"正在核对后台权限…";showResult();updateExtra();
        }
        new Thread(()->{
            int bits=0;
            try{
                if(remote==app.service && (!write || options.automatic()))
                    bits=remote.configureHelpers(mask);
                if(Diagnostics.enabled())Diagnostics.event("setup.requested="+mask+" result="+bits);
            }catch(Exception e){Diagnostics.error("setup.request",e);}
            int resultBits=bits;
            app.timer.postDelayed(()->{
                if(ticket!=generation)return;
                configuring=false;
                if(app.isDestroyed() || app.service!=remote){status="";showResult();return;}
                checked=remote;
                verified=resultBits;
                try{
                    int remaining=missing()|(EXTRA&~verified);
                    if(!options.automatic())status="";
                    else status=(verified&HelperSetup.BACKGROUND)!=HelperSetup.BACKGROUND
                            ?"请在电池设置中核对助手是否允许后台运行"
                            :remaining!=0?"部分权限仍需手动设置，请检查下方状态":"";
                    if(Diagnostics.enabled())Diagnostics.event("setup.remaining="+remaining);
                }catch(RuntimeException e){status="请在下方核对授权结果";Diagnostics.error("setup.verify",e);}
                showResult();refresh();
            },600);
        },"assistant-permissions").start();
    }

    private void permission(Button button,boolean granted){
        render(button,granted?"":"授权",button!=alarms || Build.VERSION.SDK_INT>=31);
    }
    void choice(Button button,String action,boolean enabled){
        render(button,action,enabled && !action.isEmpty());
    }
    private void render(Button button,String action,boolean clickable){
        boolean granted=action.isEmpty();
        renderStatus(button,granted?"已授权":action,granted,clickable);
    }
    void renderStatus(Button button,String text,boolean granted,boolean clickable){
        if(!text.contentEquals(button.getText())){
            desk.update(button,text);
            desk.press(button,granted?android.graphics.Color.TRANSPARENT:desk.tint,12);
            button.setTextColor(desk.accent);
            button.setContentDescription(button.getTag()+"，"+text);
        }
        button.setEnabled(clickable);
        button.setClickable(clickable);
        button.setAlpha(granted || clickable?1f:.55f);
    }
    private void hint(LinearLayout parent,String text){
        TextView note=desk.label(parent,text,12,desk.muted);
        note.setPadding(0,0,0,desk.d(9));
    }

    Button setting(LinearLayout parent,String name,String purpose,Runnable open){
        LinearLayout row=desk.row(parent);
        row.setMinimumHeight(desk.d(49));
        desk.flex(row,name,14,desk.ink);
        Button button=desk.compact(row,"",open==null?()->{}:open);
        if(purpose!=null)hint(parent,purpose);
        button.setTag(name);
        button.setMinimumWidth(desk.d(76));
        button.setMinimumHeight(desk.d(40));
        button.setPadding(desk.d(11),desk.d(5),desk.d(11),desk.d(5));
        button.getLayoutParams().height=-2;
        return button;
    }

    // Drop only our legacy sample-tree grant. Existing files stay untouched.
    static void retireSampleTree(Main app){
        String old=app.devicePrefs().getString(SAMPLE_TREE,"");
        if(old.isEmpty())return;
        try{app.getContentResolver().releasePersistableUriPermission(Uri.parse(old),TREE_ACCESS);}
        catch(SecurityException ignored){}
        app.devicePrefs().edit().remove(SAMPLE_TREE).apply();
    }

    void openAppDetails(){openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,packageUri()));}
    private void backgroundWindow(){
        if(!MI){
            app.msg("请在权限管理或特殊应用权限中查找“后台弹出界面”或“后台弹窗”");
            openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,packageUri()));
            return;
        }
        try{
            app.startActivity(new Intent("miui.intent.action.APP_PERM_EDITOR")
                    .setPackage("com.miui.securitycenter").putExtra("extra_pkgname",app.getPackageName()));
        }catch(RuntimeException unavailable){
            openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,packageUri()));
        }
    }
    private void autoStart(){
        for(String target:AutoStartTargets.forBrand(Build.MANUFACTURER,Build.BRAND)){
            try{
                android.content.ComponentName component=android.content.ComponentName.unflattenFromString(target);
                if(component==null)continue;
                android.content.pm.ActivityInfo info=app.getPackageManager().getActivityInfo(component,0);
                if(!info.exported || (info.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM)==0)continue;
                app.startActivity(new Intent().setComponent(component));
                if(MI && checked!=null && checked==app.service && (verified&HelperSetup.AUTO)!=0)
                    android.widget.Toast.makeText(app,"系统已允许自启动，请同时核对手机管家里的开关",android.widget.Toast.LENGTH_SHORT).show();
                return;
            }catch(PackageManager.NameNotFoundException | RuntimeException ignored){}
        }
        android.widget.Toast.makeText(app,"请在应用设置或手机管家中查找自启动和后台运行权限",android.widget.Toast.LENGTH_LONG).show();
        openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,packageUri()));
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
                && (!app.devicePrefs().getBoolean(NOTIFICATIONS_REQUESTED, false)
                || app.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            app.devicePrefs().edit().putBoolean(NOTIFICATIONS_REQUESTED, true).apply();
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
