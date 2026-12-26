package local.delta.collector;

import com.aliothmoon.maafw.remote.internal.WakeUnlockController;
import java.util.function.BooleanSupplier;
import static com.aliothmoon.maafw.constant.WakeUnlockResult.*;

public final class UnlockChecks implements WakeUnlockController.Host {
    boolean locked, secure=true, cancel, lockAllowed=true, canLock=true, awake=true;
    boolean wakeAllowed=true, canDismiss=true, accept, face, fallback, cancelOnLock;
    int interruptions, dismissCount, digits, confirms, replays, sleeps;
    long t, lockedAt, sleepAt, wakeAt;
    public boolean cancelled(){return cancel;}
    public boolean lockNow(){
        if(lockAllowed && canLock)lockedAt=t+4100;
        if(cancelOnLock)cancel=true;
        return lockAllowed;
    }
    public boolean keyguard(){
        if(lockedAt>0 && t>=lockedAt){lockedAt=0;locked=true;}
        return locked;
    }
    public boolean secure(){return secure;}
    public boolean ready(){return awake && !keyguard();}
    public void sleepDisplay(){
        sleeps++;
        sleepAt=t;
        if(fallback)locked=true;
        // Deliberately keep display interactive after a successful lock.
    }
    public boolean wakeDisplay(){wakeAt=t;awake=wakeAllowed;return awake;}
    public boolean dismiss(){
        dismissCount++;
        if(!secure && canDismiss)locked=false;
        return canDismiss;
    }
    public boolean dismissInterrupted(){
        if(interruptions<=0)return false;
        interruptions--;
        return true;
    }
    public void pause(long ms){t+=ms;if(face)locked=false;}
    public long now(){return t;}
    public boolean waitFor(long ms,BooleanSupplier check){
        long end=t+ms;
        while(!cancel && t<end && !check.getAsBoolean())t+=100;
        return check.getAsBoolean();
    }
    long inputAt;
    public boolean sendDigit(int ignored){if(digits++==0)inputAt=t;return true;}
    public void confirm(){confirms++;if(accept)locked=false;}
    public int replay(byte[] data){inputAt=t;replays++;if(accept)locked=false;return OK;}
    int test(long delay,byte[] pin,byte[] gesture){
        return WakeUnlockController.testUnlock(this,delay,pin,gesture);
    }
    public static void main(String[] args){
        byte[] synthetic=new byte[6];
        assert WakeUnlockController.bouncerSettleMs(Long.MIN_VALUE)==2000;
        assert WakeUnlockController.bouncerSettleMs(500)==3000;
        assert WakeUnlockController.bouncerSettleMs(Long.MAX_VALUE)==5000;
        assert WakeUnlockController.gestureSettleMs(0)==2400;
        assert WakeUnlockController.gestureSettleMs(200)==2800;
        assert WakeUnlockController.gestureSettleMs(Long.MAX_VALUE)==3000;
        UnlockChecks h=new UnlockChecks();
        h.secure=false;
        assert h.test(500,null,null)==OK && h.sleepAt==4100 && h.wakeAt==4600;
        assert h.dismissCount==1 && h.digits==0;
        h=new UnlockChecks();h.canLock=false;h.secure=false;
        assert h.test(500,null,null)==NO_KEYGUARD && h.sleeps==0;
        h=new UnlockChecks();h.canLock=false;
        assert h.test(500,synthetic,null)==LOCK_FAILED && h.digits==0;
        h=new UnlockChecks();h.lockAllowed=false;h.fallback=true;h.accept=true;
        assert h.test(15000,synthetic,null)==OK && h.wakeAt==15000 && h.sleeps==1;
        assert h.digits==synthetic.length && h.confirms==1;
        h=new UnlockChecks();h.lockAllowed=false;
        assert h.test(500,synthetic,null)==UNSUPPORTED && h.digits==0;
        h=new UnlockChecks();h.cancelOnLock=true;
        assert h.test(500,synthetic,null)==RECORD_CANCELLED && h.sleeps==0;
        h=new UnlockChecks();h.face=true;
        assert h.test(500,synthetic,null)==OK && h.digits==0;
        h=new UnlockChecks();
        assert h.test(500,synthetic,null)==CREDENTIAL_REJECTED;
        assert h.digits==synthetic.length && h.confirms==1;
        h=new UnlockChecks();h.accept=true;
        assert h.test(500,null,synthetic)==OK && h.replays==1 && h.dismissCount==0;
        h=new UnlockChecks();h.wakeAllowed=false;
        assert h.test(500,null,synthetic)==WAKE_FAILED && h.replays==0;
        h=new UnlockChecks();
        assert h.test(500,null,null)==CREDENTIAL_REQUIRED && h.digits==0;
        h=new UnlockChecks();h.canDismiss=false;
        assert h.test(500,synthetic,null)==UNSUPPORTED && h.digits==0;
        h=new UnlockChecks();
        assert WakeUnlockController.unlock(h,synthetic,null)==OK && h.digits==0 && h.sleeps==0;
        // 300 ms before leaving the first page, then the password page settles.
        h=new UnlockChecks();h.locked=true;h.accept=true;
        assert WakeUnlockController.unlock(h,synthetic,null)==OK && h.inputAt==2300 && h.dismissCount==1;
        h=new UnlockChecks();h.locked=true;h.accept=true;
        assert WakeUnlockController.unlock(h,null,synthetic)==OK && h.inputAt==2400 && h.dismissCount==0;
        // The system cancels the first dismissal. Ask once more, however often it is reported.
        h=new UnlockChecks();h.locked=true;h.accept=true;h.interruptions=9;
        assert WakeUnlockController.unlock(h,synthetic,null)==OK && h.dismissCount==2;
        assert h.inputAt==1800 && h.digits==synthetic.length && h.confirms==1;
        System.out.println("PASS Maa test lock, wake, swipe, PIN, replay, cancellation and no retries (synthetic)");
    }
}
