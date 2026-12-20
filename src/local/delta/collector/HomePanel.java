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
    private Button rootAuthorize;
    private TextView serviceState;
    private Button serviceButton, authorize, unlockButton;
    private Switch unlock,compatibility;
    private LinearLayout modeRow;
    private TextView pickerHint;

    private boolean updatingMode;
    private TextView wakeHint;
    private LinearLayout displayCard;
    private TextView displayTitle, displayDetail;
    private DisplayHint shownHint;
    private LinearLayout gameRows;
    private String shownEntry;

    HomePanel(Main app,Console desk){
        this.app=app;
        this.desk=desk;
        permissions=new HomePermissions(app,desk);
    }

    void show(LinearLayout parent){
        // Use the installed variant label so every Beta build identifies itself.
        String label=app.getApplicationInfo().loadLabel(app.getPackageManager()).toString();
        LinearLayout header=desk.pageTitle(parent,label);
        TextView appTitle=(TextView)header.getChildAt(0);
        appTitle.setMaxLines(1);
        appTitle.setAutoSizeTextTypeUniformWithConfiguration(15,26,1,android.util.TypedValue.COMPLEX_UNIT_SP);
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
        desk.heading(controller,"安卓控制器","phone");
        desk.gap(controller,16);
        desk.displayChoices(controller);

        desk.gap(controller,8);
        gameRows=desk.column();
        controller.addView(gameRows,-1,-2);
        shownEntry=null;
        desk.divide(controller,0);
        SharedPreferences choice=app.getPreferences(0);
        modeRow=desk.row(controller);
        TextView modeTitle=desk.strong(modeRow,"兼容模式",14,desk.ink);
        modeTitle.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1f));
        compatibility=desk.toggle(modeRow,"",choice.getBoolean("visualPicker",false));
        compatibility.setLayoutParams(new LinearLayout.LayoutParams(-2,desk.d(44)));
        compatibility.setContentDescription("兼容模式");
        modeRow.setOnClickListener(v->{if(compatibility.isEnabled())compatibility.toggle();});
        pickerHint=desk.label(controller,"",12,desk.muted);
        pickerHint.setPadding(0,0,0,desk.d(6));
        compatibility.setOnCheckedChangeListener((v,on)->{
            if(updatingMode)return;
            if(app.canChangeEntry()){
                choice.edit().putBoolean("visualPicker",on).apply();
                if(!on){
                    choice.edit().putBoolean("confirmDirect",true).apply();
                    app.catalog.refresh(true);
                }
                else if(!Pinky.user(app.entry).isEmpty())choice.edit().putInt("pickerOrdinal",0).putInt("pickerCount",-1).apply();
            }
            refresh();
        });

        LinearLayout access=desk.card(parent);
        desk.heading(access,"权限管理","shield");
        desk.gap(access,10);
        TextView required=desk.label(access,"必需权限 · 二选一",14,desk.muted);
        required.setGravity(Gravity.CENTER_VERTICAL);
        required.setMinimumHeight(desk.d(40));
        authorize=permissions.setting(access,"Shizuku",null,()->ShizukuSetup.select(app));
        desk.divide(access,0);
        rootAuthorize=permissions.setting(access,"Root",null,app::authorizeRoot);
        if(ScreenCompat.showRootHint(Build.VERSION.SDK_INT)){
            TextView rootHint=desk.label(access,"若 Root 创建虚拟屏失败，可尝试通过无线调试或电脑 ADB 启动 Shizuku。",12,desk.muted);
            rootHint.setPadding(0,0,0,desk.d(8));
        }
        desk.divide(access,0);
        permissions.show(access);
        desk.divide(access,0);
        TextView keepAlive=desk.label(access,"即使已授予全部权限，系统仍可能在清理后台时终止助手进程，导致手机无法按时唤醒。建议在系统的「最近任务」中锁定本应用。",12,desk.muted);
        keepAlive.setLineSpacing(desk.d(2),1f);
        keepAlive.setPadding(0,desk.d(10),0,0);

        LinearLayout wakeCard=desk.card(parent);
        LinearLayout wakeHeader=desk.row(wakeCard);
        TextView title=desk.flex(wakeHeader,"自动唤醒",17,desk.ink);
        title.setTypeface(null,Typeface.BOLD);
        desk.leading(title,"moon",19,desk.accent);
        unlockButton=desk.compact(wakeHeader,"解锁设置",()->new WakePanel(desk).show());
        desk.label(wakeCard,"后台调度与锁屏手势设计参考 Aliothmoon/MaaFwApp",12,desk.muted);
        SharedPreferences prefs=app.devicePrefs();
        TextView wakeInfo=desk.label(wakeCard,"到点上号时，助手会自动唤醒屏幕。开启「自动解锁」后，助手还会尝试解锁。上号操作中途息屏会影响脚本运行，其余时间无需亮屏。",12,desk.muted);
        wakeInfo.setLineSpacing(desk.d(2),1f);
        wakeInfo.setPadding(0,desk.d(5),0,desk.d(10));
        desk.divide(wakeCard,0);
        unlock=desk.toggle(wakeCard,"自动解锁",WakeSecret.enabled(prefs));
        unlock.setOnCheckedChangeListener((view,checked)->{
            prefs.edit().putBoolean("patrolUnlock",checked).apply();
            app.patrolWakeSettingsChanged();
        });
        wakeHint=desk.label(wakeCard,"",12,desk.muted);
        desk.gap(wakeCard,10);
        desk.divide(wakeCard,0);
        permissions.showAccessibility(wakeCard);
        refresh();
    }

    private void refreshDisplayHint(){
        if(app.nativeMode()){
            if(shownHint==null && displayCard.isClickable())return;
            shownHint=null;
            displayCard.setBackground(desk.shape(desk.tint,16));
            displayTitle.setText("原生屏 · 将会持续占用屏幕");
            displayTitle.setTextColor(desk.ink);
            desk.leading(displayTitle,"info",17,desk.accent);
            displayDetail.setText("游戏在前台运行时，助手需要后台运行权限。若任务中断，可点此检查电池优化设置。仅建议在虚拟屏运行异常时使用。");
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
            SharedPreferences p=app.devicePrefs();
            boolean editable=canChange && !app.testWaiting();
            unlock.setEnabled(editable);

            if(editable)unlock.setChecked(WakeSecret.enabled(p));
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
            permissions.choice(authorize,present?"打开":"安装",selectable);
        }else permissions.choice(authorize,"可选".equals(choice.shizukuAction)?(granted?"切换":"授权"):choice.shizukuAction,selectable);
        permissions.choice(rootAuthorize,"可选".equals(choice.rootAction)?"授权":choice.rootAction,selectable);
        permissions.onAuthorization(granted || app.rootVerified);
        permissions.refresh();

        String entry=app.entry==null?"":app.entry;
        boolean editable=app.canChangeEntry();
        boolean game=entry.startsWith(GuidePolicy.GAME+"/");
        boolean byOrder=game && desk.prefs.getBoolean("visualPicker",false);
        modeRow.setVisibility(game?View.VISIBLE:View.GONE);
        compatibility.setEnabled(editable);
        updatingMode=true;
        compatibility.setChecked(byOrder);
        updatingMode=false;
        pickerHint.setVisibility(game?View.VISIBLE:View.GONE);
        desk.update(pickerHint,byOrder?"请点击“搜索分身”，期间不要操控手机，避免影响软件识别。":"识别不到游戏分身或启动出现异常时，请开启兼容模式");
        int count=desk.prefs.getInt("pickerCount",0);
        int ordinal=desk.prefs.getInt("pickerOrdinal",0);
        String current=entry+"#"+desk.prefs.getBoolean("confirmDirect",false)+"#"+editable+"#"+byOrder+"#"+app.catalog.revision()
                +"#"+app.catalog.scanning()+"#"+app.usingRoot()+"#"+granted
                +"#"+count+"#"+ordinal+"#"+app.searching+"#"+Profiles.index(app).getString("enabled","");
        if(!current.equals(shownEntry)){
            gameRows.removeAllViews();

            if(byOrder)renderPicker(count,ordinal,editable);
            else renderEntries(entry,editable,granted);
        }
        shownEntry=current;
    }

    private void renderPicker(int count,int ordinal,boolean editable){
        String search=app.searching?"搜索中…":"搜索分身";
        if(count<2||count>99){
            Button button=gameButton(GuidePolicy.GAME,"三角洲行动",search,app::searchCopies);
            button.setEnabled(editable);
            return;
        }
        for(int i=1;i<=count;i++){
            if(i>1)desk.divide(gameRows,52);
            String name="三角洲行动 · "+number(i);
            String signature=desk.prefs.getString("pickerSignature","");
            String key=ProfileEntries.picker(count,signature,i);
            copySwitch(new ProfileEntries.Entry(Pinky.component(app.entry),key,name,i,count,signature),i,editable);
        }
        LinearLayout footer=desk.row(gameRows);
        desk.flex(footer,"按系统弹窗顺序排列",12,desk.muted);
        desk.compact(footer,app.searching?search:"重新搜索分身",app::searchCopies).setEnabled(editable);
        desk.gap(gameRows,8);
    }

    static String number(int i){
        String digits="零一二三四五六七八九";
        if(i>=100)return String.valueOf(i);
        if(i<10)return digits.substring(i,i+1);
        return (i<20?"":digits.substring(i/10,i/10+1))+"十"+(i%10==0?"":digits.substring(i%10,i%10+1));
    }

    private void renderEntries(String entry,boolean editable,boolean granted){
        ComponentName component=ComponentName.unflattenFromString(Pinky.component(entry));
        String pkg=component==null?GuidePolicy.GAME:component.getPackageName();
        String primary=Pinky.component(entry);
        PackageManager pm=app.getPackageManager();
        String label="三角洲行动";
        if(!GuidePolicy.GAME.equals(pkg)){
            try{label=pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString();}
            catch(PackageManager.NameNotFoundException e){label=pkg;}
        }
        if(component==null || !Pinky.user(entry).isEmpty()){
            android.content.Intent launch=pm.getLaunchIntentForPackage(pkg);
            if(launch!=null&&launch.getComponent()!=null)primary=launch.getComponent().flattenToString();
        }
        java.util.List<String> rows=app.catalog.rows(primary);
        if(rows.isEmpty()){
            desk.label(gameRows,"请前往「设置」选择游戏启动入口",13,desk.muted);
            return;
        }
        if(rows.size()==1){
            String value=rows.get(0);
            LinearLayout single=gameRow(value,label);
            if(!entry.isEmpty() && !entry.equals(value))
                single.setOnClickListener(v->app.chooseDirect(value,"三角洲行动"));
            // A scan that hasn't finished must not replace a previously selected clone.
            if(editable && (entry.isEmpty() || desk.prefs.getBoolean("confirmDirect",false)
                    && !app.catalog.scanning() && (app.catalog.known() || Pinky.user(entry).isEmpty()))){
                String title=label;
                gameRows.post(()->{
                    if(app.desk==desk && app.canChangeEntry() && entry.equals(app.entry)
                            && !desk.prefs.getBoolean("visualPicker",false) && app.catalog.rows(value).size()==1)
                        app.chooseDirect(value,title);
                });
            }
        }
        if(rows.size()>1)for(int i=0;i<rows.size();i++){
            String value=rows.get(i);
            String name=label+" · "+number(i+1);
            String savedLabel=i==0?label:label+"（分身"+(i==1?"":" "+i)+"）";

            boolean picked=value.equals(entry) && !desk.prefs.getBoolean("confirmDirect",false);
            if(i>0)desk.divide(gameRows,52);
            if(GuidePolicy.GAME.equals(pkg)){
                copySwitch(new ProfileEntries.Entry(value,ProfileEntries.direct(value),name,0,0,""),i+1,editable);
                continue;
            }
            Button pick=gameButton(value,name,"",()->app.chooseDirect(value,savedLabel));
            pick.setSelected(picked);
            pick.setTag(name+(i==0?"，本体":"，分身"));

            permissions.renderStatus(pick,picked?"已选择":"选择",picked,!picked && editable);
        }
        if(app.catalog.scanning())desk.label(gameRows,"正在检测分身…",12,desk.muted);
        else if(!app.catalog.known()){
            String hint=app.usingRoot()?"加载 Root 服务后检测分身":granted?"加载服务后可重新检测分身":"授权 Shizuku 或加载 Root 服务后检测分身";
            desk.label(gameRows,hint,12,desk.muted);
        }else if(!entry.isEmpty()&&!rows.contains(entry)){
            desk.label(gameRows,"上次选择的分身未检测到，请重新选择。",12,desk.warning);
        }
        if(!app.catalog.known()&&!Pinky.user(entry).isEmpty())
            desk.label(gameRows,"上次选择："+desk.prefs.getString("entryLabel",label),12,desk.muted);
    }
    private void copySwitch(ProfileEntries.Entry item,int order,boolean editable){
        boolean checked=Profiles.selected(app,item.key);
        if(checked)Profiles.rememberOrder(app,item.key,order);
        LinearLayout row=gameRow(item.component,item.label);
        Switch button=desk.toggle(row,"",checked);
        button.setLayoutParams(new LinearLayout.LayoutParams(-2,desk.d(44)));
        button.setContentDescription(item.label);
        button.setEnabled(editable && !item.key.isEmpty());
        row.setOnClickListener(v->{if(button.isEnabled())button.performClick();});
        button.setOnClickListener(v->{
            Profiles.toggle(app,item,order,button.isChecked());
            button.setChecked(Profiles.selected(app,item.key));
        });
    }

    private Button gameButton(String entry,String name,String text,Runnable action){
        Button result=desk.compact(gameRow(entry,name),text,action);
        result.setMinimumWidth(desk.d(76));
        return result;
    }
    private LinearLayout gameRow(String entry,String name){
        // Direct rows carry a launcher component and optional Android user ID.
        // Resolver rows only carry the common package name.
        int slash=entry.indexOf('/');
        String pkg=slash<0?entry:entry.substring(0,slash);
        String user=Pinky.user(entry);
        PackageManager pm=app.getPackageManager();
        LinearLayout game=desk.row(gameRows);
        game.setPadding(0,desk.d(4),0,desk.d(4));
        ImageView icon=new ImageView(app);
        game.addView(icon,desk.d(42),desk.d(42));
        try{icon.setImageDrawable(pm.getApplicationIcon(pkg));}
        catch(PackageManager.NameNotFoundException missing){icon.setImageDrawable(desk.icon("phone",35,desk.muted));}
        LinearLayout info=desk.column();
        info.setPadding(desk.d(10),0,desk.d(6),0);
        game.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        desk.strong(info,name,15,desk.ink);
        TextView subtitle=desk.label(info,user.isEmpty()?pkg:pkg+"@"+user,12,desk.muted);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        return game;
    }
}
