// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/PowerController.kt
// Also third/wrappers/PowerManager.java. Pulse the virtual display. The host wake window expires on sleep, task end or timeout.
package com.aliothmoon.maafw.remote.internal

import android.content.Context
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import com.aliothmoon.maafw.constant.DefaultDisplayConfig.DISPLAY_NONE

internal class PowerController {
    private val keepAliveLock = Any()
    private var keepAliveDisplayId = DISPLAY_NONE
    private var keepAliveThread: Thread? = null
    private var session: DisplayPower? = null

    fun start(shell: Context, screen: Display, group: Int) {
        if (!independent(screen.displayId, group)) return
        val power = DisplayPower(shell, screen)
        synchronized(keepAliveLock) {
            session = power
            keepAliveDisplayId = screen.displayId
            if (keepAliveThread != null) {
                keepAliveLock.notifyChanged()
                return
            }
            keepAliveThread = Thread(::runKeepAlive).apply {
                name = "power-user-activity-keepalive"
                isDaemon = true
                start()
            }
        }
    }

    fun updateHostDeadline(until: Long) {
        synchronized(keepAliveLock) {
            val now = SystemClock.elapsedRealtime()
            session?.hostUntil = if (until > now) minOf(until, now + 90_000L) else 0L
            if (until > now) keepAliveLock.notifyChanged()
        }
    }

    fun stopUserActivityKeepAlive() {
        synchronized(keepAliveLock) {
            keepAliveDisplayId = DISPLAY_NONE
            session = null
            keepAliveLock.notifyChanged()
        }
    }

    // As upstream, publish an idle thread and read the current target in one critical section.
    private fun nextKeepAliveDisplay(): DisplayPower? = synchronized(keepAliveLock) {
        session.also { if (keepAliveDisplayId == DISPLAY_NONE) keepAliveThread = null }
    }

    private fun runKeepAlive() {
        while (true) {
            val target = nextKeepAliveDisplay() ?: break
            runCatching { target.pulse { synchronized(keepAliveLock) { session === target } } }
                .onFailure { if (!target.reported) {
                    target.reported = true
                    Log.w("MaaPower", "display heartbeat unavailable", it)
                } }
            synchronized(keepAliveLock) {
                if (session === target) try { keepAliveLock.pause() } catch (_: InterruptedException) { }
            }
        }
    }

    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun Any.notifyChanged() = (this as java.lang.Object).notifyAll()
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun Any.pause() = (this as java.lang.Object).wait(4_000L)

    companion object {
        internal fun independent(id: Int, group: Int) = id > 0 && group > 0
        internal fun targetKeepAliveDisplay(
            displayId: Int?, groupId: Int, taskKeepAlive: Boolean, previewKeepAlive: Boolean
        ): Int? = displayId?.takeIf { independent(it, groupId) && (taskKeepAlive || previewKeepAlive) }
    }
}

private class DisplayPower(private val shell: Context, private val display: Display) {
    private val id = display.displayId
    var reported = false
    @Volatile var hostUntil = 0L
    private val remote by lazy {
        runCatching {
            val token = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
                .invoke(null, "power")
            Class.forName("android.os.IPowerManager\$Stub").getMethod("asInterface", IBinder::class.java)
                .invoke(null, token)
        }.getOrNull()
    }
    private val scoped by lazy { shell.createDisplayContext(display).getSystemService(PowerManager::class.java) }

    fun pulse(current: () -> Boolean) {
        if (id <= 0 || !display.isValid || !current()) return
        val pm = remote
        if (pm != null) {
            val api = Class.forName("android.os.IPowerManager")
            val int = Integer.TYPE
            // A virtual-display wakeUp must never target the primary display.
            if (Build.VERSION.SDK_INT >= 36 && runCatching {
                    api.getMethod("isDisplayInteractive", int).invoke(pm, id)
                }.getOrNull() == false && current() && display.isValid) {
                runCatching {
                    api.getMethod("wakeUpWithDisplayId", java.lang.Long.TYPE, int, String::class.java,
                        String::class.java, int).invoke(pm, SystemClock.uptimeMillis(), 2, "maafw:wake",
                        shell.packageName, id)
                }
            }
            val activity = runCatching { api.getMethod("userActivity", int, java.lang.Long.TYPE, int, int) }.getOrNull()
            if (activity != null) {
                // Only after the app already woke the host. userActivity keeps a
                // visible keyguard alive without dismissing it or waking an off screen.
                val until = hostUntil
                if (until > 0L && current()) {
                    val awake = runCatching { shell.getSystemService(PowerManager::class.java)?.isInteractive }.getOrNull()
                    if (awake != true || SystemClock.elapsedRealtime() >= until) {
                        hostUntil = 0L
                    } else if (hostUntil == until && current()) {
                        runCatching { activity.invoke(pm, Display.DEFAULT_DISPLAY, SystemClock.uptimeMillis(), 0, 0) }
                            .onFailure { hostUntil = 0L; Log.w("MaaPower", "host heartbeat unavailable", it) }
                    }
                }
                if (current() && display.isValid) activity.invoke(pm, id, SystemClock.uptimeMillis(), 0, 0)
                return
            }
        }
        val power = scoped ?: return
        if (current() && display.isValid && display.state == Display.STATE_ON) {
            PowerManager::class.java.getMethod("userActivity", java.lang.Long.TYPE, Integer.TYPE, Integer.TYPE)
                .invoke(power, SystemClock.uptimeMillis(), 0, 0)
        }
    }
}
