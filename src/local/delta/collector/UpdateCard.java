package local.delta.collector;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.view.*;
import android.widget.*;
import java.util.Locale;

final class UpdateCard {
    final Console ui;
    final Dialog dialog;
    final LinearLayout box;
    final TextView title;
    private TextView amount,percent;
    private ProgressBar bar;

    UpdateCard(Main app,String heading,String icon){
        ui=app.desk;
        dialog=new Dialog(app);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w=dialog.getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        w.setDimAmount(.42f);
        ScrollView scroll=new ScrollView(app);
        scroll.setBackground(ui.shape(ui.surface,24));
        scroll.setClipToOutline(true);
        box=ui.column();
        int pad=ui.d(21);
        box.setPadding(pad,pad,pad,ui.d(16));
        scroll.addView(box,-1,-2);
        dialog.setContentView(scroll);
        LinearLayout top=ui.row(box);
        ImageView badge=ui.symbol(top,icon,ui.accent,40);
        int inset=ui.d(9);
        badge.setPadding(inset,inset,inset,inset);
        badge.setBackground(ui.shape(ui.tint,13));
        title=ui.strong(top,heading,19,ui.ink);
        title.setPadding(ui.d(11),0,0,0);
    }
    void description(String s){
        if(s.isEmpty())return;
        ui.gap(box,15);
        TextView text=ui.label(box,s,14,ui.muted);
        text.setLineSpacing(ui.d(2),1.08f);
    }
    void version(String current,String target,long size){
        ui.gap(box,16);
        TextView info=ui.strong(box,current+"  →  "+target+(size>0?"    ·    "+mb(size):""),14,ui.accent);
        info.setBackground(ui.shape(ui.tint,12));
        info.setPadding(ui.d(12),ui.d(10),ui.d(12),ui.d(10));
        info.setGravity(Gravity.CENTER);
    }
    private TextView action(String name,boolean primary,Runnable task){
        TextView b=ui.strong(null,name,14,primary?ui.onAccent:ui.ink);
        ui.press(b,primary?ui.accent:ui.soft,14);
        b.setGravity(Gravity.CENTER);
        b.setMinimumHeight(ui.d(48));
        b.setPadding(ui.d(6),ui.d(6),ui.d(6),ui.d(6));
        b.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            public void onInitializeAccessibilityNodeInfo(View v,android.view.accessibility.AccessibilityNodeInfo n){
                super.onInitializeAccessibilityNodeInfo(v,n);
                n.setClassName(Button.class.getName());
            }
        });
        b.setOnClickListener(v->{dialog.dismiss();if(task!=null)task.run();});
        return b;
    }
    void buttons(String left,String right,Runnable yes){
        ui.gap(box,20);
        LinearLayout row=ui.row(box);
        row.addView(action(left,false,null),new LinearLayout.LayoutParams(0,-2,1));
        row.addView(new View(ui.app),ui.d(10),1);
        row.addView(action(right,true,yes),new LinearLayout.LayoutParams(0,-2,1.25f));
    }
    void link(String name,Runnable task){
        ui.gap(box,4);
        TextView b=action(name,false,task);
        ui.press(b,0,12);
        b.setTextColor(ui.muted);
        b.setTextSize(13);
        box.addView(b,-1,-2);
        box.setPadding(box.getPaddingLeft(),box.getPaddingTop(),box.getPaddingRight(),ui.d(6));
    }
    void show(){
        dialog.show();
        int width=ui.app.getWindow().getDecorView().getWidth();
        dialog.getWindow().setLayout(Math.min(ui.d(410),width-ui.d(36)),-2);
    }
    static String mb(long bytes){return String.format(Locale.ROOT,"%.1f MB",bytes/1000000.0);}
    void progress(long size,Runnable cancel){
        ui.gap(box,19);
        LinearLayout row=ui.row(box);
        amount=ui.flex(row,"正在连接…",13,ui.muted);
        percent=ui.strong(row,"",16,ui.accent);
        ui.gap(box,8);
        bar=new ProgressBar(ui.app,null,android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(ui.accent));
        bar.setIndeterminateTintList(ColorStateList.valueOf(ui.accent));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(ui.soft));
        box.addView(bar,-1,ui.d(12));
        update(0,size);
        ui.gap(box,17);
        box.addView(action("取消下载",false,cancel),-1,-2);
        dialog.setOnCancelListener(d->cancel.run());
    }
    void update(long bytes,long size){
        bar.setIndeterminate(size<=0);
        int pct=size>0?(int)Math.min(100,100L*bytes/size):0;
        bar.setProgress(pct);
        amount.setText(mb(bytes)+(size>0?" / "+mb(size):" 已下载"));
        percent.setText(size>0?pct+"%":"");
    }
}
