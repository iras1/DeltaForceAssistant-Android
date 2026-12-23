// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/RemoteServiceImpl.kt
// Per-service mode changes, display cleanup and launch rollback. Own only the Binder
// copy of the target. No physical display size override or persistent flag file.
package com.aliothmoon.maafw.remote.internal

import android.content.Context
import android.hardware.display.VirtualDisplay
import android.util.Log
import android.view.Surface

class ScreenManager {
    val virtual = VirtualDisplayManager()
    private var primary: PrimaryDisplayManager? = null
    private var target: Surface? = null

    fun startPrimary(context: Context): PrimaryDisplayManager = synchronized(DisplayLifecycle.lock) {
        destroy()
        PrimaryDisplayManager(context).also { primary = it }
    }

    // Take ownership on entry, before package/user lookup. A rejected launch must also
    // release the service-side Surface. The client EGL texture has a separate lifetime.
    fun prepareVirtual(surface: Surface?) = synchronized(DisplayLifecycle.lock) {
        destroy()
        target = surface
    }

    fun startVirtual(shell: Context): VirtualDisplay = synchronized(DisplayLifecycle.lock) {
        try {
            virtual.start(shell, checkNotNull(target) { "缺少虚拟屏画面" })
        } catch (failure: Throwable) {
            destroy()
            throw failure
        }
    }

    fun surfaceValid(): Boolean = synchronized(DisplayLifecycle.lock) { target?.isValid == true }

    fun destroy(): Unit = synchronized(DisplayLifecycle.lock) {
        val foreground = primary
        val surface = target
        primary = null
        target = null
        runCatching { foreground?.stop() }.onFailure { Log.w("MaaScreen", "primary stop failed", it) }
        runCatching { virtual.stop() }.onFailure { Log.w("MaaScreen", "virtual stop failed", it) }
        runCatching { surface?.release() }.onFailure { Log.w("MaaScreen", "target release failed", it) }
    }
}
