// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/service/ForegroundRunKeepAlive.kt
// Also runner/KeepAliveHook.kt. Local Activity owner, optional virtual wake and progress-driven renewals.
package com.aliothmoon.maafw.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Window
import android.view.WindowManager
import com.aliothmoon.maafw.schedule.ScheduleWakeLock
import java.util.concurrent.atomic.AtomicBoolean

/** One per task owner. A late teardown cannot stop a new Activity's foreground work. */
class ForegroundRunKeepAlive {
    private var owner = 0L
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var round: Round? = null
    val isRoundActive get() = round != null
    val virtualWake get() = round?.virtualWake

    fun start(context: Context, service: Class<out RunForegroundService>, test: Boolean) {
        owner = RunForegroundService.start(context, service, owner, test)
    }

    /** Waiting keeps the user-visible service and stop action, without an all-night CPU lock. */
    fun waitForAlarm() {
        if (round == null) RunForegroundService.power(owner, 0L)
    }

    /** Alarm, application timer and screen events may deliver together. Only the first takes a lease. */
    fun onAlarm() {
        if (round == null) RunForegroundService.power(owner, RunLease.CPU_MS)
    }

    fun beginRound(context: Context, window: Window?, virtualMode: Boolean) {
        if (round != null) return
        val current = Round(context, window, if (virtualMode) VirtualRoundWake() else null)
        round = current
        current.refresh(0L)
    }

    /** Called at existing cancellation checkpoints, on either worker or main. A stuck Binder cannot
     * renew itself. An old callback can neither revive a closed round nor operate on the next one. */
    fun checkpoint() {
        val current = round ?: return
        if (SystemClock.uptimeMillis() < current.renewAt || !current.queued.compareAndSet(false, true)) return
        main.post(current.renew)
    }

    /** The user may explicitly allow the game to remain open for up to an hour before closing. */
    fun closeCountdown(delayMs: Long) {
        round?.refresh(delayMs.coerceIn(0L, 3_600_000L))
    }

    fun endRound() {
        val previous = round
        round = null
        previous?.close()
        waitForAlarm()
    }

    fun finish() {
        endRound()
        RunForegroundService.finish(owner)
        owner = 0L
    }

    private inner class Round(
        val context: Context, val window: Window?, val virtualWake: VirtualRoundWake?
    ) {
        @Volatile var renewAt = 0L
        val queued = AtomicBoolean()
        private var screen: PowerManager.WakeLock? = null
        private val expire = Runnable { if (round === this) releaseScreen() }
        val renew = Runnable {
            queued.set(false)
            if (round === this && SystemClock.uptimeMillis() >= renewAt) refresh(0L)
        }

        fun refresh(delayMs: Long) {
            renewAt = SystemClock.uptimeMillis() + delayMs + 60_000L
            val timeout = delayMs + 120_000L
            RunForegroundService.power(owner, delayMs + RunLease.CPU_MS, refresh = true)
            if (!ScheduleWakeLock.renew(screen, timeout)) {
                screen = ScheduleWakeLock.screen(context, timeout, "delta:activeRound", false)
            }
            // No wake flag here. The automatic virtual wake is separate and can only be claimed once.
            main.removeCallbacks(expire)
            if (main.postDelayed(expire, timeout)) {
                runCatching { window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            } else releaseScreen()
        }

        private fun releaseScreen() {
            ScheduleWakeLock.release(screen)
            screen = null
            runCatching { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }

        fun close() {
            main.removeCallbacks(renew)
            main.removeCallbacks(expire)
            virtualWake?.close()
            releaseScreen()
        }
    }
}
