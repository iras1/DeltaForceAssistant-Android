// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/privileged/ShizukuManager.kt
// Keep explicit permission requests in the activity. Recheck the exact server, without SDK grant caching, for IPC.
package com.aliothmoon.maafw.privileged;

import android.content.pm.PackageManager;
import android.os.IBinder;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/** No implicit permission requests. UI readiness is only a hint, never a worker lease. */
public final class ShizukuManager {
    private ShizukuManager(){}

    // An Activity can be recreated while the system dialog is pending.
    private static final java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger(20);
    public static int nextRequest(){return requests.incrementAndGet();}

    public static boolean isAvailable(){
        try{return Shizuku.pingBinder();}catch(RuntimeException e){return false;}
    }

    public static ShizukuReadiness refresh(){
        boolean available=isAvailable();
        boolean granted=false;
        if(available)try{granted=Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;}
        catch(RuntimeException ignored){}
        return ShizukuReadiness.of(available,granted);
    }

    static final ServerLease.Source<IBinder> SERVER=new ServerLease.Source<IBinder>(){
        public IBinder current(){return Shizuku.getBinder();}
        public int uid(IBinder b)throws Exception{return IShizukuService.Stub.asInterface(b).getUid();}
        public boolean granted(IBinder b)throws Exception{
            return IShizukuService.Stub.asInterface(b).checkSelfPermission();
        }
    };

    static boolean granted(IBinder source){
        try{
            return source!=null && source==SERVER.current() && source.pingBinder()
                    && SERVER.granted(source) && source==SERVER.current();
        }catch(Exception | LinkageError unavailable){return false;}
    }
}
