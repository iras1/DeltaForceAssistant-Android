// Delta Assistant (AGPL-3.0), 2026-12-21. Local RootBootstrap from 5cf4d30f, src/local/delta/collector/RootBootstrap.java.
// Moved into the Maa runtime to share authorization and launch rules across controller and short-lived sessions.
package com.aliothmoon.maafw.privileged;

import java.nio.charset.StandardCharsets;

/** One UI-thread owner of the verified libsu session. Only bootstrap may fall back. */
final class RootBootstrap<T> {
    private T pending;
    RootBootstrap(T session){pending=session;}
    T borrow(){return pending;}
    // Connection, fallback and cancellation compete for the same single transfer.
    T take(){
        T session=pending;
        pending=null;
        return session;
    }
    static final int SHELL_UID=2000;
    static int workerUid(int serverUid,boolean independent){
        return independent && serverUid==0 ? SHELL_UID : serverUid;
    }
    private static String quote(String value){
        return "'"+value.replace("'","'\\''")+"'";
    }
    static String launcher(String libraryDir,String apk,String entry,boolean detach){
        return quote(libraryDir+"/libdelta_worker.so")+" "+quote(apk)+" "+quote(entry)
                +(detach?" detach":" direct");
    }
    static byte[] job(String command,String invitation){
        if(!invitation.matches("[0-9a-f]{32}"))throw new IllegalArgumentException();
        // InputStream job, no command line token or log output. The child gets
        // its own stdin and cannot consume subsequent commands on the su shell.
        return (command+" >/dev/null 2>&1 <<'DELTA_END'\n"+invitation+"\nDELTA_END\n")
                .getBytes(StandardCharsets.UTF_8);
    }
}
