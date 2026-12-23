package local.delta.collector;
import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Binder;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

final class ScreenService {
    static String[] fallback;
    static boolean fail;
    static void inputCommand(BooleanSupplier current,String... args) throws Exception {
        if(!current.getAsBoolean())throw new AssertionError("cancelled input");
        if(fallback!=null || Binder.clear)throw new AssertionError("replayed input");
        fallback=args;
        if(fail)throw new Exception("lost shell reply");
    }
}

public final class InputChecks {
    private static final Context context=new Context();
    private static final MaaInput bridge=new MaaInput(context);
    private static InputManager reset(){
        InputEvent.missing=false;
        ScreenService.fallback=null;
        ScreenService.fail=false;
        return context.manager=new InputManager();
    }
    private static String send(int display,int duration,BooleanSupplier current){
        String result=bridge.send(display,10,20,40,80,duration,current);
        assert !Binder.clear;
        return result;
    }
    private static void events(InputManager m,int id,int... expected) {
        assert m.events.size()==expected.length;
        for(int i=0;i<expected.length;i++){
            MotionEvent e=m.events.get(i);
            assert e.action==expected[i] && e.display==id && e.recycled;
            assert e.down==m.events.get(0).when && e.when>=e.down;
            assert e.pressure==((e.action==1 || e.action==3)?0f:1f);
        }
        assert ScreenService.fallback==null;
    }
    public static void main(String[] args){
        for(int display:new int[]{0,125}){
            InputManager m=reset();
            assert send(display,0,()->true).isEmpty();
            events(m,display,0,1);
            assert m.events.get(1).when-m.events.get(0).when==50;
            assert m.events.get(1).x==10 && m.events.get(1).y==20;

            m=reset();
            assert send(display,24,()->true).isEmpty();
            events(m,display,0,2,2,1);
            assert m.events.get(1).x==25 && m.events.get(1).y==50 && m.events.get(3).x==40;
            assert m.events.get(3).when-m.events.get(3).down==24;

            m=reset();
            assert send(display,0,()->false).contains("未发送");
            events(m,display);
            m=reset();
            long started=android.os.SystemClock.uptimeMillis();
            assert send(display,0,()->android.os.SystemClock.uptimeMillis()-started<25).contains("取消");
            events(m,display,0,3);
            m=reset();
            assert send(display,24,()->context.manager.events.size()<2).contains("取消");
            events(m,display,0,2,3);
            for(String reason:new String[]{"lost","false"})for(int failed:new int[]{0,1,2}){
                m=reset();
                m.failAction=failed;
                m.failure=reason;
                assert send(display,24,()->true).contains("未重发");
                if(failed==0)events(m,display,0,3);
                if(failed==2)events(m,display,0,2,3);
                if(failed==1)events(m,display,0,2,2,1,3);
            }
            m=reset();
            m.failAction=0;m.failure="denied";
            assert send(display,0,()->true).contains("INJECT_EVENTS");
            events(m,display,0);
            m=reset();
            InputEvent.missing=true;
            assert send(display,0,()->true).isEmpty();
            assert m.events.isEmpty();
            assert Arrays.equals(ScreenService.fallback,new String[]{"/system/bin/input","-d",""+display,"tap","10","20"});
            reset();
            context.manager=null;
            ScreenService.fail=true;
            assert send(display,30,()->true).contains("未重发");
            assert Arrays.equals(ScreenService.fallback,new String[]{"/system/bin/input","-d",""+display,"swipe","10","20","40","80","30"});
        }
        InputManager m=reset();
        assert send(-1,0,()->true).contains("未发送");
        events(m,-1);
        System.out.println("PASS native/virtual 50ms tap, drag, cancelled hold, denial, lost DOWN/MOVE/UP, pre-dispatch fallback only");
    }
}
