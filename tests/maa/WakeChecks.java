package local.delta.collector;
import android.os.PowerManager;
import android.os.SystemClock;
import com.aliothmoon.maafw.service.VirtualRoundWake;
import java.util.concurrent.atomic.AtomicInteger;
import static com.aliothmoon.maafw.service.VirtualRoundWake.*;

public final class WakeChecks {
    public static void main(String[] args){
        AtomicInteger keys=new AtomicInteger();
        PowerManager pm=new PowerManager();
        try(VirtualRoundWake wake=new VirtualRoundWake()){
            assert wake.beforeCapture(null,()->true,keys::incrementAndGet)==NONE;
            pm.denyQuery=true;
            assert wake.beforeCapture(pm,()->true,keys::incrementAndGet)==NONE;
            pm.denyQuery=false;
            pm.interactive=true;
            assert wake.beforeCapture(pm,()->true,keys::incrementAndGet)==NONE;
            pm.interactive=false;
            assert wake.beforeCapture(pm,()->false,keys::incrementAndGet)==NONE;
            assert keys.get()==0 && pm.acquired==0;
            assert wake.beforeCapture(pm,()->true,keys::incrementAndGet)==AWAKE;
            assert pm.interactive && pm.acquired==1 && keys.get()==0;
            pm.interactive=false;
            assert wake.beforeCapture(pm,()->true,keys::incrementAndGet)==NONE;
            assert !pm.interactive && pm.acquired==1;
        }
        assert pm.released==1;
        pm.deny=true;
        try(VirtualRoundWake wake=new VirtualRoundWake()){
            assert wake.beforeCapture(pm,()->true,()->{keys.incrementAndGet();pm.interactive=true;})==AWAKE;
            assert pm.acquired==1 && keys.get()==1;
        }
        pm.interactive=false;
        pm.deny=false;
        pm.ignoreWake=true;
        try(VirtualRoundWake wake=new VirtualRoundWake()){
            long began=SystemClock.uptimeMillis();
            assert wake.beforeCapture(pm,()->true,keys::incrementAndGet)==UNAVAILABLE;
            assert SystemClock.uptimeMillis()-began==640;
            assert wake.beforeCapture(pm,()->true,keys::incrementAndGet)==NONE;
            assert keys.get()==2 && pm.acquired==2 && pm.released==2;
        }
        try(VirtualRoundWake wake=new VirtualRoundWake()){
            long began=SystemClock.uptimeMillis();
            assert wake.beforeCapture(pm,()->SystemClock.uptimeMillis()==began,keys::incrementAndGet)==NONE;
            assert keys.get()==2 && pm.acquired==3 && pm.released==3;
        }
        VirtualRoundWake stopped=new VirtualRoundWake();
        stopped.close();
        assert stopped.beforeCapture(pm,()->true,keys::incrementAndGet)==NONE;
        assert keys.get()==2 && pm.acquired==pm.released;
        System.out.println("PASS automatic virtual wake, awake/unknown/closed no-op, one window per round, key fallback, refusal, cancellation, release");
    }
}
