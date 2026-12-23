package android.os;
public final class PowerManager {
    public static final int SCREEN_BRIGHT_WAKE_LOCK=10;
    public static final int ACQUIRE_CAUSES_WAKEUP=0x10000000;
    public int acquired,released,renewed;
    public long lastTimeout;
    public boolean deny,denyQuery,interactive,ignoreWake;
    public boolean isInteractive(){
        if(denyQuery)throw new SecurityException("unknown display state");
        return interactive;
    }
    public final class WakeLock {
        final int kind;
        final String tag;
        boolean held,reference=true;
        WakeLock(int kind,String tag){this.kind=kind;this.tag=tag;}
        public void setReferenceCounted(boolean on){reference=on;}
        public boolean isHeld(){return held;}
        public void acquire(){throw new AssertionError("Unbounded wake lock");}
        public void acquire(long ms){
            if(deny)throw new SecurityException("wake denied");
            if(reference || ms<=0)throw new AssertionError();
            if("delta:maa-virtual-wake".equals(tag) && (ms!=90000L || held))throw new AssertionError();
            if("delta:maa-patrol".equals(tag) && (ms<180000L || ms>3780000L))throw new AssertionError();
            if("delta:activeRound".equals(tag) && (ms<120000L || ms>3720000L))throw new AssertionError();
            if(held)renewed++;else acquired++;
            held=true;
            lastTimeout=ms;
            if((kind & ACQUIRE_CAUSES_WAKEUP)!=0 && !ignoreWake)interactive=true;
        }
        public void release(){
            if(!held)throw new AssertionError();
            held=false;released++;
        }
    }
    public WakeLock newWakeLock(int kind,String tag){
        if(kind==1 && ("delta:maa-patrol".equals(tag) || "delta:handoff".equals(tag)
                || "delta:alarmRelay".equals(tag) || "delta:remoteTimer".equals(tag)))
            return new WakeLock(kind,tag);
        if(kind==SCREEN_BRIGHT_WAKE_LOCK && "delta:activeRound".equals(tag))
            return new WakeLock(kind,tag);
        if((kind==SCREEN_BRIGHT_WAKE_LOCK || kind==(SCREEN_BRIGHT_WAKE_LOCK|ACQUIRE_CAUSES_WAKEUP))
                && "delta:maa-virtual-wake".equals(tag))return new WakeLock(kind,tag);
        throw new AssertionError("Unexpected wake lock");
    }
}
