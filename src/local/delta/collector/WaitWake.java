package local.delta.collector;

import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import rikka.shizuku.Shizuku;

/**
 * Swiping the card away replaces the process while a round is still due. With the screen off some
 * vendors then freeze that process and hold its alarm back until the screen comes on, so the
 * privileged timer has to light it at the deadline. Main arms that timer for itself. This one covers
 * the time until Main is back. It neither unlocks nor starts anything.
 */
final class WaitWake {
    private final Context context;
    private final PatrolAlarmReceiver.Pass pass;
    private final IBinder owner=new Binder();
    // Delivered at once if the server is there, and again whenever it comes back.
    private final Shizuku.OnBinderReceivedListener server=this::connect;
    private TransientControl link;
    private volatile boolean closed;

    private WaitWake(Context context,PatrolAlarmReceiver.Pass pass){this.context=context;this.pass=pass;}

    static WaitWake restore(Context context){
        PatrolAlarmReceiver.Pass pass=PatrolAlarmReceiver.pending(context);
        if(pass==null || pass.test || pass.due()
                || context.getSharedPreferences("Main",0).getBoolean("useRoot",false))return null;
        WaitWake wait=new WaitWake(context,pass);
        Shizuku.addBinderReceivedListenerSticky(wait.server);
        return wait;
    }

    private boolean needed(){return !closed && !pass.due() && PatrolAlarmReceiver.current(context,pass);}

    private void connect(){
        if(link!=null || !needed())return;
        link=new TransientControl(context,"wait",this::needed,new CompatLink.Listener(){
            public void ready(IBinder binder){
                new Thread(()->{
                    if(!needed())return;
                    try{
                        boolean armed=IScreen.Stub.asInterface(binder).scheduleWake(owner,pass.token,pass.elapsed,
                                pass.wallTimer?pass.wall:0);
                        android.util.Log.i("DeltaTask","patrol.wait.arm="+armed);
                    }catch(Exception | LinkageError unavailable){
                        android.util.Log.i("DeltaTask","patrol.wait.unavailable");
                    }
                },"patrol-wait").start();
            }
            public void lost(String reason){link=null;}
        });
        link.start();
    }

    void close(){
        closed=true;
        Shizuku.removeBinderReceivedListener(server);
        if(link!=null)link.close();
        link=null;
    }
}