package local.delta.collector;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

/** Log controls and foreground-only prompts. No persistent feedback banner. */
final class FeedbackPanel {
    private static final int SAVE=33;
    static final String GROUP="1060924199";
    private final Main app;
    private final Console ui;
    private Switch toggle;
    private Dialog current;
    private String exportId;
    private boolean destroyed,exporting;
    FeedbackPanel(Main app,Console ui){this.app=app;this.ui=ui;}
    boolean showing(){return current!=null && current.isShowing();}
    void restore(Bundle state){if(state!=null)exportId=state.getString("feedback.export");}
    void save(Bundle state){if(exportId!=null)state.putString("feedback.export",exportId);}
    void destroy(){
        destroyed=true;
        if(current!=null)current.dismiss();
        current=null;toggle=null;
    }
    void show(){
        ui.showingOutput=false;
        ui.section=2;
        ui.tab(1);
        ui.logHost.post(()->{
            if(!destroyed)((ScrollView)ui.body.getParent()).scrollTo(0,ui.content.getTop());
        });
    }
    private int red(){return ui.dark?0xffff6376:0xffeb153b;}
    void header(LinearLayout parent){
        toggle=headerRow(parent,false);
        ui.gap(parent,8);
        refreshDebugStatus();
    }
    private Switch headerRow(LinearLayout parent,boolean example){
        LinearLayout row=new LinearLayout(app){
            @Override protected void onMeasure(int w,int h){
                int width=MeasureSpec.getSize(w);
                float scale=getResources().getConfiguration().fontScale;
                boolean stack=width<ui.d(278*Math.max(1f,scale));
                setOrientation(stack?VERTICAL:HORIZONTAL);
                setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
                LayoutParams buttons=(LayoutParams)getChildAt(0).getLayoutParams();
                buttons.width=stack?-1:-2;
                LayoutParams slider=(LayoutParams)getChildAt(1).getLayoutParams();
                slider.width=stack?-1:0;
                slider.weight=stack?0:1;
                super.onMeasure(w,h);
            }
        };
        parent.addView(row,-1,-2);
        LinearLayout tabs=ui.row(row);
        Button live=ui.compact(tabs,"运行日志",()->{ui.showingOutput=false;ui.showLogs();});
        tabs.addView(new View(app),ui.d(5),1);
        Button totals=ui.compact(tabs,"产出日志",()->{ui.showingOutput=true;ui.showLogs();});
        for(Button b:new Button[]{live,totals}){
            b.setPadding(ui.d(9),ui.d(7),ui.d(9),ui.d(7));
            b.setMinimumHeight(ui.d(38));b.getLayoutParams().height=-2;
        }
        Button inactive=!example && ui.showingOutput?live:totals;
        ui.press(inactive,ui.surface,12);inactive.setTextColor(ui.muted);
        Switch control=ui.toggle(row,"调试模式",!example && Diagnostics.enabled());
        control.setSwitchPadding(ui.d(6));
        control.setTextSize(14);control.setTextColor(red());
        control.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        control.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        control.setMinHeight(ui.d(46));
        if(!example){
            control.setOnCheckedChangeListener((button,value)->{
                boolean actual=Diagnostics.enabled();
                if(value==actual)return;
                button.setChecked(actual);
                if(showing() || Diagnostics.saving() || Diagnostics.armed())return;
                if(Diagnostics.enabled())Diagnostics.save();
                else confirm();
            });
            control.setOnLongClickListener(v->{
                if(showing() || Diagnostics.saving() || exportId!=null)return true;
                if(Diagnostics.enabled())collect();
                else if(Diagnostics.hasReport())captured(false);
                else toast("暂无已保存的调试日志");
                return true;
            });
        }
        return control;
    }
    // Draw the actual log navigation and switch into an isolated bitmap. No account, log or screen content is read.
    private void location(FeedbackCard card){
        LinearLayout box=ui.column();
        box.setPadding(ui.d(11),ui.d(11),ui.d(11),ui.d(9));
        box.setBackground(ui.shape(ui.bg,15));
        LinearLayout tabs=ui.segmentGroup(box);
        for(String label:new String[]{"制造总览","制造策略","日志"}){
            Button b=ui.action(tabs,label,()->{});
            ui.segment(b,label.equals("日志"));
        }
        ui.gap(box,7);
        Switch sample=headerRow(box,true);
        int width=ui.d(332*Math.max(1f,Math.min(1.6f,app.getResources().getConfiguration().fontScale)));
        box.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int height=box.getMeasuredHeight();
        box.layout(0,0,width,height);
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);
        box.draw(canvas);
        Rect bounds=new Rect();
        sample.getDrawingRect(bounds);box.offsetDescendantRectToMyCoords(sample,bounds);
        float left=bounds.right-sample.getSwitchMinWidth()-sample.getPaint().measureText("调试模式")-ui.d(22);
        left=Math.min(left,bounds.right-ui.d(122));
        Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(ui.d(1.6f));pen.setColor(red());
        canvas.drawRoundRect(new RectF(Math.max(ui.d(4),left),bounds.top+ui.d(2),bounds.right+ui.d(5),bounds.bottom-ui.d(2)),
                ui.d(12),ui.d(12),pen);
        ui.gap(card.body,13);
        ImageView guide=new ImageView(app);
        guide.setAdjustViewBounds(true);guide.setScaleType(ImageView.ScaleType.FIT_CENTER);
        guide.setImageBitmap(image);guide.setContentDescription("任务台，日志，右侧红色的调试模式开关");
        card.body.addView(guide,-1,-2);
    }
    private void present(FeedbackCard card,Diagnostics.Notice owner){
        if(destroyed || app.isFinishing() || showing())return;
        current=card.dialog;
        current.setOnCancelListener(d->{if(owner!=null)Diagnostics.acknowledge(owner);});
        current.setOnDismissListener(d->{if(current==d)current=null;});
        card.show();
    }
    void refreshDebugStatus(){
        if(destroyed)return;
        if(toggle!=null){
            toggle.setChecked(Diagnostics.enabled());
            toggle.setEnabled(!Diagnostics.saving() && !Diagnostics.armed() && exportId==null);
        }
        if(!app.canShowFeedback() || showing() || exportId!=null)return;
        switch(Diagnostics.notice()){
            case INVITE:invite();break;
            case ERROR:failed();break;
            case SAVED:
                if(exporting){exporting=false;Diagnostics.acknowledge(Diagnostics.Notice.SAVED);export();}
                else captured(true);
                break;
            case STORAGE:exporting=false;storage();break;
            default:break;
        }
    }
    // Ends the recording. The file picker opens as soon as the ZIP is complete.
    private void collect(){
        exporting=Diagnostics.enabled();
        Diagnostics.save();
    }
    private void confirm(){
        String tip="重启后，助手会从启动时开始记录详细步骤、应用和特权服务的 logcat，并保留最近的游戏截图，帮助开发者排查问题。";
        FeedbackCard card=new FeedbackCard(ui,"bug","开启调试模式？",tip,false);
        card.paragraph("开启后会一直记录，直到你长按「调试模式」导出。中途报错会弹窗提醒，没有报错也能导出。截图可能含账号信息，记录仅存本机，不会自动上传。"+(app.taskActive()?"重启会停止当前任务。":""));
        card.actions("取消",this::refreshDebugStatus,"重启",()->{
            if(!Diagnostics.arm()){toast("暂时无法准备调试，请检查存储空间");return;}
            refreshDebugStatus();
            try{DebugRestart.open(app,ui.bg,ui.ink);}
            catch(RuntimeException denied){Diagnostics.cancelArm();refreshDebugStatus();toast("重启失败，请重新开启调试模式");}
        },false);
        present(card,null);
    }
    private void invite(){
        Diagnostics.Notice owner=Diagnostics.Notice.INVITE;
        FeedbackCard card=new FeedbackCard(ui,"bug","出现问题了？打开调试模式吧",
                "在「任务台 → 日志」开启调试模式，重新操作一次，就能收集日志和游戏画面，帮助开发者排查问题。",true);
        location(card);
        card.actions("我要开启",()->{
            Diagnostics.acknowledge(owner);
            show();
            ui.logHost.post(()->{if(!destroyed && !showing())confirm();});
        },"小事，我能解决",()->Diagnostics.acknowledge(owner),true);
        present(card,owner);
    }
    private void captured(boolean recent){
        Diagnostics.Notice owner=Diagnostics.Notice.SAVED;
        if(!Diagnostics.hasReport()){Diagnostics.acknowledge(owner);storage();return;}
        FeedbackCard card=new FeedbackCard(ui,"check",recent?"已保存调试日志":"最近一次调试日志",
                "请导出 ZIP 反馈。日志包含手机型号，游戏截图可能含昵称和账号信息，建议检查后私发群主。",recent);
        if(recent)card.paragraph("调试模式已关闭。长按「调试模式」可再次导出。");
        card.actions("导出zip",()->{Diagnostics.acknowledge(owner);export();},
                "前往QQ群",()->{Diagnostics.acknowledge(owner);group();},true);
        present(card,owner);
    }
    private void failed(){
        Diagnostics.Notice owner=Diagnostics.Notice.ERROR;
        FeedbackCard card=new FeedbackCard(ui,"bug","任务出错了，日志已记录",
                "现在导出会同时关闭调试模式。也可以继续记录，之后长按「调试模式」再导出。",false);
        card.paragraph("日志包含手机型号，游戏截图可能含昵称和账号信息，建议检查后私发群主。");
        card.actions("导出zip",()->{Diagnostics.acknowledge(owner);collect();},
                "继续记录",()->Diagnostics.acknowledge(owner),true);
        present(card,owner);
    }
    private void storage(){
        FeedbackCard card=new FeedbackCard(ui,"info","未能保存本次日志",
                "请检查手机剩余空间，再重新打开助手。已有的导出文件不会受到影响。",false);
        card.actions("我知道了",()->Diagnostics.acknowledge(Diagnostics.Notice.STORAGE),null,null,true);
        present(card,Diagnostics.Notice.STORAGE);
    }
    private void group(){
        boolean copied=false;
        try{
            ClipboardManager manager=app.getSystemService(ClipboardManager.class);
            manager.setPrimaryClip(ClipData.newPlainText("QQ群号",GROUP));
            copied=true;
            Toast.makeText(app,"已复制到剪贴板",Toast.LENGTH_SHORT).show();
        }catch(RuntimeException ignored){}
        Intent qq=app.getPackageManager().getLaunchIntentForPackage("com.tencent.mobileqq");
        FeedbackCard card=new FeedbackCard(ui,"copy",copied?"已复制群号"+GROUP:"群号 "+GROUP,
                "请在 QQ 中搜索群号。日志和图片需要你手动发送，建议私发群主。",false);
        if(qq==null)card.actions("我知道了",null,null,null,true);
        else card.actions("打开 QQ",()->{
            try{app.startActivity(qq);}catch(RuntimeException e){toast("请手动打开 QQ 搜索群号");}
        },"我知道了",null,true);
        present(card,null);
    }
    private void toast(String message){if(!destroyed)Toast.makeText(app,message,Toast.LENGTH_LONG).show();}
    private void export(){
        if(exportId!=null || Diagnostics.saving() || !Diagnostics.hasReport())return;
        exportId=Diagnostics.readyId();
        refreshDebugStatus();
        try{
            app.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE,"特勤处调试-"+System.currentTimeMillis()+".zip"),SAVE);
        }catch(ActivityNotFoundException | SecurityException e){
            exportId=null;toast("无法打开系统文件选择器");Diagnostics.retryExport();
        }
    }
    void onResult(int code,int result,Intent data){
        if(code!=SAVE || exportId==null)return;
        if(result!=Activity.RESULT_OK || data==null || data.getData()==null){
            exportId=null;Diagnostics.retryExport();return;
        }
        Diagnostics.export(exportId,data.getData(),failure->{
            exportId=null;
            if(failure!=null){toast(failure);Diagnostics.retryExport();}
            else toast("调试 ZIP 已导出，请核对日志和图片后私发群主");
            refreshDebugStatus();
        });
    }
}
