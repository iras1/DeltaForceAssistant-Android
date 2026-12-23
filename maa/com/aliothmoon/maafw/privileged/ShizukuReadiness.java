// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/privileged/ShizukuReadiness.kt
// Report actual binder availability and permission. Preserve a live grant if the manager APK was removed.
package com.aliothmoon.maafw.privileged;

/** Installation guidance is separate from an already-running backend. */
public enum ShizukuReadiness {
    NOT_RUNNING, NEED_AUTH, READY;

    static ShizukuReadiness of(boolean running,boolean granted){
        if(running && granted)return READY;
        return running?NEED_AUTH:NOT_RUNNING;
    }
}
