// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/schedule/ScheduleWakeLock.kt
// Also remote/internal/WakeUnlockController.kt. Bounded non-counted leases, best effort on denial.
// Bright-screen flags and per-role tags are local policy. Only explicit wake requests use wake-up.
package com.aliothmoon.maafw.schedule

import android.content.Context
import android.os.PowerManager

object ScheduleWakeLock {
    @JvmStatic
    fun acquire(context: Context, timeoutMs: Long, tag: String): PowerManager.WakeLock? =
        create(context, PowerManager.PARTIAL_WAKE_LOCK, tag, timeoutMs)

    @JvmStatic
    @Suppress("DEPRECATION")
    fun screen(context: Context, timeoutMs: Long, tag: String, wake: Boolean): PowerManager.WakeLock? =
        create(context, PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                (if (wake) PowerManager.ACQUIRE_CAUSES_WAKEUP else 0), tag, timeoutMs)

    private fun create(context: Context, flags: Int, tag: String, timeoutMs: Long): PowerManager.WakeLock? {
        var token: PowerManager.WakeLock? = null
        if (timeoutMs <= 0L) return null
        return try {
            val power = context.getSystemService(PowerManager::class.java) ?: return null
            token = power.newWakeLock(flags, tag)
            token.setReferenceCounted(false)
            token.acquire(timeoutMs)
            token
        } catch (_: RuntimeException) {
            release(token)
            null
        }
    }

    @JvmStatic
    fun held(token: PowerManager.WakeLock?): Boolean = try {
        token?.isHeld == true
    } catch (_: RuntimeException) { false }

    // A non-reference-counted token can be re-acquired after its timeout. Always set a new timeout.
    internal fun renew(token: PowerManager.WakeLock?, timeoutMs: Long): Boolean {
        if (token == null || timeoutMs <= 0L) return false
        return try {
            token.acquire(timeoutMs)
            true
        } catch (_: RuntimeException) {
            release(token)
            false
        }
    }

    @JvmStatic
    fun release(token: PowerManager.WakeLock?) {
        if (token == null) return
        try {
            if (token.isHeld) token.release()
        } catch (_: RuntimeException) {
            // The framework deadline remains the final safeguard if access disappeared during teardown.
        }
    }
}
