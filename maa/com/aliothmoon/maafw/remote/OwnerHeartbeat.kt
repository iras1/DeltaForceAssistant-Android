// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/RemoteServiceImpl.kt
// Observe the authenticated owner Binder, not /proc visibility. Never restart business actions.
package com.aliothmoon.maafw.remote

import android.os.IBinder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BooleanSupplier

object OwnerHeartbeat {
    private const val HEARTBEAT_INTERVAL_MS = 5_000L
    @JvmStatic fun start(owner: IBinder, destroyed: AtomicBoolean, destroy: Runnable, active: BooleanSupplier) {
        Thread {
            while (!destroyed.get()) {
                try {
                    Thread.sleep(HEARTBEAT_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                if (destroyed.get()) return@Thread
                // The app may have closed just this session while staying alive.
                if (runCatching { owner.isBinderAlive && active.asBoolean }.getOrDefault(true)) continue
                if (!destroyed.get()) {
                    // A missing /proc entry alone is not evidence of a dead app.
                    destroy.run()
                    return@Thread
                }
            }
        }.apply {
            name = "remote-heartbeat-watchdog"
            isDaemon = true
        }.start()
    }

}
