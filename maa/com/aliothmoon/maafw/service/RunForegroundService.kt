// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/service/RunForegroundService.kt
// Plain Service/notification and main-looper observation. CPU lease follows work, not an idle alarm.
package com.aliothmoon.maafw.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.aliothmoon.maafw.schedule.ScheduleWakeLock

/** A late start must promote first, even when its owner has already finished. */
abstract class RunForegroundService : Service() {
    private var startId = 0
    private var foregroundDenied = false
    private var wake: PowerManager.WakeLock? = null
    protected abstract fun buildNotification(test: Boolean): Notification
    protected abstract fun event(message: String)

    /** Android put this service into a new process during a wait. No task owns it yet. */
    protected open fun recreated() {}

    /** A task has taken over, or the service is ending. */
    protected open fun released() {}

    final override fun onBind(intent: Intent?): IBinder? = null

    final override fun onCreate() {
        super.onCreate()
        active = this
        // onStartCommand will supply a startId. Never stop an unacknowledged start from the caller.
        if (startAsForeground() && !state.busy) recreated()
    }

    final override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        this.startId = startId
        awaitingStart = 0L
        if (foregroundDenied || !startAsForeground()) {
            stopAcknowledged()
            return START_NOT_STICKY
        }
        if (!state.busy) {
            stopNow()
        } else {
            released()
            updateWake(false)
            event(if (state.test) "patrol.maa.test" else "patrol.maa.active")
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground(): Boolean = try {
        startForeground(NOTIFICATION_ID, buildNotification(state.test))
        true
    } catch (e: RuntimeException) {
        foregroundDenied = true
        event("patrol.maa.denied " + e.javaClass.simpleName)
        Log.w("MaaForeground", "foreground service unavailable", e)
        releaseWake()
        // onCreate may precede a queued start. Stop by the acknowledged startId in onStartCommand.
        false
    }

    private fun updateWake(refresh: Boolean) {
        if (state.cpuTimeout <= 0L || foregroundDenied) {
            releaseWake()
            return
        }
        if (!refresh && ScheduleWakeLock.held(wake)) return
        if (ScheduleWakeLock.renew(wake, state.cpuTimeout)) return
        wake = ScheduleWakeLock.acquire(this, state.cpuTimeout, "delta:maa-patrol")
        if (wake == null) event("patrol.maa.wake.unavailable")
    }

    private fun releaseWake() {
        val held = wake
        wake = null
        ScheduleWakeLock.release(held)
    }

    private fun stopNow() {
        if (state.busy) return
        releaseWake()
        stopAcknowledged()
    }

    private fun stopAcknowledged() {
        if (startId == 0) return
        if (stopSelfResult(startId)) {
            startId = 0
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    final override fun onDestroy() {
        if (active === this) active = null
        released()
        releaseWake()
        event("patrol.maa.stopped")
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 31
        private val state = RunLease()
        private var active: RunForegroundService? = null
        private var awaitingStart = 0L

        internal fun start(context: Context, service: Class<out RunForegroundService>, owner: Long, test: Boolean): Long {
            check(Looper.myLooper() == Looper.getMainLooper())
            val next = state.begin(owner, test)
            check(next != 0L) { "已有任务正在运行" }
            if (next == owner && (awaitingStart == owner || active?.foregroundDenied == false)) return next
            try {
                checkNotNull(context.startForegroundService(Intent(context, service))) { "无法启动前台服务" }
                awaitingStart = next
            } catch (failure: RuntimeException) {
                finish(next)
                throw failure
            }
            if (test) Handler(Looper.getMainLooper()).postDelayed({ finish(next, true) }, RunLease.CPU_MS)
            return next
        }

        internal fun power(owner: Long, timeoutMs: Long, refresh: Boolean = false) {
            check(Looper.myLooper() == Looper.getMainLooper())
            if (state.power(owner, timeoutMs, refresh)) active?.updateWake(refresh)
        }

        /** Android can recreate the service in a new process. No task owns it until one starts. */
        @JvmStatic
        fun stopUnowned() {
            val service = active ?: return
            if (!state.busy && service.startId == 0) service.stopSelf()
        }

        /** The wait was moved to another time while no task owned the service. */
        @JvmStatic
        fun rescheduleUnowned() {
            val service = active ?: return
            if (!state.busy && service.startId == 0) service.recreated()
        }

        internal fun finish(owner: Long, expiry: Boolean = false) {
            check(Looper.myLooper() == Looper.getMainLooper())
            if (state.end(owner, expiry)) {
                if (awaitingStart == owner) awaitingStart = 0L
                active?.stopNow()
            }
        }
    }
}
