package local.delta.collector;

import android.app.Activity;
import android.os.Bundle;

/** Opened by {@link WakeGuard} only. Hands the pass to the usual alarm path and closes without a window. */
public final class WakeEntry extends Activity {
    static final String TOKEN="token";
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        finish();
        PatrolAlarmReceiver.redeliver(getApplicationContext(),getIntent().getStringExtra(TOKEN));
    }
}