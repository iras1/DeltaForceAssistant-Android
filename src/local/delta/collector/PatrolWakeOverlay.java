package local.delta.collector;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

final class PatrolWakeOverlay {
    private static TextView text;
    private static WindowManager windows;

    static void show(Context context){
        if(text!=null || !Settings.canDrawOverlays(context))return;
        Context app=context.getApplicationContext();
        float density=app.getResources().getDisplayMetrics().density;
        TextView view=new TextView(app);
        view.setText("特勤处巡检 · 等待解锁");
        view.setTextSize(14); view.setTextColor(0xffe6f7ea);
        int pad=Math.round(12*density);
        view.setPadding(pad,pad/2,pad,pad/2);
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(0xff1d282a);bg.setCornerRadius(pad);view.setBackground(bg);
        WindowManager.LayoutParams params=new WindowManager.LayoutParams(-2,-2,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;params.y=Math.round(48*density);
        params.alpha=0.78f;
        WindowManager manager=app.getSystemService(WindowManager.class);
        try{manager.addView(view,params);windows=manager;text=view;}
        catch(SecurityException|WindowManager.BadTokenException ignored){}
    }
    static void hide(){
        if(text!=null){
            try{windows.removeViewImmediate(text);}catch(IllegalArgumentException ignored){}
            text=null;windows=null;
        }
    }
}
