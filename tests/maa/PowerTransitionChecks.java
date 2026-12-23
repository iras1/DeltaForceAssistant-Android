package local.delta.collector;

import com.aliothmoon.maafw.remote.internal.WakeUnlockController;
import com.aliothmoon.maafw.remote.internal.WakeUnlockController.State;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public final class PowerTransitionChecks {
    public static void main(String[] args)throws Exception {
        AtomicBoolean awake=new AtomicBoolean();
        AtomicBoolean stopped=new AtomicBoolean();
        AtomicInteger sends=new AtomicInteger();
        BooleanSupplier send=()->{sends.incrementAndGet();return true;};
        assert WakeUnlockController.request(false,awake::get,stopped::get,send,0)==State.REACHED;
        assert sends.get()==0;
        assert WakeUnlockController.request(true,awake::get,stopped::get,send,0)==State.REQUESTED;
        assert sends.get()==1;
        assert WakeUnlockController.request(true,awake::get,stopped::get,()->{
            awake.set(true);sends.incrementAndGet();return false;
        },200)==State.REACHED;
        assert WakeUnlockController.request(true,awake::get,stopped::get,send,0)==State.REACHED;
        assert sends.get()==2;
        assert WakeUnlockController.request(false,awake::get,stopped::get,()->{
            stopped.set(true);sends.incrementAndGet();return true;
        },500)==State.CANCELLED;
        assert !WakeUnlockController.awaitReady(1000,stopped::get,()->true);
        assert WakeUnlockController.request(false,awake::get,stopped::get,send,0)==State.CANCELLED;
        assert sends.get()==3;
        stopped.set(false);
        assert WakeUnlockController.request(false,()->{throw new SecurityException();},stopped::get,
                ()->{sends.incrementAndGet();return false;},0)==State.UNKNOWN;
        assert sends.get()==4;
        assert WakeUnlockController.request(false,awake::get,stopped::get,()->{
            awake.set(false);sends.incrementAndGet();return true;
        },100)==State.REACHED;
        assert sends.get()==5;
        AtomicInteger frames=new AtomicInteger();
        assert WakeUnlockController.awaitReady(1000,stopped::get,()->frames.incrementAndGet()==2);
        assert !WakeUnlockController.awaitReady(0,stopped::get,()->false);
        Thread.currentThread().interrupt();
        assert WakeUnlockController.request(true,awake::get,stopped::get,send,100)==State.CANCELLED;
        assert Thread.interrupted() && sends.get()==5;
        System.out.println("PASS direction-only wake and sleep, already reached, late observation, lost result, rejected, cancellation, interrupt");
    }
}
