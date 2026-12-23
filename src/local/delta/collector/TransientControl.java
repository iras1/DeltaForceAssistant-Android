// Delta Assistant, 2026-12-21. Route catalog and cold wake through Maa's per-owner connection manager.
package local.delta.collector;

import android.content.Context;
import java.util.function.BooleanSupplier;

/** One independent worker and, if needed, one standard fallback. Never requests a permission. */
final class TransientControl {
    private final CompatLink channel;
    TransientControl(Context context,String purpose,BooleanSupplier needed,CompatLink.Listener listener){
        channel=new CompatLink(context,purpose,false,false,needed,listener);
    }
    void start(){channel.start();}
    void close(){channel.close();}
}
