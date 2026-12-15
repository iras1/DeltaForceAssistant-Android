package local.delta.collector;

final class RoundLockPolicy {
    static final String KEY="lockAfterTask";
    private boolean inUse;

    void start(boolean alreadyInUse){inUse=alreadyInUse;}
    void interacted(){inUse=true;}
    boolean shouldLock(boolean enabled,boolean inspect,boolean test,long remaining){
        return enabled && !inUse && !inspect && !test && remaining>3000L;
    }
}
