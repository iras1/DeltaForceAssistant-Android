package local.delta.collector;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

public final class PatrolAccessibility extends AccessibilityService {
    private static PatrolAccessibility connected;

    protected void onServiceConnected(){ super.onServiceConnected(); connected=this; }
    public boolean onUnbind(Intent intent){
        if(connected==this)connected=null;
        return super.onUnbind(intent);
    }
    public void onDestroy(){ if(connected==this)connected=null;super.onDestroy(); }
    public void onAccessibilityEvent(AccessibilityEvent ignored){}
    public void onInterrupt(){}

    static boolean lockScreen(){
        try{return connected!=null && connected.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);}
        catch(RuntimeException unavailable){return false;}
    }
}
