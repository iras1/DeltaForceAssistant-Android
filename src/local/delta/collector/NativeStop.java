package local.delta.collector;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

/** Visible only while a native-screen round is active. Never requests focus. */
final class NativeStop {
    private TextView stop;
    boolean show(Context context,Runnable cancel){
        if(stop!=null)return true;
        if(!Settings.canDrawOverlays(context))return false;
        Context app=context.getApplicationContext();
        float dp=app.getResources().getDisplayMetrics().density;
        TextView v=new TextView(app);
        v.setText("■ 停止");v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,13);
        v.setTextColor(0xffffffff);v.setGravity(Gravity.CENTER);
        v.setContentDescription("停止原生屏任务");
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(13*dp);bg.setColor(0xff314365);v.setBackground(bg);
        v.setOnClickListener(button->{if(stop==button)cancel.run();});
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(Math.round(dp*66),Math.round(dp*30),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        p.setTitle(NativeLayers.STOP_TITLE);p.setFitInsetsTypes(0);
        p.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
        p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        try{app.getSystemService(WindowManager.class).addView(v,p);stop=v;return true;}
        catch(RuntimeException unavailable){return false;}
    }
    void hide(){
        TextView v=stop;stop=null;
        if(v!=null)try{v.getContext().getSystemService(WindowManager.class).removeViewImmediate(v);}
        catch(RuntimeException ignored){}
    }
}
