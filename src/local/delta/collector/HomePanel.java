package local.delta.collector;

import android.content.ComponentName;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

final class HomePanel {
    private final Main app;
    private final Console desk;
    final HomePermissions permissions;
    private TextView rootState;
    private Button rootAuthorize;
    private TextView serviceState, permissionState, application, packageName;
    private Button serviceButton, authorize, open, select, unlockButton;
    private Switch unlock;
    private TextView wakeHint;
    private LinearLayout displayCard;
    private TextView displayTitle, displayDetail;
    private DisplayHint shownHint;
    private ImageView appIcon;
    private String iconPackage;

    HomePanel(Main app,Console desk){
        this.app=app;
        this.desk=desk;
        permissions=new HomePermissions(app,desk);
    }

    void show(LinearLayout parent){
        LinearLayout header=desk.pageTitle(parent,"特勤处助手");
        try{
            String version=app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionName;
            TextView versionLabel=desk.label(header,"v"+version,13,desk.muted);
            versionLabel.setPadding(0,0,desk.d(10),0);
        }catch(PackageManager.NameNotFoundException ignored){}
        Button update=desk.compact(header,"检查更新",()->app.updates.check(true));

        update.setTextColor(desk.accent);
        desk.press(update,desk.soft,12);

        LinearLayout hero=desk.column();
        hero.setBackground(new Landscape(desk.delta,desk.dark,false));
        hero.setClipToOutline(true);
        hero.setOutlineProvider(new android.view.ViewOutlineProvider(){
            @Override public void getOutline(View view,android.graphics.Outline outline){
                outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),desk.d(desk.radius(21)));
            }
        });
        hero.setPadding(desk.d(19),desk.d(16),desk.d(12),desk.d(16));
        parent.addView(hero,-1,-2);
        desk.label(hero,"服务状态",13,0xeaffffff);
        desk.gap(hero,3);
        serviceState=desk.strong(hero,"",22,Color.WHITE);
        desk.gap(hero,15);
        serviceButton=desk.compact(desk.row(hero),"",()->{
            if(app.bound)app.closeScreenService();
            else app.loadScreenService();
            refresh();
        });
        desk.press(serviceButton,Color.WHITE,13);
        serviceButton.setTextColor(desk.delta?0xff11553d:0xff254bb2);
        serviceButton.setTypeface(null,Typeface.BOLD);
        desk.gap(parent,14);

        displayCard=desk.column();
        displayCard.setPadding(desk.d(15),desk.d(11),desk.d(15),desk.d(11));
        parent.addView(displayCard,-1,-2);
        displayTitle=desk.strong(displayCard,"",14,desk.ink);
        desk.gap(displayCard,5);
        displayDetail=desk.label(displayCard,"",13,desk.ink);
        displayDetail.setLineSpacing(desk.d(2),1f);
        shownHint=null;
        refreshDisplayHint();
        desk.gap(parent,12);

        LinearLayout controller=desk.card(parent);
        LinearLayout controllerHead=desk.row(controller);
        desk.flex(controllerHead,"安卓控制器",17,desk.ink).setTypeface(null,Typeface.BOLD);
        select=desk.compact(controllerHead,"选择本机应用",app::chooseApp);
        desk.gap(controller,8);
        desk.displayChoices(controller);
        desk.gap(controller,12);
        LinearLayout game=desk.row(controller);
        appIcon=new ImageView(app);
        iconPackage=null;
        game.addView(appIcon,desk.d(42),desk.d(42));
        LinearLayout info=desk.column();
        info.setPadding(desk.d(10),0,desk.d(6),0);
        game.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        application=desk.strong(info,"",15,desk.ink);
        packageName=desk.label(info,"",12,desk.muted);
        packageName.setSingleLine(true);
        packageName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        open=desk.compact(game,"打开",()->{desk.tab(1);app.open();});
        open.setContentDescription("打开游戏");
        open.setTextColor(desk.onAccent);
        desk.press(open,desk.accent,12);
        desk.gap(controller,2);

        LinearLayout access=desk.card(parent);
        desk.heading(access,"权限管理","shield");
        desk.gap(access,6);
        TextView required=desk.label(access,"必需权限 · 二选一",14,desk.muted);
        required.setGravity(Gravity.CENTER_VERTICAL);
        required.setMinimumHeight(desk.d(40));
        LinearLayout permissionRow=desk.row(access);
        desk.flex(permissionRow,"Shizuku",14,desk.ink);
        permissionState=desk.label(permissionRow,"",14,desk.good);
        authorize=desk.compact(permissionRow,"授权",()->ShizukuSetup.select(app));
        permissionRow.setMinimumHeight(desk.d(42));
        desk.divide(access,0);
        LinearLayout rootRow=desk.row(access);
        desk.flex(rootRow,"Root",14,desk.ink);
        rootState=desk.label(rootRow,"",14,desk.good);
        rootAuthorize=desk.compact(rootRow,"授权",app::authorizeRoot);
        rootRow.setMinimumHeight(desk.d(42));
        desk.divide(access,0);
        permissions.show(access);

        LinearLayout wakeCard=desk.card(parent);
        LinearLayout wakeHeader=desk.row(wakeCard);
        TextView title=desk.flex(wakeHeader,"自动唤醒",17,desk.ink);
        title.setTypeface(null,Typeface.BOLD);
        desk.leading(title,"moon",19,desk.accent);
        unlockButton=desk.compact(wakeHeader,"唤醒解锁",()->new WakePanel(desk).show());
        SharedPreferences prefs=app.getPreferences(0);
        TextView wakeInfo=desk.label(wakeCard,"到点上号时，助手会自动唤醒屏幕。开启「自动解锁」后，助手还会尝试解锁。上号操作中途息屏会影响脚本运行，其余时间无需亮屏。",12,desk.muted);
        wakeInfo.setLineSpacing(desk.d(2),1f);
        wakeInfo.setPadding(0,desk.d(5),0,desk.d(10));
        desk.divide(wakeCard,0);
        unlock=desk.toggle(wakeCard,"自动解锁",prefs.getBoolean("patrolUnlock",false));
        unlock.setOnCheckedChangeListener((view,checked)->{
            prefs.edit().putBoolean("patrolUnlock",checked).apply();
            app.patrolWakeSettingsChanged();
        });
        wakeHint=desk.label(wakeCard,"",12,desk.muted);
        refresh();
    }

    private void showChoice(TextView state,Button button,String label,String action,boolean enabled){
        boolean selected=action.isEmpty();
        desk.update(state,label);
        state.setTextColor(selected?desk.good:desk.warning);
        state.setPadding(0,0,selected || label.isEmpty()?0:desk.d(8),0);
        desk.update(button,action);
        button.setVisibility(selected?View.GONE:View.VISIBLE);
        button.setEnabled(enabled);
    }

    private void refreshDisplayHint(){
        if(app.nativeMode()){
            if(shownHint==null && displayCard.isClickable())return;
            shownHint=null;
            displayCard.setBackground(desk.shape(desk.tint,16));
            displayTitle.setText("原生屏 · 允许助手在后台运行");
            displayTitle.setTextColor(desk.ink);
            desk.leading(displayTitle,"info",17,desk.accent);
            displayDetail.setText("游戏会占用前台。若打开后任务停住，点此查看助手的电池优化权限。只建议备用机以及虚拟屏出现问题时使用。");
            displayDetail.setTextColor(desk.ink);
            displayCard.setOnClickListener(v->permissions.openAppDetails());
            return;
        }
        if(displayCard.isClickable()){
            displayCard.setOnClickListener(null);
            displayCard.setClickable(false);
        }
        int sdk=Build.VERSION.SDK_INT;
        DisplayHint hint=DisplayHint.resolve(sdk,app.live?app.displayMode:"");
        if(hint==shownHint)return;
        shownHint=hint;
        int ink=hint.ink(desk.dark);
        displayCard.setBackground(desk.shape(hint.background(desk.dark),16));
        String release=sdk==32?"12L":Build.VERSION.RELEASE;
        displayTitle.setText("Android "+release+" · "+hint.title);
        displayTitle.setTextColor(ink);
        desk.leading(displayTitle,hint==DisplayHint.INDEPENDENT?"check":"info",17,ink);
        displayDetail.setText(hint.detail);
        displayDetail.setTextColor(ink);
    }

    void refresh(){
        if(serviceState==null)return;
        refreshDisplayHint();
        boolean transitioning=app.serviceTransitioning();
        boolean canChange=!app.busy && !app.taskActive() && !transitioning;
        desk.update(serviceState,app.live?(app.nativeMode()?"原生屏已启动":"虚拟屏运行中"):app.sleeping?"等待下次上线":
                transitioning?"服务切换中":app.service!=null?"服务已就绪":"服务未加载");
        desk.update(serviceButton,app.bound?"关闭所有服务":"加载所有服务");
        serviceButton.setEnabled(canChange);
        serviceButton.setAlpha(canChange?1f:.64f);
        if(unlockButton!=null){
            SharedPreferences p=app.getPreferences(0);
            boolean editable=canChange && !app.testWaiting();
            unlock.setEnabled(editable);
            if(editable)unlock.setChecked(p.getBoolean("patrolUnlock",false));
            unlockButton.setEnabled(editable);
            unlockButton.setAlpha(unlockButton.isEnabled()?1f:.55f);
            String hint=!unlock.isChecked()?"如有锁屏，需手动解锁":
                    "解锁方式 · "+WakeSecret.LABELS[WakeSecret.mode(p)];
            String last=p.getString("wakeResult","");
            desk.update(wakeHint,hint+(last.isEmpty()?"":"\n"+last));
        }
        boolean running=app.shizukuRunning();
        boolean granted=running && app.shizukuGranted();
        ControlAccess choice=ControlAccess.resolve(app.usingRoot(),app.rootVerified,running,granted);
        boolean selectable=canChange && !app.testWaiting() && !UnlockRecorder.recording();
        ControlAccess.ManagerAction action=ControlAccess.managerAction(ShizukuSetup.installed(app),running,granted);
        if(action!=ControlAccess.ManagerAction.AUTHORIZE){
            boolean present=action==ControlAccess.ManagerAction.OPEN;
            showChoice(permissionState,authorize,present?"未运行":"未安装",present?"打开":"安装",selectable);
        }else showChoice(permissionState,authorize,choice.shizukuState,choice.shizukuAction,selectable);
        showChoice(rootState,rootAuthorize,choice.rootState,choice.rootAction,selectable);
        permissions.refresh();

        ComponentName component=ComponentName.unflattenFromString(AppProfile.base(app.entry==null?"":app.entry));
        String pkg=component==null?"":component.getPackageName();
        String name=desk.prefs.getString("entryLabel","");
        desk.update(application,component==null?"尚未选择应用":name.isEmpty()?pkg:name);
        desk.update(packageName,app.live && !app.entry.equals(app.activeEntry)?"运行中 · "+app.activePackage:pkg);
        if(!pkg.equals(iconPackage)){
            iconPackage=pkg;
            try{appIcon.setImageDrawable(app.getPackageManager().getApplicationIcon(pkg));}
            catch(PackageManager.NameNotFoundException missing){appIcon.setImageDrawable(desk.icon("phone",35,desk.muted));}
        }
        select.setEnabled(canChange);
        open.setEnabled(canChange);
        open.setAlpha(canChange?1f:.5f);
        select.setAlpha(canChange?1f:.5f);
    }
}

