// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/native/bridge_capture.cpp
// app/src/main/native/bridge_frame_buffer.cpp
// app/src/main/native/bridge_preview.cpp
// Port the latest-frame pipeline to a SurfaceTexture and one serialized EGL worker.
// Keep the assistant's real frame stamp, ten-second cache and caller-owned copies.
// No seed/blank frames, automatic resets, BGR conversion or MaaFramework dependency.
package com.aliothmoon.maafw.remote.internal

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

class VirtualFrameCapture(
    private val renderer: Renderer,
    private val width: Int,
    private val height: Int
) : AutoCloseable {
    interface Renderer {
        fun init(): SurfaceTexture
        fun acquire(source: SurfaceTexture)
        fun readPixels(output: Bitmap)
        fun onFrame(received: Long)
        fun attachPreview(target: SurfaceTexture)
        fun renderPreview(): Boolean
        fun detachPreview()
        fun releaseRenderer()
        fun report(message: String, failure: RuntimeException)
    }

    private companion object {
        const val SNAPSHOT_MAX_AGE_MS = 10_000L
    }

    private val handler = FrameCaptureHelper.createCaptureHandler("DeltaGameFrames")
    private val gate = Any()
    @Volatile private var closing = false
    @Volatile var frame = 0L
        private set
    @Volatile var received = 0L
        private set
    @Volatile var swaps = 0L
        private set

    // Only the capture worker may touch a texture or the current mutable bitmap.
    private var source: SurfaceTexture? = null
    private var preview: SurfaceTexture? = null
    private var queued = false
    private val drain = Runnable { consumeLatestImage() }
    private var textureReady = false
    private var latest: Bitmap? = null
    private var readFrame = 0L
    val surface: Surface

    init {
        try {
            surface = checkNotNull(call {
                try {
                    val texture = renderer.init()
                    source = texture
                    texture.setDefaultBufferSize(width, height)
                    texture.setOnFrameAvailableListener(::onImageAvailable, handler)
                    Surface(texture)
                } catch (failure: Throwable) {
                    releaseResources(null)
                    throw failure
                }
            })
        } catch (failure: Throwable) {
            handler.looper.quitSafely()
            throw failure
        }
    }

    // updateTexImage consumes the newest buffer. A burst of pending callbacks may
    // describe a single acquired image. Never count the other notifications as frames.
    private fun onImageAvailable(sender: SurfaceTexture) {
        if (closing || source !== sender || queued) return
        queued = true
        if (!handler.post(drain)) queued = false
    }

    private fun consumeLatestImage() {
        if (!queued) return
        queued = false
        val texture = source ?: return
        // updateTexImage may have succeeded before the transform read failed.
        // Never read that texture back using the preceding frame's stamp.
        textureReady = false
        try {
            renderer.acquire(texture)
        } catch (failure: RuntimeException) {
            renderer.report("Could not acquire game frame", failure)
            return
        }
        textureReady = true
        received = SystemClock.elapsedRealtime()
        frame++
        try {
            renderer.onFrame(received)
        } catch (failure: RuntimeException) {
            renderer.report("Frame observation failed", failure)
        }
        if (preview == null) return
        try {
            if (renderer.renderPreview()) swaps++
        } catch (failure: RuntimeException) {
            renderer.report("Preview surface became unavailable", failure)
            detachPreview()
        }
    }

    fun setPreview(target: SurfaceTexture?) {
        call {
            if (target === preview) return@call
            detachPreview()
            if (target == null) return@call
            try {
                renderer.attachPreview(target)
                preview = target
                if (textureReady && renderer.renderPreview()) swaps++
            } catch (failure: RuntimeException) {
                renderer.report("Could not attach the game preview", failure)
                detachPreview()
            }
        }
    }

    private fun detachPreview() {
        preview = null
        try {
            renderer.detachPreview()
        } catch (failure: RuntimeException) {
            renderer.report("Could not detach the game preview", failure)
        }
    }

    // For synchronous startup/brightness probes on this worker only. Do not retain.
    fun borrowCurrentFrame(): Bitmap? {
        check(Looper.myLooper() === handler.looper)
        if (frame == 0L) return null
        if (readFrame == frame) return latest
        if (!textureReady) return null
        return try {
            val bitmap = latest ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { latest = it }
            renderer.readPixels(bitmap)
            readFrame = frame
            bitmap
        } catch (failure: RuntimeException) {
            renderer.report("Could not read the game frame", failure)
            null
        }
    }

    private fun copyOnRenderer(stamp: LongArray?): Bitmap? {
        consumeLatestImage()
        if (frame == 0L || SystemClock.elapsedRealtime() - received > SNAPSHOT_MAX_AGE_MS) return null
        val result = borrowCurrentFrame()?.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        if (stamp != null) {
            stamp[0] = frame
            stamp[1] = received
        }
        return result
    }

    fun snapshot(stamp: LongArray?): Bitmap? = call { copyOnRenderer(stamp) }

    // An accepted incident read must finish ahead of teardown, including when close
    // races a disconnect. Never wait on the caller's UI thread to obtain this image.
    fun incidentFrame(): CompletableFuture<Bitmap?> {
        val result = CompletableFuture<Bitmap?>()
        val read = Runnable {
            if (!result.isDone) {
                try {
                    val image = copyOnRenderer(null)
                    if (!result.complete(image)) image?.recycle()
                } catch (_: RuntimeException) {
                    result.complete(null)
                }
            }
        }
        if (!enqueue(read)) result.complete(null)
        return result
    }

    override fun close() {
        val release = FutureTask(Callable {
            try {
                releaseResources(surface)
            } finally {
                handler.looper.quitSafely()
            }
        })
        if (enqueue(release, close = true) && Looper.myLooper() !== handler.looper) await(release)
    }

    private fun releaseResources(surface: Surface?) {
        val texture = source
        source = null
        queued = false
        textureReady = false
        runCatching { texture?.setOnFrameAvailableListener(null) }
        if (preview != null) detachPreview()
        runCatching { surface?.release() }
        runCatching { texture?.release() }
        latest?.recycle()
        latest = null
        renderer.releaseRenderer()
    }

    // Queue admission and shutdown share one lock. No caller can enqueue a FutureTask
    // behind the final release and then wait forever on a stopped looper.
    private fun enqueue(task: Runnable, close: Boolean = false): Boolean = synchronized(gate) {
        if (closing) return false
        if (close) closing = true
        handler.post(task)
    }

    private fun <T> call(action: () -> T): T? {
        if (Looper.myLooper() === handler.looper) return if (closing) null else action()
        val task = FutureTask(Callable { action() })
        if (!enqueue(task)) return null
        return await(task)
    }

    private fun <T> await(task: FutureTask<T>): T {
        var interrupted = false
        try {
            while (true) {
                try {
                    return task.get()
                } catch (_: InterruptedException) {
                    interrupted = true
                } catch (failure: ExecutionException) {
                    throw failure.cause ?: failure
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }
}
