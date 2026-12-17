package local.delta.collector;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.text.style.RelativeSizeSpan;
import android.view.*;
import android.widget.*;

/** Task desk only. Capture is controlled by an explicit opt-in and never by opening a tab. */
final class FeedbackPanel {
    private static final int SAVE=33;
    private final Main app;
    private final Console ui;
    private TextView notice,stamp,recording;
    private Button export,clear;
    private LinearLayout info;
    private boolean exporting;
    FeedbackPanel(Main app,Console ui){
        this.app=app;this.ui=ui;
        ((ScrollView)ui.body.getParent()).setOnScrollChangeListener((v,x,y,oldX,oldY)->pinStatus(y));
    }
    private void pinStatus(int y){
        if(ui.section!=2 || recording==null || recording.getVisibility()!=View.VISIBLE)return;
        int start=ui.body.getTop()+ui.content.getTop()+ui.logHost.getTop()+recording.getTop();
        recording.setTranslationY(Math.max(0,y-start));
    }

    void show(){
        ui.showingOutput=false;
        ui.section=2;
        ui.tab(1);
        ui.logHost.post(()->((ScrollView)ui.body.getParent()).smoothScrollTo(0,ui.content.getTop()));
    }
    private int redBg(){return ui.dark?0xff48252e:0xffffe9ec;}
    private int red(){return ui.dark?0xffffa5ac:0xffb51e37;}
    void header(LinearLayout parent){
        LinearLayout row=new LinearLayout(app){
            @Override protected void onMeasure(int w,int h){
                int width=MeasureSpec.getSize(w);
                float scale=getResources().getConfiguration().fontScale;
                boolean stack=width<ui.d(276*Math.max(1f,scale));
                setOrientation(stack?VERTICAL:HORIZONTAL);
                setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
                View buttons=getChildAt(0);
                LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)buttons.getLayoutParams();
                lp.width=stack?-1:-2;
                LinearLayout.LayoutParams slider=(LinearLayout.LayoutParams)getChildAt(1).getLayoutParams();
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
        Button inactive=ui.showingOutput?live:totals;
        ui.press(inactive,ui.surface,12);inactive.setTextColor(ui.muted);
        boolean on=Diagnostics.enabled();
        if(on){
            GradientDrawable bg=ui.shape(redBg(),12);
            bg.setStroke(Math.max(1,ui.d(1)),red());
            live.setBackground(bg);live.setTextColor(red());live.setTypeface(null,Typeface.BOLD);
        }
        Switch toggle=ui.toggle(row,"",on);
        SpannableString text=new SpannableString("调试模式\n（用于反馈bug）");
        text.setSpan(new RelativeSizeSpan(.80f),5,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        toggle.setText(text);
        toggle.setContentDescription("调试模式（用于反馈bug）");
        toggle.setSwitchPadding(ui.d(5));toggle.setTextSize(13);
        toggle.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        toggle.setTextColor(on?red():ui.muted);
        toggle.setOnClickListener(v->{
            if(!toggle.isChecked()){change(false);return;}
            toggle.setChecked(false);
            new AlertDialog.Builder(app).setTitle("开启调试模式？")
                    .setMessage("开启后持续记录运行步骤、设备状态、虚拟屏和异常信息，任务异常时自动保存虚拟屏画面。画面可能包含昵称、账号等隐私。\n\n仅在本机保存最近的调试日志和最近一次异常，重启后继续记录，直到你关闭。不会自动上传。导出 ZIP 后请检查内容，再发给开发者。")
                    .setNegativeButton("取消",null).setPositiveButton("开启", (d,w)->change(true)).show();
        });
        ui.gap(parent,8);
        recording=ui.strong(parent,"正在持续抓捕运行日志",12,red());
        recording.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        recording.setBackgroundColor(ui.bg);
        recording.setTranslationZ(ui.d(1));
        recording.setPadding(ui.d(4),ui.d(5),0,ui.d(5));
        recording.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->
                pinStatus(((ScrollView)ui.body.getParent()).getScrollY()));
        info=ui.column();parent.addView(info,-1,-2);
        notice=ui.strong(info,"",13,red());
        notice.setLineSpacing(ui.d(2),1);
        notice.setPadding(ui.d(12),ui.d(10),ui.d(12),ui.d(10));
        ui.press(notice,redBg(),12);
        notice.setOnClickListener(v->export());
        stamp=ui.label(info,"",12,ui.muted);
        stamp.setPadding(ui.d(4),ui.d(5),0,ui.d(4));
        LinearLayout actions=ui.row(info);
        export=ui.action(actions,"导出调试 ZIP",this::export);
        ui.press(export,ui.tint,12);export.setTextColor(ui.accent);
        clear=ui.action(actions,"清空调试记录",()->new AlertDialog.Builder(app)
                .setTitle("清空调试记录和异常画面？")
                .setMessage("已导出的 ZIP 和产出日志会保留。调试模式开启时会继续记录。")
                .setNegativeButton("取消",null).setPositiveButton("清空",(d,w)->Diagnostics.clear(this::finish)).show());
        for(Button b:new Button[]{export,clear}){
            b.setMinimumHeight(ui.d(42));b.getLayoutParams().height=-2;
        }
        ui.gap(info,7);
        refreshDebugStatus();
    }
    private void change(boolean on){
        Diagnostics.set(on);
        if(on)ui.showingOutput=false;
        ui.showLogs();
    }
    void refreshDebugStatus(){
        if(info==null || ui.section!=2)return;
        boolean active=Diagnostics.enabled(), busy=Diagnostics.saving;
        boolean records=Diagnostics.hasRecords(), issue=Diagnostics.incidentTime>0;
        info.setVisibility(records || Diagnostics.incidentFailed || Diagnostics.failed()?View.VISIBLE:View.GONE);
        recording.setVisibility(active?View.VISIBLE:View.GONE);
        String message=busy?"正在保存异常现场…":Diagnostics.incidentFailed?"异常现场未能保存，请导出已有日志并检查存储空间":
                issue?(Diagnostics.imageAvailable?"已检测到运行异常并抓捕虚拟屏界面，请导出抓捕文件并发送给开发者":
                        "已检测到运行异常，未获取到有效虚拟屏画面，请导出日志并发送给开发者"):"";
        notice.setVisibility(message.isEmpty()?View.GONE:View.VISIBLE);
        ui.update(notice,message);
        notice.setEnabled(records && !exporting && !busy);
        String detail=Diagnostics.failed()?"部分日志写入失败，请检查存储空间":issue?
                "最近一次异常 · "+Console.stamp(Diagnostics.incidentTime):active?"":"调试已关闭，已有记录仍可导出";
        stamp.setVisibility(detail.isEmpty()?View.GONE:View.VISIBLE);
        ui.update(stamp,detail);
        clear.setEnabled(!exporting && !busy);
        export.setEnabled(records && !exporting && !busy);
        ui.update(export,exporting?"正在导出…":"导出调试 ZIP");
    }
    private void export(){
        if(exporting || Diagnostics.saving || !Diagnostics.hasRecords())return;
        exporting=true;refreshDebugStatus();
        try{
            app.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE,"特勤处调试-"+System.currentTimeMillis()+".zip"),SAVE);
        }catch(ActivityNotFoundException | SecurityException e){finish("无法打开系统文件选择器");}
    }
    private void finish(String message){
        exporting=false;
        if(app.isDestroyed())return;
        refreshDebugStatus();
        if(message!=null)Toast.makeText(app,message,Toast.LENGTH_LONG).show();
    }
    void onResult(int code,int result,Intent data){
        if(code!=SAVE)return;
        if(result!=Activity.RESULT_OK || data==null || data.getData()==null){finish(null);return;}
        exporting=true;
        Diagnostics.export(data.getData(),this::finish);
    }
}
