package local.delta.collector;

/** Optional system binding. It never starts a task or injects an action. */
public final class WakeSupport extends android.accessibilityservice.AccessibilityService {
    static volatile boolean connected;
    @Override protected void onServiceConnected(){connected=true;}
    @Override public boolean onUnbind(android.content.Intent intent){
        connected=false;return super.onUnbind(intent);
    }
    @Override public void onDestroy(){connected=false;super.onDestroy();}
    @Override public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent event){}
    @Override public void onInterrupt(){}
}
