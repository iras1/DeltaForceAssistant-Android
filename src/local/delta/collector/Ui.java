package local.delta.collector;

import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

class Ui {
    static final String[] THEMES={"跟随系统","浅色","深色","三角洲行动"};
    static final String[] STATION_ICONS={"chip","tools","flask","shield"};
    final Main app;
    final SharedPreferences prefs;
    int bg, surface, soft, line, ink, muted, accent, onAccent, tint, good, warning, danger;
    boolean dark, delta;
    int theme;
    private int[] stationColors;

    Ui(Main app){
        this.app=app;
        prefs=app.getPreferences(0);
        applyPalette();
    }

    void applyPalette(){
        theme=app.devicePrefs().getInt("appearance",0);
        delta=theme==3;
        int mode=app.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark=theme==2 || delta || (theme==0 && mode==Configuration.UI_MODE_NIGHT_YES);
        bg=delta?0xff0c1314:dark?0xff10131b:0xfff3f5fa;
        surface=delta?0xff192325:dark?0xff1c212e:Color.WHITE;
        soft=delta?0xff263536:dark?0xff282f40:0xffe9eef6;
        line=delta?0xff2e3c3c:dark?0xff303746:0xffe6eaf1;
        ink=delta?0xfff1f8f5:dark?0xfff4f6ff:0xff172238;
        muted=delta?0xffa3b6b3:dark?0xffaab4ca:0xff63708a;
        accent=delta?0xff49edac:dark?0xff92b3ff:0xff285ad9;
        onAccent=dark?0xff0d1928:Color.WHITE;
        tint=delta?0xff143d32:dark?0xff25365c:0xffe8efff;
        good=dark?0xff56dfb0:0xff087c60;
        danger=dark?0xffff8988:0xffcc364b;
        warning=delta?0xffffcf64:dark?0xffffbf70:0xffac5a09;
        stationColors=new int[]{accent,dark?0xffffbf77:0xffb76514,good,delta?0xff82cfec:dark?0xffbda7ff:0xff7550c5};
        String style=delta?"StationDelta":dark?"StationDark":"StationLight";
        app.setTheme(app.getResources().getIdentifier(style,"style",app.getPackageName()));
        Window window=app.getWindow();
        window.setStatusBarColor(bg);
        window.setNavigationBarColor(surface);
        int lightBars=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        window.getDecorView().getWindowInsetsController().setSystemBarsAppearance(dark?0:lightBars,lightBars);
    }

