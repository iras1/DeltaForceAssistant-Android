package local.delta.collector;
import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import com.aliothmoon.maafw.service.ForegroundRunKeepAlive;
import com.aliothmoon.maafw.service.RunForegroundService;

/** Drive real service callbacks in different orders. Only Android framework calls are stubs. */
public final class ServiceChecks extends RunForegroundService {
    String last="";
    int recreated,released;
    protected void recreated(){recreated++;}
    protected void released(){released++;}
    public ServiceChecks(){power=new PowerManager();}
    protected Notification buildNotification(boolean test){return new Notification(test);}
    protected void event(String label){last=label;}
    private void dispatch(int id){
        lastStartId=id;
        assert onStartCommand(null,0,id)==Service.START_NOT_STICKY;
    }
    public static void main(String[] args){
        Context c=new Context();
        ForegroundRunKeepAlive owner=new ForegroundRunKeepAlive(),newOwner=new ForegroundRunKeepAlive();
        // The user stops the task before Android creates the service.
        owner.start(c,ServiceChecks.class,false);
        owner.finish();
        ServiceChecks service=new ServiceChecks();
        service.onCreate();
        assert service.foreground && service.stops==0;
        service.dispatch(1);
        assert !service.foreground && service.stops==1 && service.power.acquired==0;
        service.onDestroy();

        // An old wake test expires while a real task has taken over.
        owner.start(c,ServiceChecks.class,true);
        Runnable stale=Handler.expiry;
        service=new ServiceChecks();
        service.onCreate();
        service.dispatch(2);
        assert service.test && service.power.acquired==1;
        owner.start(c,ServiceChecks.class,false);
        service.dispatch(3);
        owner.start(c,ServiceChecks.class,false);
        assert c.starts==3;
        stale.run();
        assert !service.test && service.foreground && service.power.acquired==1 && service.power.released==0;
        newOwner.start(c,ServiceChecks.class,false);
        service.dispatch(4);
        owner.finish();
        assert service.foreground && service.stops==0;
        newOwner.finish();
        newOwner.finish();
        assert !service.foreground && service.stops==1 && service.power.released==1;
        service.onDestroy();
        assert service.power.released==1;

        // A newer start is already queued. Do not stop it using the previous startId.
        owner.start(c,ServiceChecks.class,false);
        service=new ServiceChecks();
        service.onCreate();
        service.dispatch(5);
        service.lastStartId=6;
        owner.finish();
        assert service.foreground && service.stops==0;
        service.dispatch(6);
        assert !service.foreground && service.stops==1 && service.power.released==1;
        service.onDestroy();

        // Refusal of a foreground start must not poison the next test.
        c.denyStart=true;
        try{owner.start(c,ServiceChecks.class,false);throw new AssertionError();}
        catch(IllegalStateException expected){}
        c.denyStart=false;
        owner.start(c,ServiceChecks.class,true);
        service=new ServiceChecks();
        service.onCreate();
        service.power.deny=true;
        service.dispatch(7);
        assert service.foreground && service.power.acquired==0;
        Handler.expiry.run();
        assert !service.foreground && service.stops==1 && service.power.released==0;
        service.onDestroy();
        owner.finish();

        // Promotion can be revoked between creation and a subsequent start.
        owner.start(c,ServiceChecks.class,false);
        service=new ServiceChecks();
        service.onCreate();
        service.dispatch(8);
        assert service.power.acquired==1;
        service.refuse=true;
        service.dispatch(9);
        assert service.power.released==1 && service.stops>0;
        service.onDestroy();
        owner.finish();
        assert service.power.released==1;
        // Destroying an idle UI retains only the service; a late release cannot stop its successor.
        owner.start(c,ServiceChecks.class,false);
        service=new ServiceChecks();
        service.onCreate();
        service.dispatch(10);
        owner.endRound();
        Runnable release=owner::finish;
        assert service.foreground && service.power.acquired==service.power.released;
        newOwner.start(c,ServiceChecks.class,false);
        release.run();
        newOwner.waitForAlarm();
        service.dispatch(11);
        assert service.foreground && service.stops==0 && service.power.acquired==service.power.released;
        newOwner.finish();
        assert !service.foreground && service.stops==1;
        service.onDestroy();
        // Android recreates the service after the process ended. Only a live task may keep it.
        service=new ServiceChecks();
        service.onCreate();
        assert service.foreground && service.stops==0 && service.recreated==1 && service.released==0;
        RunForegroundService.rescheduleUnowned();
        assert service.recreated==2;
        RunForegroundService.stopUnowned();
        assert service.stops==1;
        service.onDestroy();
        assert service.released==1;
        RunForegroundService.stopUnowned();
        RunForegroundService.rescheduleUnowned();
        service=new ServiceChecks();
        service.onCreate();
        owner.start(c,ServiceChecks.class,false);
        RunForegroundService.stopUnowned();
        assert service.foreground && service.stops==0 && service.released==0;
        service.dispatch(12);
        RunForegroundService.stopUnowned();
        RunForegroundService.rescheduleUnowned();
        assert service.recreated==1 && service.released==1;
        owner.finish();
        assert !service.foreground && service.stops==1;
        service.onDestroy();
        System.out.println("PASS idle service after UI teardown, CPU released, owner takeover and final stop");
        RunPowerChecks.run();
        System.out.println("PASS foreground lifecycle, late start, pending start, expiry, replacement, refused start/promotion/wake");
    }
}
