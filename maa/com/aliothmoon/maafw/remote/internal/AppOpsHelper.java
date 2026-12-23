// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/AppOpsHelper.kt
// Keep package-scoped checks, delayed read-back and unknown modes. No UID-wide reset.
package com.aliothmoon.maafw.remote.internal;

/** Bound to the verified assistant by the service, never to a caller-provided package. */
public final class AppOpsHelper {
    private AppOpsHelper() {}
    public interface Service {
        int check(int code) throws Exception;
        void allow(int code) throws Exception;
    }
    public interface Settle { void waitForPolicy() throws InterruptedException; }

    /** 1 allowed, 0 explicitly denied, -1 unknown (including unavailable or default). */
    private static int check(Service service,int code) throws InterruptedException {
        try {
            int mode=service.check(code);
            return mode==0?1:(mode==1 || mode==2)?0:-1;
        } catch(InterruptedException stop) { throw stop; }
        catch(Exception unavailable) { return -1; }
    }

    public static int ensureAllowed(Service service,int code,boolean write,Settle settle)
            throws InterruptedException {
        if(code<0 || service==null)return -1;
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        int before=check(service,code);
        if(!write || before==1)return before;
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        try { service.allow(code); }
        catch(InterruptedException stop) { throw stop; }
        catch(Exception lostReply) { /* the write may have reached the service */ }
        settle.waitForPolicy();
        return check(service,code);
    }
}