    int d(float n){return app.dp(n);}
    int radius(int size){return delta?Math.max(3,size/2):size;}
    LinearLayout column(){
        LinearLayout box=new LinearLayout(app);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }
    LinearLayout row(LinearLayout parent){
        LinearLayout row=new LinearLayout(app);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row,-1,-2);
        return row;
    }
    void gap(LinearLayout parent,int height){parent.addView(new View(app),1,d(height));}
    void divide(LinearLayout parent,int inset){
        View rule=new View(app);
        rule.setBackgroundColor(line);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,Math.max(1,d(.55f)));
        size.leftMargin=d(inset);
        parent.addView(rule,size);
    }
    GradientDrawable shape(int color,int corners){
        GradientDrawable g=new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(d(radius(corners)));
        return g;
    }
    void press(View view,int color,int corners){
        GradientDrawable mask=shape(Color.WHITE,corners);
        int ripple=dark?0x27ffffff:0x19132c68;
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),shape(color,corners),mask));
    }
    void choiceMenu(View anchor,int width,java.util.List<String> items,int current,
                    java.util.function.IntConsumer select){
        if(items.isEmpty() || !anchor.isAttachedToWindow())return;
        ScrollView scroll=new ScrollView(app);
        GradientDrawable panel=shape(surface,14);
        panel.setStroke(Math.max(1,d(.8f)),dark?0x40ffffff:0x1a14213b);
        scroll.setPadding(d(5),d(5),d(5),d(5));
        LinearLayout list=column();
        scroll.addView(list,-1,-2);
        PopupWindow menu=new PopupWindow(scroll,width,-2,true);
        menu.setBackgroundDrawable(panel);
        menu.setOutsideTouchable(true);
        menu.setElevation(d(8));
        for(int i=0;i<items.size();i++){
            final int index=i;
            boolean selected=i==current;
            TextView item=label(null,items.get(i),14,selected?accent:ink);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setSelected(selected);
            item.setSingleLine();
            item.setEllipsize(android.text.TextUtils.TruncateAt.END);
            item.setMinHeight(d(44));
            item.setPadding(d(selected?10:34),d(5),d(10),d(5));
            if(selected)leading(item,"check",17,accent);
            press(item,selected?tint:surface,10);
            list.addView(item,-1,-2);
            item.setOnClickListener(v->{menu.dismiss();select.accept(index);});
        }
        int room=menu.getMaxAvailableHeight(anchor,d(4));
        list.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1,width-d(10)),View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED);
        int limit=Math.min(room,d(296));
        menu.setHeight(Math.min(list.getMeasuredHeight()+d(10),Math.max(d(54),limit)));
        menu.showAsDropDown(anchor,0,d(4),Gravity.END);
        if(current>0)scroll.post(()->scroll.scrollTo(0,list.getChildAt(current).getTop()-d(44)));
    }
    LinearLayout card(LinearLayout parent){
        LinearLayout box=column();
        box.setBackground(shape(surface,18));
        box.setPadding(d(16),d(13),d(16),d(13));
        parent.addView(box,-1,-2);
        gap(parent,12);
        return box;
    }
    TextView label(LinearLayout parent,String value,float size,int color){
        TextView text=new TextView(app);
        text.setIncludeFontPadding(false);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if(parent!=null)parent.addView(text);
        return text;
    }
    TextView strong(LinearLayout parent,String value,float size,int color){
        TextView text=label(parent,value,size,color);
        text.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return text;
    }
    TextView flex(LinearLayout parent,String value,float size,int color){
        TextView text=label(null,value,size,color);
        parent.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        return text;
    }
    Drawable icon(String name,int size,int color){
        int id=app.getResources().getIdentifier("ui_"+name,"drawable",app.getPackageName());
        Drawable image=app.getDrawable(id).mutate();
        image.setTint(color);
        image.setBounds(0,0,d(size),d(size));
        return image;
    }
    void leading(TextView text,String name,int size,int color){
        text.setCompoundDrawables(icon(name,size,color),null,null,null);
        text.setCompoundDrawablePadding(d(7));
        text.setGravity(Gravity.CENTER_VERTICAL);
    }
    ImageView symbol(LinearLayout parent,String name,int color,int size){
        ImageView view=new ImageView(app);
        view.setImageDrawable(icon(name,size,color));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(view,d(size),d(size));
        return view;
    }
    void heading(LinearLayout parent,String name,String symbol){
        TextView title=strong(parent,name,17,ink);
        leading(title,symbol,19,accent);
    }
    void stationIcon(TextView title,int dept,boolean enabled){
        leading(title,STATION_ICONS[dept],17,enabled?stationColors[dept]:muted);
    }
    TextView stationName(LinearLayout parent,int dept){
        TextView title=strong(parent,Main.DEPT[dept],15,ink);
        stationIcon(title,dept,true);
        gap(parent,5);
        return title;
    }
    LinearLayout pageTitle(LinearLayout parent,String title){
        LinearLayout head=row(parent);
        head.setMinimumHeight(d(44));
        flex(head,title,26,ink).setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        gap(parent,12);
        return head;
    }
    Button action(LinearLayout row,String name,Runnable click){
        Button button=new Button(app);
        button.setText(name);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setIncludeFontPadding(false);
        button.setTextColor(ink);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinimumHeight(0);
        button.setMinHeight(0);
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setPadding(d(5),0,d(5),0);
        press(button,soft,12);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,d(44),1);
        p.setMargins(d(3),d(3),d(3),d(3));
        row.addView(button,p);
        button.setOnClickListener(v->click.run());
        return button;
    }
    Button compact(LinearLayout parent,String text,Runnable action){
        Button button=action(parent,text,action);
        button.setLayoutParams(new LinearLayout.LayoutParams(-2,d(38)));
        button.setTextSize(13);
        button.setPadding(d(13),0,d(13),0);
        button.setTextColor(accent);
        press(button,tint,12);
        return button;
    }
    Switch toggle(LinearLayout parent,String label,boolean value){
        Switch toggle=new Switch(app);
        toggle.setText(label);
        toggle.setTextSize(14);
        toggle.setIncludeFontPadding(false);
        toggle.setTextColor(ink);
        toggle.setMinimumHeight(d(44));
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setSwitchPadding(d(12));
        int[][] states={{android.R.attr.state_checked},{}};
        toggle.setThumbTintList(new ColorStateList(states,new int[]{accent,dark?0xffb0b8c6:0xffffffff}));
        toggle.setTrackTintList(new ColorStateList(states,new int[]{(accent&0xffffff)|0x68000000,dark?0xff475064:0xffbdc6d5}));
        toggle.setChecked(value);
        parent.addView(toggle,-1,-2);
        return toggle;
    }
    LinearLayout segmentGroup(LinearLayout parent){
        LinearLayout group=row(parent);
        group.setBackground(shape(soft,13));
        group.setPadding(d(3),d(3),d(3),d(3));
        return group;
    }
    void segment(Button button,boolean selected){
        button.setLayoutParams(new LinearLayout.LayoutParams(0,d(37),1));
        button.setTextSize(14);
        button.setPadding(0,0,0,0);
        button.setSelected(selected);
        button.setTypeface(Typeface.DEFAULT,selected?Typeface.BOLD:Typeface.NORMAL);
        button.setTextColor(selected?accent:muted);
        press(button,selected?surface:Color.TRANSPARENT,10);
        button.setElevation(selected?d(1):0);
    }
}
