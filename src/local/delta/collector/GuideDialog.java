package local.delta.collector;

import android.app.Dialog;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

final class GuideDialog extends Dialog {
    private final Main app;
    private final Console ui;
    private final GuidePolicy clock;
    private final boolean first;
    private boolean reading,agreed,foreground,focused;
    private String selection;
    private CheckBox consent;
    private Button next;
    private TextView countdown;
    private LinearLayout body;
    private Bitmap picture;
    private Dialog viewer;
    private final Runnable tick=this::updateClock;

    GuideDialog(Main app,boolean first,Bundle saved){
        super(app);
        this.app=app;
        this.ui=app.desk;
        this.first=first;
        clock=new GuidePolicy(saved==null?0:saved.getLong("guideVisible"));
        agreed=!first || (saved!=null && saved.getBoolean("guideNext"));
        reading=!agreed;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCancelable(!first);
        setCanceledOnTouchOutside(!first);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        getWindow().setGravity(Gravity.CENTER);
        if(first && agreed)selection=selectGame();
        render();
    }
    private int dp(int value){return ui.d(value);}
    void save(Bundle state){
        if(!first)return;
        state.putLong("guideVisible",clock.elapsed(SystemClock.elapsedRealtime()));
        state.putBoolean("guideNext",agreed);
    }
    @Override public void show(){
        super.show();
        int width=app.getWindowManager().getCurrentWindowMetrics().getBounds().width();
        getWindow().setLayout(Math.min(dp(460),width-dp(24)),ViewGroup.LayoutParams.WRAP_CONTENT);
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){
        super.onWindowFocusChanged(hasFocus);
        focused=hasFocus;
        visibility();
    }
    void foreground(boolean value){foreground=value;visibility();}
    private void visibility(){
        clock.visible(SystemClock.elapsedRealtime(),first && !agreed && foreground && focused && isShowing());
        updateClock();
    }
    private void updateClock(){
        ui.timer.removeCallbacks(tick);
        if(!first || agreed || !foreground || !focused || !isShowing())return;
        long now=SystemClock.elapsedRealtime();
        int left=clock.seconds(now);
        consent.setEnabled(left==0);
        next.setEnabled(clock.allow(now,consent.isChecked()));
        next.setAlpha(next.isEnabled()?1f:.45f);
        countdown.setVisibility(left==0?View.GONE:View.VISIBLE);
        if(left>0){
            countdown.setText("请阅读风险提示，"+left+" 秒后可勾选");
            ui.timer.postDelayed(tick,1000-clock.elapsed(now)%1000);
        }
    }
    @Override public void dismiss(){
        ui.timer.removeCallbacks(tick);
        if(viewer!=null)viewer.dismiss();
        super.dismiss();
    }
    private Button action(LinearLayout row,String label,boolean primary,Runnable click){
        Button button=ui.action(row,label,click);
        button.setSingleLine(false);
        button.setEllipsize(null);
        button.setPadding(dp(6),dp(10),dp(6),dp(10));
        button.setMinimumHeight(dp(46));
        button.getLayoutParams().height=ViewGroup.LayoutParams.WRAP_CONTENT;
        if(primary){
            ui.press(button,ui.accent,12);
            button.setTextColor(ui.onAccent);
        }
        return button;
    }
    private void render(){
        LinearLayout panel=ui.column();
        panel.setBackground(ui.shape(ui.surface,22));
        panel.setPadding(dp(16),dp(16),dp(16),dp(12));
        ScrollView scroll=new ScrollView(app);
        body=ui.column();
        body.setPadding(dp(3),0,dp(3),dp(10));
        scroll.addView(body,-1,-2);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
        LinearLayout head=ui.row(body);
        ImageView badge=new ImageView(app);
        badge.setImageDrawable(app.getApplicationInfo().loadIcon(app.getPackageManager()));
        head.addView(badge,dp(44),dp(44));
        LinearLayout titles=ui.column();
        titles.setPadding(dp(12),0,0,0);
        head.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        ui.strong(titles,reading?"使用前请阅读":"快速使用指南",21,ui.ink);
        ui.gap(titles,3);
        ui.label(titles,first && !agreed?"特勤处助手  ·  1 / 2":first && !reading?"特勤处助手  ·  2 / 2":"特勤处助手",12,ui.muted);
        ui.gap(body,16);
        if(reading)risks();else instructions();
        ui.gap(panel,6);
        LinearLayout footer=ui.row(panel);
        if(!agreed){
            action(footer,"拒绝并退出",false,()->{dismiss();app.finishAndRemoveTask();});
            next=action(footer,"下一步",true,()->{
                if(!clock.allow(SystemClock.elapsedRealtime(),consent.isChecked()))return;
                agreed=true;
                selection=selectGame();
                reading=false;
                render();
                visibility();
            });
            next.setEnabled(false);
            next.setAlpha(.45f);
            consent.setOnCheckedChangeListener((box,checked)->updateClock());
        }else if(reading){
            action(footer,"返回指南",true,()->{reading=false;render();});
        }else{
            action(footer,"安全说明",false,()->{reading=true;render();});
            action(footer,"完成",true,()->{
                if(first && !app.completeGuide())return;
                dismiss();
            });
        }
        setContentView(panel);
    }
    private void paragraph(LinearLayout parent,String text,int color){
        TextView line=ui.label(parent,text,14,color);
        line.setLineSpacing(dp(3),1);
    }
    private void copyLine(LinearLayout box,String label,String value,int color){
        TextView line=ui.label(box,label+" · "+value,14,color);
        line.setPaintFlags(line.getPaintFlags()|Paint.UNDERLINE_TEXT_FLAG);
        line.setLineSpacing(dp(3),1);
        line.setPadding(0,dp(6),0,dp(6));
        line.setMinimumHeight(dp(44));
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setContentDescription(label+"，"+value+"，点击复制");
        line.setOnClickListener(v->{
            try{
                ClipboardManager clipboard=app.getSystemService(ClipboardManager.class);
                if(clipboard==null)throw new IllegalStateException();
                clipboard.setPrimaryClip(ClipData.newPlainText(label,value));
                if(Build.VERSION.SDK_INT<33)
                    Toast.makeText(app,label+"已复制",Toast.LENGTH_SHORT).show();
            }catch(RuntimeException unavailable){
                Toast.makeText(app,"复制失败，请手动输入",Toast.LENGTH_SHORT).show();
            }
        });
    }
    private void risks(){
        LinearLayout box=ui.column();
        box.setBackground(ui.shape(ui.dark?0xff372d20:0xfffff4dd,15));
        box.setPadding(dp(14),dp(14),dp(14),dp(14));
        body.addView(box,-1,-2);
        int color=ui.dark?0xffffdfa0:0xff774906;
        ui.leading(ui.strong(box,"账号与软件风险",16,color),"shield",18,color);
        ui.gap(box,9);
        paragraph(box,"特勤处助手是第三方非官方工具。助手会在虚拟屏或原生屏上识别游戏画面，模拟点击和滑动。使用原生屏时，游戏会占用手机前台。",color);
        ui.gap(box,10);
        paragraph(box,"自动化操作可能违反游戏规则。账号可能进入观察期、受到限制，甚至被封禁。具体处理以游戏方为准。",color);
        ui.gap(box,10);
        paragraph(box,"本软件完全免费。助手需要读取屏幕、模拟操作等敏感权限。为保护设备和账号安全，请仅从项目 GitHub 发布页或更新与反馈 QQ 群下载，切勿安装来源不明的修改版。",color);
        ui.gap(box,5);
        copyLine(box,"GitHub","https://github.com/"+AppUpdates.REPO,color);
        copyLine(box,"更新与反馈 QQ 群",FeedbackPanel.GROUP,color);
        if(agreed)return;
        ui.gap(body,12);
        consent=new CheckBox(app);
        consent.setEnabled(false);
        consent.setChecked(false);
        consent.setSaveEnabled(false);
        consent.setSingleLine(false);
        consent.setTextSize(14);
        consent.setTextColor(ui.ink);
        consent.setText("我已了解软件来源、权限用途及账号风险，自愿继续。");
        consent.setPadding(dp(6),dp(10),dp(10),dp(10));
        consent.setBackground(ui.shape(ui.soft,12));
        body.addView(consent,-1,-2);
        ui.gap(body,6);
        countdown=ui.label(body,"请阅读风险提示，5 秒后可勾选",13,ui.muted);
    }
    private void step(String title,String detail){
        ui.strong(body,title,16,ui.accent);
        ui.gap(body,5);
        paragraph(body,detail,ui.ink);
        ui.gap(body,15);
    }
    private void modeGuide(String mode,String detail){
        LinearLayout block=ui.column();
        block.setBackground(ui.shape(ui.soft,12));
        block.setPadding(dp(12),dp(10),dp(12),dp(10));
        body.addView(block,-1,-2);
        ui.strong(block,mode,14,ui.ink);
        ui.gap(block,4);
        paragraph(block,detail,ui.ink);
        ui.gap(body,9);
    }
    private void instructions(){
        String status=selection==null?"请在首页核对游戏，如需切换，请前往「设置」中的「游戏启动入口」。":selection;
        step("01   确认游戏与登录",status+" 首次使用请自行登录并完成验证。助手暂不支持回归奖励、回归任务等特殊弹窗，请先手动处理。托管前请确认游戏能自动登录。");
        step("02   选择运行方式并打开游戏","在首页「安卓控制器」选择运行方式。选择 Shizuku 或 Root 并授权，助手会自动加载服务。已有授权可点「加载所有服务」。核对权限后，先在安卓控制器中确认本体或分身，再到任务台点「打开游戏」。");
        ui.strong(body,"03   手动进入特勤处并同步四站",16,ui.accent);
        ui.gap(body,8);
        modeGuide("虚拟屏运行（默认）","在任务台点上方预览区进入全屏，手动进入特勤处，再用手机的返回操作退出全屏。");
        modeGuide("原生屏运行","游戏会占用手机前台。直接在游戏中手动进入特勤处，再切回助手。");
        paragraph(body,"两种模式都在「任务台 → 制造总览」点「同步四站状态」。同步时请保持亮屏并解锁。原生屏会自动切回游戏，请等同步结束再切换应用。同步后核对各站等级、产物和剩余时间。",ui.ink);
        ui.gap(body,10);
        image();
        step("04   设置预算，试跑一次","在「制造策略」选择配方。默认补料不限额。若只想使用库存，请开启「限制每站补料预算」，将四站预算都设为 0。建议先选「仅执行一次」，在旁观察整轮操作，再启用托管。");
        ui.strong(body,"常见问题",16,ui.accent);
        ui.gap(body,8);
        modeGuide("运行时为什么没有声音？","「任务台 → 更多选项 → 静音」默认开启。助手优先只静音游戏，设备不支持或无法区分分身时会静音全部媒体，包括音乐和视频。游戏仍可能让其他播放器暂停。进入等待或停止时解除本轮静音。强制停止后如仍无声，请检查媒体音量或重启游戏。");
        modeGuide("分身功能出现问题怎么办？","使用分身功能时，首先保证您开了分身功能。先停止任务。开启兼容模式，点「搜索分身」，搜索时不要操作手机。核对入口后再打开游戏。若入口名称重复，可关闭兼容模式，按系统用户选择直启。");
        modeGuide("服务连不上怎么办？","先等自动重试结束。使用 Shizuku 时确认服务已启动且助手已获授权，使用 Root 时到管理器检查授权。再回首页点「加载所有服务」。");
        modeGuide("画面卡住或同步失败怎么办？","保持亮屏解锁，检查登录验证和活动弹窗。原生屏运行时请留在游戏中。任务结束后核对四站状态和购买结果，确认没有重复操作风险再试。");
    }
    private void image(){
        if(picture==null){
            try(InputStream in=app.getAssets().open("guide_task.jpg")){
                picture=BitmapFactory.decodeStream(in);
            }catch(IOException ignored){}
        }
        if(picture==null){ui.label(body,"示意图加载失败，请在「任务台 → 制造总览」找到「同步四站状态」。",14,ui.warning);return;}
        ImageView preview=new ImageView(app);
        preview.setImageBitmap(picture);
        preview.setAdjustViewBounds(true);
        preview.setMaxHeight(dp(340));
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setContentDescription("虚拟屏示例，上方是预览区，下方是两种模式共用的同步四站状态按钮，点击放大");
        preview.setOnClickListener(v->zoom());
        body.addView(preview,-1,-2);
        ui.label(body,"虚拟屏示例 · 点击图片放大",12,ui.accent).setGravity(Gravity.CENTER);
        ui.gap(body,16);
    }
    private void zoom(){
        viewer=new Dialog(app,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        ImageView large=new ImageView(app);
        large.setImageBitmap(picture);
        large.setAdjustViewBounds(true);
        large.setContentDescription("虚拟屏任务台示意图，点击关闭");
        large.setOnClickListener(v->viewer.dismiss());
        ScrollView scroll=new ScrollView(app);
        scroll.addView(large,-1,-2);
        viewer.setContentView(scroll);
        viewer.setOnDismissListener(d->viewer=null);
        viewer.show();
    }
    private String selectGame(){
        PackageManager pm=app.getPackageManager();
        try{
            Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            if(!Pinky.user(app.entry).isEmpty())return "已保留之前选择的分身。";
            ComponentName saved=ComponentName.unflattenFromString(app.entry);
            GuidePolicy.Candidates games=new GuidePolicy.Candidates();
            for(ResolveInfo result:pm.queryIntentActivities(query,0)){
                ActivityInfo a=result.activityInfo;
                if(a==null || !a.exported || !a.enabled || !a.applicationInfo.enabled)continue;
                ComponentName component=new ComponentName(a.packageName,a.name);
                if(component.equals(saved))return "已保留之前选择的应用，请在首页核对。";
                games.add(a.packageName,component.flattenToString(),result.loadLabel(pm).toString());
            }
            String match=games.unique();
            if(match!=null){
                app.entry=match;
                ui.prefs.edit().putString("entry",match).putString("entryLabel","三角洲行动").apply();
                ui.home.refresh();
                return "已自动选择《三角洲行动》。";
            }
            if(!app.entry.isEmpty()){
                app.entry="";
                ui.prefs.edit().remove("entry").remove("entryLabel").apply();
                ui.home.refresh();
            }
            return (games.matches.size()>1?"发现多个游戏入口。":"未找到可确认的游戏入口。")+"请在「设置」的「游戏启动入口」中手动选择《三角洲行动》。";
        }catch(RuntimeException unavailable){
            return "无法确认游戏入口，请在「设置」的「游戏启动入口」中手动核对。";
        }
    }
}
