package local.delta.collector;

import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.SharedPreferences;
import android.graphics.Point;
import android.view.inputmethod.EditorInfo;
import android.text.*;
import android.text.method.PasswordTransformationMethod;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

final class WakePanel extends Panel {
    private final SharedPreferences prefs;
    private int selected;
    WakePanel(Console ui){
        super(ui,"唤醒解锁");
        prefs=ui.app.devicePrefs();
        selected=WakeSecret.mode(prefs);
        render();
        UnlockRecorder.listen(this::render);
        dialog.setOnDismissListener(d->{UnlockRecorder.listen(null);ui.home.refresh();});
    }
    private void note(String text){ui.gap(content,8);ui.label(content,text,13,ui.muted).setLineSpacing(d(2),1);}
    private void render(){
        content.removeAllViews();footer.removeAllViews();
        note("定时任务和无人值守循环到点时，若手机仍锁定，按所选方式解锁。手动开始任务不触发解锁。");
        ui.gap(content,18);
        ui.strong(content,"定时任务解锁方式",17,ui.ink);ui.gap(content,8);
        LinearLayout group=ui.segmentGroup(content);
        for(int i=0;i<3;i++){
            int method=i;
            Button button=ui.action(group,WakeSecret.LABELS[i],()->{
                selected=method;
                if(method==WakeSecret.NONE || WakeSecret.saved(prefs,method)){
                    prefs.edit().putInt("wakeMethod",method).remove("wakeResult").apply();
                }
                render();
            });
            ui.segment(button,i==selected);
        }
        boolean configured=selected==0 || WakeSecret.saved(prefs,selected);
        if(selected==0){
            note("亮屏后请求系统解除滑动锁屏。有安全锁时仍需本人验证。");
            if(app.getSystemService(KeyguardManager.class).isDeviceSecure())
                ui.label(content,"本机已设置安全锁，可选择 PIN 或手动录制。",13,ui.warning);
        }else{
            boolean pin=selected==WakeSecret.PIN;
            boolean recording=!pin && UnlockRecorder.recording();
            note(pin?"用于数字锁屏。每次到点只输入一次，失败时跳过本轮，下一轮再试。连续 3 次失败会关闭自动解锁。":
                    "点击开始录制后会先锁屏再自动亮屏，你只需像平时一样在系统锁屏上解锁一次；解锁完成即自动结束录制。"
                    +"只录单指操作，不支持指纹和人脸，屏幕尺寸或方向变化后需重录。");
            note("仅在本机加密保存，不随样本导出。自动解锁后，附近的人也能使用手机。");
            if(!pin && !UnlockRecorder.lastMessage().isEmpty())
                ui.label(content,UnlockRecorder.lastMessage(),13,recording?ui.accent:ui.muted);
            ui.gap(content,10);
            LinearLayout actions=ui.row(content);
            Button setup=ui.action(actions,pin?(configured?"更换 PIN":"设置 PIN"):
                    recording?"取消录制":(configured?"重新录制":"开始录制"),
                    ()->{if(pin)editPin();else if(UnlockRecorder.recording())UnlockRecorder.cancel(app);else record();});
            setup.setTextColor(recording?ui.danger:ui.accent);
            if(configured && !recording)ui.action(actions,"清除",()->{
                WakeSecret.clear(prefs,selected);render();
            }).setTextColor(ui.danger);
            if(!configured)note("保存后生效。当前使用"+WakeSecret.LABELS[WakeSecret.mode(prefs)]+"。");
        }
        ui.gap(content,15);ui.divide(content,0);ui.gap(content,12);
        ui.strong(content,"测试",16,ui.ink);
        note("可选 0.5 秒快速测试或 15 秒息屏测试。助手会锁屏、唤醒并检查解锁结果，不会启动游戏。");
        String result=prefs.getString("wakeResult","");
        if(!result.isEmpty())note(result);
        ui.gap(footer,12);
        Button test=ui.action(ui.row(footer),"测试唤醒解锁",()->{
            dialog.dismiss();app.testPatrolWake();
        });
        primary(test);
        if(selected==WakeSecret.NONE && app.getSystemService(KeyguardManager.class).isDeviceSecure()){
            note("本机有安全锁，无法测试无密码解锁。");
            configured=false;
        }
        if(!WakeSecret.enabled(prefs)){
            note("自动解锁已关闭。可在首页开启，或重新保存解锁方式。");
            configured=false;
        }
        test.setEnabled(configured);test.setAlpha(configured?1f:.45f);
    }
    private void save(int method,byte[] bytes){
        try{
            WakeSecret.store(prefs,method,bytes);
            render();
            Toast.makeText(app,"已加密保存，请先测试",Toast.LENGTH_SHORT).show();
        }catch(Exception ignored){Toast.makeText(app,"本机无法加密保存，请重新设置",Toast.LENGTH_LONG).show();}
    }
    private void editPin(){
        Panel panel=new Panel(ui,"设置锁屏 PIN");
        panel.dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        EditText pin=new EditText(app);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setTransformationMethod(new PasswordTransformationMethod());
        pin.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        pin.setFilterTouchesWhenObscured(true);pin.setSaveEnabled(false);
        pin.setSingleLine();pin.setLongClickable(false);
        pin.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});
        pin.setTextColor(ui.ink);pin.setHintTextColor(ui.muted);pin.setHint("输入 4 至 16 位数字");
        pin.setBackground(ui.shape(ui.soft,12));pin.setPadding(d(12),0,d(12),0);
        panel.content.addView(pin,-1,d(48));
        ui.gap(panel.content,10);
        ui.label(panel.content,"保存后允许本机在任务到点时提交该 PIN。可随时在此清除。",13,ui.muted);
        ui.gap(panel.footer,10);
        Button save=ui.action(ui.row(panel.footer),"保存并使用",()->{
            Editable text=pin.getText();
            if(text.length()<4){pin.setError("至少 4 位");return;}
            byte[] digits=new byte[text.length()];
            for(int i=0;i<digits.length;i++)digits[i]=(byte)Character.digit(text.charAt(i),10);
            text.clear();panel.dialog.dismiss();save(WakeSecret.PIN,digits);
        });
        panel.primary(save);
        pin.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        pin.setOnEditorActionListener((v,action,event)->{
            if(action==EditorInfo.IME_ACTION_DONE || (event!=null && event.getKeyCode()==KeyEvent.KEYCODE_ENTER)){
                if(event==null || event.getAction()==KeyEvent.ACTION_UP)save.performClick();
                return true;
            }
            return false;
        });
        panel.dialog.setOnDismissListener(d->pin.getText().clear());
        panel.show();
        pin.requestFocus();
    }
    private void record(){
        if(!app.getSystemService(KeyguardManager.class).isDeviceSecure()){
            Toast.makeText(app,"本机未设置锁屏密码，选择无密码即可",Toast.LENGTH_LONG).show();return;
        }
        UnlockRecorder.start(app);
    }
}
