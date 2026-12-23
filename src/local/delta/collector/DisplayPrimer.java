// Local Delta Assistant adapter, 2026-12-21. Use the allocated MaaFwApp display's actual name.
package local.delta.collector;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
import android.view.Gravity;
import com.aliothmoon.maafw.constant.DefaultDisplayConfig;

/** A temporary, separate task on a newly allocated secondary display only. */
public final class DisplayPrimer extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        int id=getIntent().getIntExtra("targetDisplay",-1);
        if(id<=0 || getDisplay()==null || getDisplay().getDisplayId()!=id
                || !DefaultDisplayConfig.VD_NAME.equals(getDisplay().getName())){
            finishAndRemoveTask();
            return;
        }
        TextView text=new TextView(this);
        text.setText("正在准备虚拟屏…");
        text.setGravity(Gravity.CENTER);
        text.setTextColor(0xffd6e6ff);
        text.setBackgroundColor(0xff152439);
        text.setOnTouchListener((v,event)->true);
        setContentView(text);
        text.postDelayed(()->{if(!isFinishing()&&!isDestroyed())finishAndRemoveTask();},10000);
    }
    @Override protected void onStop(){
        super.onStop();
        if(!isFinishing())finishAndRemoveTask();
    }
}
