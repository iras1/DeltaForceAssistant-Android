package local.delta.collector;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import local.delta.collector.RecognitionResources.Control;
import local.delta.collector.RecognitionResources.Status;

/** Game script, recognition data and recipes. APK updates keep their existing entry points. */
final class ResourcePanel extends Panel {
    private final RecognitionResources host;
    private final TextView active,status;
    private final Button check,back,builtin;
    private final Switch enabled;
    private final Runnable refresh=this::render;
    private boolean binding;

    ResourcePanel(Console ui){
        super(ui,"资源更新");
        host=app.recognition;
        ui.gap(content,6);
        active=ui.strong(content,"",16,ui.ink);
        ui.gap(content,8);
        enabled=ui.toggle(content,"自动更新脚本与配方",false);
        enabled.setOnCheckedChangeListener((button,on)->{
            if(!binding)choose(on?Control.ENABLE:Control.DISABLE);
        });
        if(host.status().configured){
            ui.label(content,"打开助手或开始任务时自动检查。关闭后保留当前版本。",13,ui.muted);
        }
        ui.gap(content,6);
        status=ui.label(content,"",14,ui.ink);
        ui.gap(content,10);
        LinearLayout actions=ui.row(content);
        back=ui.action(actions,"切回上一版",()->choose(Control.PREVIOUS));
        builtin=ui.action(actions,"恢复内置",()->choose(Control.BUILTIN));
        TextView hint=ui.label(content,"回退会关闭自动更新。任务运行中将在本轮结束后切换。",12,ui.muted);
        hint.setPadding(0,d(6),0,d(8));
        if(!host.status().configured){
            actions.setVisibility(View.GONE);
            hint.setVisibility(View.GONE);
        }
        check=ui.action(ui.row(footer),"检查资源更新",()->{host.check(true);render();});
        primary(check);
        dialog.setOnDismissListener(d->root.removeCallbacks(refresh));
    }

    @Override void show(){super.show();render();}

    private void choose(Control control){
        host.control(control);
        render();
    }

    private static void available(View view,boolean enabled){
        view.setEnabled(enabled);
        view.setAlpha(enabled?1f:.48f);
    }

    private void render(){
        root.removeCallbacks(refresh);
        if(!dialog.isShowing())return;
        Status info=host.status();
        ResourceStore.State s=info.state;
        if(!info.changing){
            binding=true;
            enabled.setChecked(s.enabled);
            binding=false;
        }
        available(enabled,info.configured && !info.changing);
        active.setText("当前资源版本："+s.active.displayVersion());
        String text=info.changing?"正在保存设置…":info.message;
        if(!info.changing && s.pending!=null && !info.checking)
            text="本轮结束后切换至"+s.pending.label();
        status.setText(text);
        status.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
        boolean cooling=s.enabled && info.cooldownSeconds>0;
        check.setText(info.checking?"正在检查…":cooling?info.cooldownSeconds+" 秒后可重新检查":"检查资源更新");
        available(check,info.configured && s.enabled && !s.manual && !info.checking && !info.changing && !cooling);
        available(back,!info.changing && s.previous!=null && s.previous!=ResourcePack.BUILTIN);
        available(builtin,!info.changing && (s.active!=ResourcePack.BUILTIN || s.pending!=null));
        if(info.changing || info.checking || s.pending!=null)root.postDelayed(refresh,500);
        else if(cooling)root.postDelayed(refresh,1000);
    }

}
