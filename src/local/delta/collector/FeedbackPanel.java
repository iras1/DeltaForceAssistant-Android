package local.delta.collector;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import java.io.*;

/** One in-memory incident. Only a user-selected document receives a copy. */
final class FeedbackPanel {
    private static final int SAVE=32;
    private static final int SAVE_DEBUG=33;
    private TextView recording;
    private Button saveDebug;
    private boolean exporting;
    private final Main app;
    private final Console ui;
    private LinearLayout panel,links;
    private TextView empty,summary;
    private ImageView preview;
    private EditText note;
    private Button export,details;
    private boolean expanded;
    private Bitmap image;
    private String log="",reason="",source="";
    private FeedbackReport pending;

    FeedbackPanel(Main app,Console ui){this.app=app;this.ui=ui;}

    void build(){
        String draft=note==null?"":note.getText().toString();
        if(panel!=null)ui.body.removeView(panel);
        panel=ui.column();
        ui.body.addView(panel,-1,-2);
        LinearLayout card=ui.card(panel);
        ui.heading(card,"异常样本采集","camera");
        Switch debug=ui.toggle(card,"调试模式",Diagnostics.enabled());
        recording=ui.label(card,"",12,ui.muted);
        ui.gap(card,5);
        ui.label(card,"先开启，再复现问题。记录机型、运行状态、游戏进程与退出原因、显示屏与焦点、图层送帧、画面统计和异常堆栈。保留最近约 4 MB，重启后继续，直到手动关闭。不含截图和输入内容，不自动上传。",12,ui.muted);
        ui.gap(card,8);
        LinearLayout debugActions=ui.row(card);
        saveDebug=ui.action(debugActions,"导出调试日志",this::exportDebug);
        ui.press(saveDebug,ui.tint,12);saveDebug.setTextColor(ui.accent);
        ui.action(debugActions,"清空调试日志",()->new AlertDialog.Builder(app)
                .setTitle("清空本机调试日志？").setMessage("不会删除已导出的文件。调试模式开启时会继续生成新记录。")
                .setNegativeButton("取消",null).setPositiveButton("清空",(d,w)->Diagnostics.clear(this::debugResult)).show());
        debug.setOnCheckedChangeListener((v,on)->{Diagnostics.set(on);renderDebug();});
        renderDebug();
        ui.gap(card,14);
        ui.label(card,"画面与反馈",14,ui.ink);
        ui.gap(card,8);
        LinearLayout buttons=ui.row(card);
        Button snap=ui.action(buttons,"捕捉游戏画面",this::capture);
        ui.press(snap,ui.tint,12);snap.setTextColor(ui.accent);
        ui.action(buttons,"收起采集工具",()->{expanded=false;refreshVisibility();});
        ui.gap(card,9);
        FrameLayout slot=new FrameLayout(app){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int width=MeasureSpec.getSize(widthSpec);
                super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(width*9/16,MeasureSpec.EXACTLY));
            }
        };
        slot.setBackground(ui.shape(ui.soft,12));
        slot.setClipToOutline(true);
        card.addView(slot,-1,-2);
        empty=ui.label(null,"捕捉后在此预览游戏画面",13,ui.muted);
        empty.setGravity(Gravity.CENTER);
        slot.addView(empty,-1,-1);
        preview=new ImageView(app);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setContentDescription("反馈画面预览");
        slot.addView(preview,-1,-1);
        ui.gap(card,10);
        summary=ui.label(card,"",13,ui.ink);
        summary.setMaxLines(5);
        links=ui.row(card);
        details=ui.compact(links,"查看异常日志",()->new AlertDialog.Builder(app)
                .setTitle("异常日志").setMessage(log).setPositiveButton("关闭",null).show());
        ui.flex(links,"",12,ui.muted);
        ui.compact(links,"清空",()->{
            if(image==null && log.isEmpty() && note.length()==0)return;
            new AlertDialog.Builder(app).setTitle("清空本次反馈？").setMessage("将清除画面、日志和描述，已导出的文件不受影响。")
                    .setNegativeButton("取消",null).setPositiveButton("清空",(d,w)->{
                        image=null;log="";source="";reason="";note.setText("");render();
                    }).show();
        });
        ui.gap(card,10);
        note=new EditText(app);
        note.setTextColor(ui.ink);note.setHintTextColor(ui.muted);note.setTextSize(14);
        note.setHint("遇到了什么问题？可补充操作步骤和预期结果");
        note.setMinLines(3);note.setMaxLines(6);
        note.setGravity(Gravity.TOP|Gravity.START);
        note.setBackground(ui.shape(ui.soft,12));
        int pad=ui.d(12);
        note.setPadding(pad,pad,pad,pad);
        note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1500)});
        note.setText(draft);
        card.addView(note,-1,-2);
        ui.gap(card,9);
        ui.label(card,"仅保留最近一次异常，退出应用后可能丢失。请检查画面中的账号信息，反馈不会自动上传。",12,ui.muted);
        ui.gap(card,7);
        LinearLayout actions=ui.row(card);
        export=ui.action(actions,"导出反馈 ZIP",this::save);
        ui.press(export,ui.accent,12);export.setTextColor(ui.onAccent);
        Button submit=ui.action(actions,"提交反馈（待开放）",()->{});
        submit.setEnabled(false);submit.setTextColor(ui.muted);submit.setTextSize(12);
        refreshVisibility();render();
    }
    void refreshVisibility(){
        if(panel!=null)panel.setVisibility(expanded && ui.section==0?View.VISIBLE:View.GONE);
        if(recording!=null)renderDebug();
    }
    private void renderDebug(){
        recording.setText(Diagnostics.failed()?"部分记录写入失败，请检查存储空间":Diagnostics.enabled()
                ?"正在记录 · 收起面板后继续":"已停止 · 已有日志仍可导出");
        recording.setTextColor(Diagnostics.failed()?ui.danger:Diagnostics.enabled()?ui.accent:ui.muted);
        saveDebug.setEnabled(!exporting);
    }
    void refreshDebugStatus(){
        if(expanded && recording!=null && Diagnostics.failed())renderDebug();
    }
    private void exportDebug(){
        if(exporting)return;
        if(!Diagnostics.hasRecords()){debugResult("暂无调试日志，请先开启调试模式并复现问题");return;}
        exporting=true;renderDebug();
        try{
            app.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                    .putExtra(Intent.EXTRA_TITLE,"特勤处调试-"+System.currentTimeMillis()+".txt"),SAVE_DEBUG);
        }catch(ActivityNotFoundException | SecurityException e){debugFinished("无法打开系统文件选择器");}
    }
    private void debugFinished(String message){exporting=false;debugResult(message);}
    private void debugResult(String message){
        if(app.isDestroyed())return;
        renderDebug();
        if(message!=null)Toast.makeText(app,message,Toast.LENGTH_LONG).show();
    }
    void show(){
        expanded=true;
        ui.section=0;
        ui.tab(1);
        panel.post(()->((ScrollView)ui.body.getParent()).smoothScrollTo(0,panel.getTop()));
    }
    void failure(String message,String recent,Bitmap stopped){
        image=stopped;
        String time=Console.stamp(System.currentTimeMillis());
        source=stopped==null?"":"异常画面 · "+time;
        String[] lines=recent.split("\n",3);
        String step=lines.length>1?lines[1]:"未记录";
        reason="停止步骤 · "+step+"\n"+message.split("\n",2)[0];
        log=time+"\n停止步骤 · "+step+"\n"+message+"\n\n最近运行记录（新到旧）\n"
                +recent.substring(0,Math.min(3000,recent.length()));
        render();
    }
    private void capture(){
        if(!app.live || app.gameFrames==null){Toast.makeText(app,"虚拟屏未连接，请先打开游戏",Toast.LENGTH_SHORT).show();return;}
        Bitmap shot;
        try{shot=app.gameFrames.snapshot();}catch(RuntimeException e){shot=null;}
        if(shot==null){Toast.makeText(app,"尚未收到有效画面，请稍后重试",Toast.LENGTH_SHORT).show();return;}
        image=shot;
        source="手动捕捉 · "+Console.stamp(System.currentTimeMillis());
        render();
    }
    private void render(){
        preview.setImageBitmap(image);
        empty.setVisibility(image==null?View.VISIBLE:View.GONE);
        summary.setText((source.isEmpty()?"":source+"\n")+(reason.isEmpty()?"暂无异常记录":reason));
        details.setVisibility(log.isEmpty()?View.GONE:View.VISIBLE);
        links.setVisibility(image==null && log.isEmpty()?View.GONE:View.VISIBLE);
        export.setEnabled(pending==null);
    }
    private void save(){
        if(pending!=null)return;
        if(image==null && log.isEmpty() && note.getText().toString().trim().isEmpty()){
            Toast.makeText(app,"请先捕捉游戏画面或填写描述",Toast.LENGTH_SHORT).show();return;
        }
        String version="";
        try{version=app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionName;}
        catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        pending=new FeedbackReport(image,"特勤处助手 "+version+"\n"+source+"\n反馈描述\n"+note.getText()+"\n",log);
        render();
        try{
            app.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                    .putExtra(Intent.EXTRA_TITLE,"特勤处反馈-"+System.currentTimeMillis()+".zip"),SAVE);
        }catch(ActivityNotFoundException | SecurityException e){complete("无法打开系统文件选择器");}
    }
    void onResult(int code,int res,Intent data){
        if(code==SAVE_DEBUG){
            if(res!=Activity.RESULT_OK || data==null || data.getData()==null){debugFinished(null);return;}
            exporting=true;renderDebug();
            Diagnostics.export(data.getData(),this::debugFinished);
            return;
        }
        if(code!=SAVE || pending==null)return;
        if(res!=Activity.RESULT_OK || data==null || data.getData()==null){pending=null;render();return;}
        Uri uri=data.getData();
        FeedbackReport report=pending;
        new Thread(()->{
            try{
                report.write(app.getContentResolver().openOutputStream(uri,"wt"));
                app.runOnUiThread(()->complete("已导出反馈 ZIP"));
            }catch(IOException | RuntimeException e){app.runOnUiThread(()->complete("导出失败，请重新选择保存位置"));}
        },"feedback-export").start();
    }
    private void complete(String message){
        pending=null;
        if(app.isDestroyed())return;
        render();
        Toast.makeText(app,message,Toast.LENGTH_LONG).show();
    }
}
