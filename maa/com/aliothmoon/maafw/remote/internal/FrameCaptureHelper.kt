// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/FrameCaptureHelper.kt
// Do not fail capture if the app cannot raise thread priority.
package com.aliothmoon.maafw.remote.internal

import android.os.Handler
import android.os.HandlerThread
import android.os.Process

object FrameCaptureHelper {

    fun createCaptureHandler(name: String): Handler {
        val thread = object : HandlerThread(name) {
            override fun onLooperPrepared() {
                // Double check and ensure the priority is set correctly
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            }
        }
        thread.start()
        return Handler(thread.looper)
    }
}
