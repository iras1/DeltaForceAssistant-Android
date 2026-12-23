package local.delta.collector;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/** This lab package never checks, downloads or installs production updates. */
final class AppUpdates {
    static final String REPO="iras1/DeltaForceAssistant-Android";
    static final String BUTTON="本地说明";
    private final Main app;
    AppUpdates(Main app){this.app=app;}
    void onFocus(){}
    void check(boolean manual){
        if(!manual || app.isFinishing() || app.isDestroyed())return;
        new AlertDialog.Builder(app).setTitle("特勤处助手 · 本地验证")
                .setMessage("本机使用独立测试包，设置、授权和任务与正式版分开，不接收正式更新。请先停止其他版本的任务，再同步四站状态。\n\n虚拟屏任务会在需要操作时自动唤醒休眠的主屏，每轮最多一次，最长保亮 90 秒。可能显示锁屏通知，亮屏不会解除锁定。\n\n安卓运行组件基于 MaaFwApp v0.3.0 改编，按 AGPL-3.0 提供本地对应源码。游戏识别与制造规则沿用特勤处助手。")
                .setPositiveButton("知道了",null)
                .setNeutralButton("组件来源",(x,y)->browse("https://github.com/Aliothmoon/MaaFwApp/tree/66ba63ed6f7beb5bfaa712737f8a30715388c227"))
                .show();
    }
    void project(){browse("https://github.com/"+REPO);}
    private void browse(String url){
        try{app.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(RuntimeException ignored){Toast.makeText(app,"未能打开浏览器",Toast.LENGTH_SHORT).show();}
    }
}
