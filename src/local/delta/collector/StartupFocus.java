package local.delta.collector;

/** A single, non-renewable grace period before gameplay input. */
final class StartupFocus {
    static final long LIMIT=10_000;
    static final int UNKNOWN=0, GAME=1, OTHER=2, WRONG_USER=3;
    enum Decision { READ, WAIT, STOP }
    private long since=-1;
    private boolean clean;
    static int classify(String pkg,String user,String focusedPkg,String focusedUser,boolean selectedClone){
        if(focusedPkg==null)return selectedClone?OTHER:UNKNOWN;
        if(!pkg.equals(focusedPkg))return OTHER;
        return user.equals(focusedUser)?GAME:WRONG_USER;
    }
    long remaining(long now){
        return since<0 ? LIMIT : Math.max(0,LIMIT-(now-since));
    }
    boolean waiting(){return since>=0;}
    Decision observe(int focus,long now,boolean requireIdentity){
        if(focus==WRONG_USER || remaining(now)==0)return Decision.STOP;
        // Some ROMs omit per-display focus. An absent record alone must not
        // resurrect the old activity-list gate for the ordinary launcher.
        if(focus==UNKNOWN && !requireIdentity && !waiting())return Decision.READ;
        if(focus==GAME){
            if(!waiting() || clean)return Decision.READ;
            clean=true;
        }else{
            clean=false;
            if(!waiting())since=now;
        }
        return Decision.WAIT;
    }
}
