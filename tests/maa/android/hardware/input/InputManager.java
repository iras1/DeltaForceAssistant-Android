package android.hardware.input;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.util.ArrayList;
import java.util.List;

public final class InputManager {
    public final List<MotionEvent> events=new ArrayList<>();
    public int failAction=-1;
    public String failure="false";
    public boolean injectInputEvent(InputEvent input,int mode) {
        MotionEvent e=(MotionEvent)input;
        if(e.recycled || !android.os.Binder.clear || mode!=(e.action==0?2:0))throw new AssertionError();
        events.add(e);
        if(e.action==failAction){
            if(failure.equals("denied"))throw new SecurityException("INJECT_EVENTS permission denied");
            if(failure.equals("lost"))throw new IllegalStateException("lost reply");
            return false;
        }
        return true;
    }
}
