// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/PrimaryDisplayManager.kt
// app/src/main/java/com/aliothmoon/maafw/third/wrappers/SurfaceControl.java
// app/src/main/native/bridge_capture.cpp
// Lazy capture per launch, sample dimensions at both ends of a request. Read one new RGBA
// image on demand, retire the idle mirror and allow a fresh system screenshot on failure.
package com.aliothmoon.maafw.remote.internal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Handler
import android.os.IBinder
import android.util.Log
import android.view.Surface
import com.aliothmoon.maafw.constant.DefaultDisplayConfig.VD_NAME
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class PrimaryDisplayManager internal constructor(private val context: Context) {
    private companion object {
        const val TAG = "MaaPrimary"
        // These bound the optional mirror, not the game's image or gesture deadlines.
        const val FRAME_WAIT_MS = 220L
        // K60 recipe scrolls leave 2.0-2.2s between requests. Avoid tearing down the
        // mirror between adjacent scrolls. stop() still releases resources immediately.
        const val IDLE_RELEASE_MS = 3_200L
    }

    private class Request {
        val ready = CountDownLatch(1)
        var bitmap: Bitmap? = null
    }

    @Volatile private var stopped = false
    private var unavailable = false
    private var pending: Request? = null
    private var idle: Runnable? = null
    private var handler: Handler? = null
    private var displayInfo: DisplayHelper.Info? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var display: IBinder? = null
    private var reader: ImageReader? = null
    private var reported = false
    private var reportedTimeout = false

    // The caller owns the returned bitmap. A null result requests a new in-memory
    // screencap, never replay the previous image under a newer token.
    @Throws(InterruptedException::class)
    fun capture(): Bitmap? {
        val request = Request()
        try {
            val source = synchronized(DisplayLifecycle.lock) {
                if (stopped || unavailable || pending != null) return null
                val info = DisplayHelper.getDisplayInfo(context)
                if (sizeChanged(info)) {
                    releaseResources()
                    startInternal(info)
                } else {
                    // Discard an image queued before this request, including before an
                    // input recheck. The callback runs under the same lifetime lock.
                    reader?.acquireLatestImage()?.close()
                }
                idle?.let { handler?.removeCallbacks(it) }
                idle = null
                pending = request
                checkNotNull(reader)
            }
            // Don't hold the display lock while waiting. Stop can interrupt this wait.
            val signalled = request.ready.await(FRAME_WAIT_MS, TimeUnit.MILLISECONDS)
            return synchronized(DisplayLifecycle.lock) {
                if (stopped || unavailable || source !== reader) return null
                if (!signalled || request.bitmap == null) {
                    if (!reportedTimeout) {
                        reportedTimeout = true
                        Log.i(TAG, "no new mirror frame, trying one system screenshot")
                    }
                    return null
                }
                if (sizeChanged(DisplayHelper.getDisplayInfo(context))) {
                    releaseResources()
                    return null
                }
                if (!reported) {
                    reported = true
                    val path = if (display == null) "DisplayManager" else "SurfaceControl"
                    Log.i(TAG, "new frame via $path ${source.width}x${source.height}")
                }
                request.bitmap.also { request.bitmap = null }
            }
        } catch (interrupted: InterruptedException) {
            throw interrupted
        } catch (failure: Throwable) {
            synchronized(DisplayLifecycle.lock) { disableMirror(failure) }
            return null
        } finally {
            synchronized(DisplayLifecycle.lock) {
                request.bitmap?.recycle()
                if (pending === request) {
                    pending = null
                    releaseWhenIdle()
                }
            }
        }
    }

    fun stop() {
        stopped = true
        synchronized(DisplayLifecycle.lock) { releaseResources() }
    }

    private fun sizeChanged(info: DisplayHelper.Info): Boolean {
        val old = displayInfo ?: return true
        if (old.width != info.width || old.height != info.height) return true
        // Optional metadata disappearing is not evidence of a new display.
        return display != null && info.layerStack != null && info.layerStack != old.layerStack
    }

    private fun startInternal(info: DisplayHelper.Info) {
        val worker = FrameCaptureHelper.createCaptureHandler("MaaPrimaryCapture")
        handler = worker
        val source = DisplayHelper.newImageReader(info.width, info.height)
        reader = source
        displayInfo = info
        source.setOnImageAvailableListener(::onImageAvailable, worker)
        try {
            virtualDisplay = DisplayHelper.createVirtualDisplay(VD_NAME, info, source.surface)
        } catch (failure: Exception) {
            val layerStack = info.layerStack ?: throw failure
            val token = createDisplay()
            display = token
            val area = Rect(0, 0, info.width, info.height)
            setDisplaySurface(token, source.surface, area, layerStack)
        }
    }

    // Always drain the producer. Idle/late callbacks never populate the next request.
    private fun onImageAvailable(source: ImageReader): Unit = synchronized(DisplayLifecycle.lock) {
        if (stopped || reader !== source) return
        try {
            source.acquireLatestImage()?.use { image ->
                val request = pending ?: return
                // The caller can already have taken ownership of the first bitmap
                // before its finally block retires this request.
                if (request.ready.count == 0L) return
                request.bitmap = DisplayHelper.copy(image, checkNotNull(displayInfo))
                request.ready.countDown()
            }
        } catch (failure: Throwable) {
            disableMirror(failure)
        }
    }

    private fun disableMirror(failure: Throwable) {
        unavailable = true
        releaseResources()
        if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
        Log.w(TAG, "using system screenshots for this launch: " + failure.javaClass.simpleName)
    }

    // No persistent primary capture during a long wait or with a game left open.
    private fun releaseWhenIdle() {
        val worker = handler ?: return
        val release = object : Runnable {
            override fun run() = synchronized(DisplayLifecycle.lock) {
                if (idle === this && pending == null) releaseResources()
            }
        }
        idle = release
        if (!worker.postDelayed(release, IDLE_RELEASE_MS)) releaseResources()
    }

    private fun releaseResources() {
        val source = reader
        reader = null
        idle = null
        pending?.ready?.countDown()
        pending = null
        displayInfo = null
        reported = false
        releaseStep("listener") { source?.setOnImageAvailableListener(null, null) }
        releaseStep("mirror") { virtualDisplay?.release() }
        virtualDisplay = null
        display?.let { token ->
            releaseStep("projection") {
                Class.forName("android.view.SurfaceControl").getMethod("destroyDisplay", IBinder::class.java)
                    .invoke(null, token)
            }
        }
        display = null
        releaseStep("reader") { source?.close() }
        releaseStep("worker") { handler?.looper?.quitSafely() }
        handler = null
    }

    private inline fun releaseStep(name: String, action: () -> Unit) {
        runCatching(action).onFailure { Log.w(TAG, "release $name failed: " + it.javaClass.simpleName) }
    }

    private fun createDisplay(): IBinder {
        val api = Class.forName("android.view.SurfaceControl")
        // Don't allocate a projection if the matching destruction API is absent.
        api.getMethod("destroyDisplay", IBinder::class.java)
        return api.getMethod("createDisplay", String::class.java, java.lang.Boolean.TYPE)
            .invoke(null, VD_NAME, false) as IBinder
    }

    private fun setDisplaySurface(token: IBinder, surface: Surface, area: Rect, layerStack: Int) {
        val api = Class.forName("android.view.SurfaceControl")
        val binder = IBinder::class.java
        val rect = Rect::class.java
        val close = api.getMethod("closeTransaction")
        api.getMethod("openTransaction").invoke(null)
        try {
            api.getMethod("setDisplaySurface", binder, Surface::class.java).invoke(null, token, surface)
            api.getMethod("setDisplayProjection", binder, Integer.TYPE, rect, rect)
                .invoke(null, token, 0, area, area)
            api.getMethod("setDisplayLayerStack", binder, Integer.TYPE).invoke(null, token, layerStack)
        } finally {
            close.invoke(null)
        }
    }
}
