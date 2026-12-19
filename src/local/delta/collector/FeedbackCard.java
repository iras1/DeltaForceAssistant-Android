package local.delta.collector;

import android.app.Dialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Compact, scrollable modal using the same palette, type and actions as the task desk. */
final class FeedbackCard {
    final Dialog dialog;
    final LinearLayout body;
    private final Ui ui;
    private final Main app;
    FeedbackCard(Ui ui,String icon,String title,String note,boolean star){
        this.ui=ui;app=ui.app;
        dialog=new Dialog(app);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(app);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setVerticalScrollBarEnabled(false);
        body=ui.column();
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(ui.d(18),ui.d(23),ui.d(18),ui.d(16));
        scroll.addView(body,-1,-2);
        scroll.setBackground(ui.shape(ui.surface,24));
        scroll.setClipToOutline(true);
        ImageView glyph=ui.symbol(body,icon,ui.accent,46);
        glyph.setPadding(ui.d(10),ui.d(10),ui.d(10),ui.d(10));
        glyph.setBackground(ui.shape(ui.tint,16));
        ui.gap(body,13);
        TextView head=ui.strong(body,title,19,ui.ink);
        head.setGravity(Gravity.CENTER);
        head.setLineSpacing(ui.d(3),1);
        head.setAccessibilityHeading(true);
        if(star){
            TextView face=ui.strong(body,"(∠・ω< )⌒☆",16,ui.accent);
            face.setGravity(Gravity.CENTER);
            face.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            face.setPadding(0,ui.d(4),0,0);
            face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        if(!note.isEmpty())paragraph(note);
        dialog.setContentView(scroll);
        Window window=dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setGravity(Gravity.CENTER);
        window.setDimAmount(ui.dark?.66f:.44f);
        dialog.setCanceledOnTouchOutside(true);
    }
    void paragraph(String text){
        ui.gap(body,11);
        TextView detail=ui.label(body,text,14,ui.muted);
        detail.setLineSpacing(ui.d(4),1f);
        detail.setPadding(ui.d(3),0,ui.d(3),0);
        detail.setGravity(Gravity.CENTER);
    }
    void actions(String left,Runnable first,String right,Runnable second,boolean leftPrimary){
        ui.gap(body,17);
        LinearLayout row=ui.row(body);
        boolean stack=right!=null && width()-ui.d(40)<ui.d(250*app.getResources().getConfiguration().fontScale);
        if(stack)row.setOrientation(LinearLayout.VERTICAL);
        button(row,left,first,leftPrimary,stack);
        if(right!=null)button(row,right,second,!leftPrimary,stack);
    }
    private Button button(LinearLayout row,String label,Runnable action,boolean primary,boolean stack){
        Button b=ui.action(row,label,()->{
            if(!dialog.isShowing())return;
            dialog.dismiss();
            if(action!=null)action.run();
        });
        b.setTextSize(14);
        b.setMinHeight(ui.d(46));b.setMinimumHeight(ui.d(46));
        b.setPadding(ui.d(5),ui.d(9),ui.d(5),ui.d(9));
        LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)b.getLayoutParams();
        p.height=ViewGroup.LayoutParams.WRAP_CONTENT;
        if(stack){p.width=-1;p.weight=0;}
        b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        b.setTextColor(primary?ui.onAccent:ui.accent);
        ui.press(b,primary?ui.accent:ui.tint,13);
        return b;
    }
    void saveAction(Runnable save){
        ui.gap(body,17);
        Button button=button(ui.row(body),"保存",null,true,false);
        button.setOnClickListener(v->save.run());
    }
    private int width(){
        int w=app.getWindowManager().getCurrentWindowMetrics().getBounds().width();
        return Math.min(ui.d(382),w-ui.d(w<ui.d(360)?24:36));
    }
    void show(){
        dialog.show();
        dialog.getWindow().setLayout(width(),ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
