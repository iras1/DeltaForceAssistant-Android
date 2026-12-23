package local.delta.collector;
import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import com.aliothmoon.maafw.schedule.ScheduleWakeLock;
import com.aliothmoon.maafw.service.ForegroundRunKeepAlive;
import com.aliothmoon.maafw.service.VirtualRoundWake;

/** Android's timeout is recorded by the stub. It is not simulated by sleeping on a real device. */
public final class RunPowerChecks {
    static void run(){
        Context app=new Context();
        app.power=new PowerManager();
        ForegroundRunKeepAlive owner=new ForegroundRunKeepAlive();
        owner.start(app,ServiceChecks.class,false);
        owner.start(app,ServiceChecks.class,false);
        assert app.starts==1;
        owner.waitForAlarm();
        ServiceChecks service=new ServiceChecks();
        service.onCreate();
        service.lastStartId=1;
        service.onStartCommand(null,0,1);
        PowerManager cpu=service.power;
        assert service.foreground && cpu.acquired==0;
        SystemClock.sleep(8*60*60*1000L);
        owner.checkpoint();
        assert Handler.posted==null && cpu.acquired==0;
        owner.onAlarm();
        owner.onAlarm();
        assert cpu.acquired==1 && cpu.lastTimeout==180000L && cpu.renewed==0;
        owner.beginRound(app,null,false);
        assert owner.isRoundActive() && owner.getVirtualWake()==null;
        assert app.power.acquired==1 && !app.power.interactive && app.power.lastTimeout==120000L;
        assert cpu.renewed==1;
        SystemClock.sleep(59_999L);
        owner.checkpoint();
        assert Handler.posted==null;
        SystemClock.sleep(1L);
        owner.checkpoint();
        owner.checkpoint();
        Handler.drain();
        assert cpu.renewed==2 && app.power.renewed==1;
        Runnable obsoleteExpiry=Handler.screenExpiry;
        SystemClock.sleep(60_000L);
        owner.checkpoint();
        Runnable obsoletePulse=Handler.posted;
        owner.endRound();
        assert Handler.posted==null && Handler.screenExpiry==null;
        assert !owner.isRoundActive() && cpu.released==1 && app.power.released==1;
        assert service.foreground;

        owner.onAlarm();
        owner.beginRound(app,null,true);
        VirtualRoundWake window=owner.getVirtualWake();
        owner.beginRound(app,null,true);
        assert window!=null && window==owner.getVirtualWake();
        obsoleteExpiry.run();
        obsoletePulse.run();
        assert cpu.released==1 && app.power.released==1;
        owner.closeCountdown(99_999_999L);
        assert cpu.lastTimeout==3780000L && app.power.lastTimeout==3720000L;
        Handler.screenExpiry.run();
        assert owner.isRoundActive() && app.power.released==2;
        owner.finish();
        assert !owner.isRoundActive() && owner.getVirtualWake()==null;
        assert window.beforeCapture(app.power,()->true,()->{throw new AssertionError();})==VirtualRoundWake.NONE;
        assert !service.foreground && cpu.released==cpu.acquired && app.power.released==app.power.acquired;
        service.onDestroy();

        // Promotion refusal in onCreate must not stop an as-yet undelivered foreground request.
        owner.start(app,ServiceChecks.class,false);
        service=new ServiceChecks();
        service.refuse=true;
        service.onCreate();
        assert service.stops==0 && !service.foreground;
        service.lastStartId=3;
        service.onStartCommand(null,0,2);
        assert service.stops==0 && service.power.acquired==0;
        service.onStartCommand(null,0,3);
        assert service.stops==1 && !service.foreground;
        service.onDestroy();
        owner.finish();

        // Denying a lock must not become a new game or permission gate.
        app.power.deny=true;
        owner.beginRound(app,null,false);
        assert owner.isRoundActive() && !app.power.interactive;
        owner.finish();
        assert !owner.isRoundActive() && app.power.released==app.power.acquired;
        assert ScheduleWakeLock.acquire(app,10000L,"delta:alarmRelay")==null;
        app.power.deny=false;
        for(String tag:new String[]{"delta:handoff","delta:remoteTimer","delta:alarmRelay"}){
            PowerManager.WakeLock lock=ScheduleWakeLock.acquire(app,31000L,tag);
            assert ScheduleWakeLock.held(lock);
            ScheduleWakeLock.release(lock);
            ScheduleWakeLock.release(lock);
            assert !ScheduleWakeLock.held(lock);
        }
        assert app.power.acquired==app.power.released;
        System.out.println("PASS idle wait, due CPU lease, bounded round, stale renewal, countdown, close, virtual mode, denied power, schedule locks");
    }
}
