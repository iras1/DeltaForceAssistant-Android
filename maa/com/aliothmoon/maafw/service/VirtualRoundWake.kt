// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/WakeUnlockController.kt
// One automatic wake window per active virtual round. No unlock, credential access, POWER toggle or sleep.
package com.aliothmoon.maafw.service

import android.os.PowerManager
import android.os.SystemClock
import com.aliothmoon.maafw.remote.internal.ScreenPowerAttempts
import com.aliothmoon.maafw.remote.internal.ScreenPowerAttempts.WakeAction
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.function.BooleanSupplier

/** Invoked before taking a fresh game frame. It never injects a game gesture or acts on a cached target. */
class VirtualRoundWake : AutoCloseable {
    companion object {
        const val NONE = 0
        const val AWAKE = 1
        const val UNAVAILABLE = 2
        const val HOLD_MS = 90_000L
        private val actions = ScreenPowerAttempts.wakeActions.filter { it != WakeAction.KEY_POWER }
    }

    private val closed = AtomicBoolean()
    private val claimed = AtomicBoolean()
    private val held = AtomicReference<PowerManager.WakeLock?>()

    private fun release() {
        held.getAndSet(null)?.let { runCatching { if (it.isHeld) it.release() } }
    }

    override fun close() {
        closed.set(true)
        release()
    }

    @Suppress("DEPRECATION")
    fun beforeCapture(power: PowerManager?, current: BooleanSupplier, wakeKey: Runnable): Int {
        if (power == null || claimed.get() || closed.get()) return NONE
        fun valid() = !closed.get() && !Thread.currentThread().isInterrupted && current.asBoolean
        fun awake(): Boolean? = runCatching { power.isInteractive }.getOrNull()
        if (!valid() || awake() != false || !claimed.compareAndSet(false, true)) return NONE
        fun acquire(wake: Boolean) {
            val flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or (if (wake) PowerManager.ACQUIRE_CAUSES_WAKEUP else 0)
            val token = power.newWakeLock(flags, "delta:maa-virtual-wake")
            token.setReferenceCounted(false)
            if (!valid() || (wake && awake() != false)) return
            token.acquire(HOLD_MS)
            held.set(token)
            if (!valid()) release()
        }
        return try {
            val success = ScreenPowerAttempts.run(
                actions = actions,
                alreadyDone = { !valid() || awake() == true },
                perform = { action ->
                    if (valid() && awake() == false) {
                        when (action) {
                            WakeAction.BINDER -> runCatching { acquire(true) }
                            WakeAction.KEY_WAKEUP -> runCatching { wakeKey.run() }
                            WakeAction.KEY_POWER -> Unit
                        }
                    }
                },
                pollAfter = {
                    // Only a sleeping virtual round reaches this bounded poll.
                    var n = 0
                    while (valid() && awake() == false && n++ < 8) SystemClock.sleep(40L)
                    !valid() || awake() == true
                }
            )
            when {
                !valid() -> { release(); NONE }
                !success -> { release(); UNAVAILABLE }
                else -> {
                    if (held.get() == null) runCatching { acquire(false) }
                    if (valid()) AWAKE else { release(); NONE }
                }
            }
        } catch (_: RuntimeException) {
            release()
            UNAVAILABLE
        }
    }
}
