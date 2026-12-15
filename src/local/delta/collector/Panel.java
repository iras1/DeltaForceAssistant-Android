package local.delta.collector;

import android.app.Dialog;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;

/** Shared bottom panel with a pinned title and actions. */
class Panel {
    final Console ui;
    final Main app;
    final Dialog dialog;
    final LinearLayout root, content, footer, header;
    final ScrollView scroll;

    Panel(Console ui,String title){
        this.ui=ui; app=ui.app;
        dialog=new Dialog(app);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        root=ui.column();
        root.setBackground(ui.shape(ui.surface,20));
        root.setPadding(d(16),d(10),d(16),d(12));
        View grip=new View(app);
        grip.setBackground(ui.shape(ui.line,3));
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(d(38),d(4));
        size.gravity=Gravity.CENTER_HORIZONTAL;
        root.addView(grip,size);
        header=ui.row(root);
        TextView caption=ui.flex(header,title,20,ui.ink);
        caption.setTypeface(null,1);
        iconButton(header,"close","关闭",ui.muted,dialog::dismiss);
        content=ui.column();
        footer=ui.column();
        scroll=new ScrollView(app){
            @Override protected void onMeasure(int w,int h){
                int limit=(int)(app.getWindow().getDecorView().getHeight()*.59f);
                if(MeasureSpec.getMode(h)!=MeasureSpec.UNSPECIFIED)limit=Math.min(limit,MeasureSpec.getSize(h));
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(content);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
        root.addView(footer,-1,-2);
        dialog.setContentView(root);
        Window w=dialog.getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        w.setGravity(Gravity.BOTTOM);
        w.setDimAmount(.4f);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.setCanceledOnTouchOutside(true);
    }
    int d(int v){return ui.d(v);}
    ImageView iconButton(LinearLayout row,String icon,String label,int color,Runnable action){
        ImageView v=ui.symbol(row,icon,color,42);
        v.setPadding(d(10),d(10),d(10),d(10));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        v.setContentDescription(label);
        ui.press(v,Color.TRANSPARENT,14);
        v.setOnClickListener(x->action.run());
        return v;
    }
    void show(){
        dialog.show();
        dialog.getWindow().setLayout(-1,-2);
        root.setTranslationY(app.getWindow().getDecorView().getHeight());
        root.animate().translationY(0).setDuration(230).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    void selected(Button b,boolean on){
        ui.press(b,on?ui.tint:ui.soft,12);
        b.setTextColor(on?ui.accent:ui.muted);
        b.setSelected(on);
        b.setTypeface(null,on?1:0);
    }
    void primary(Button b){
        ui.press(b,ui.accent,12);
        b.setTextColor(ui.onAccent);
    }

    static final class Wheels extends Panel {
        final LinearLayout wheels, controls;
        Wheels(Console ui,String title){
            super(ui,title);
            controls=ui.row(content);
            FrameLayout area=new FrameLayout(app);
            content.addView(area,-1,d(178));
            View strip=new View(app);
            strip.setBackground(ui.shape(ui.tint,13));
            area.addView(strip,new FrameLayout.LayoutParams(-1,d(54),Gravity.CENTER));
            wheels=new LinearLayout(app);
            wheels.setGravity(Gravity.CENTER);
            area.addView(wheels,-1,-1);
        }
        NumberPicker wheel(int low,int high,int value,String[] labels){
            NumberPicker picker=new NumberPicker(app);
            picker.setMinValue(low);picker.setMaxValue(high);
            if(labels!=null)picker.setDisplayedValues(labels);
            else picker.setFormatter(v->String.format(java.util.Locale.ROOT,"%02d",v));
            picker.setValue(value);
            picker.setWrapSelectorWheel(true);
            picker.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            picker.setSelectionDividerHeight(0);
            picker.setTextSize(d(22));picker.setTextColor(ui.ink);
            wheels.addView(picker,new LinearLayout.LayoutParams(0,-1,1));
            return picker;
        }
        void actions(Runnable done){
            LinearLayout buttons=ui.row(footer);
            ui.action(buttons,"取消",dialog::dismiss);
            primary(ui.action(buttons,"确定",done));
            show();
        }
        static void quantity(Console ui,int value,IntConsumer done){
            Wheels p=new Wheels(ui,"制造次数");
            String[] labels=new String[100];labels[0]="无限";
            for(int i=1;i<=99;i++)labels[i]=String.valueOf(i);
            NumberPicker q=p.wheel(0,99,value,labels);
            p.actions(()->{p.dialog.dismiss();done.accept(q.getValue());});
        }
    }
}
