package local.delta.collector;

import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/** This beta package never checks, downloads or installs production updates. */
final class AppUpdates {
    static final String REPO="iras1/DeltaForceAssistant-Android";
    static final String BUTTON="检查更新";
    private final Main app;
    AppUpdates(Main app){this.app=app;}
    void onFocus(){}
    void check(boolean manual){
        if(!manual || app.isFinishing() || app.isDestroyed())return;
        Toast.makeText(app,"群测版不支持应用更新",Toast.LENGTH_SHORT).show();
    }
    void project(){browse("https://github.com/"+REPO);}
    private void browse(String url){
        try{app.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(RuntimeException ignored){Toast.makeText(app,"未能打开浏览器",Toast.LENGTH_SHORT).show();}
    }
}
