package displaychecks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.DisplayManagerGlobal
import android.media.Image
import android.media.ImageReader
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceControl
import com.aliothmoon.maafw.remote.internal.PrimaryDisplayManager
import com.aliothmoon.maafw.remote.internal.ScreenManager
import com.aliothmoon.maafw.remote.internal.VirtualFrameCapture
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS

private fun PrimaryDisplayManager.next() = CompletableFuture.supplyAsync { capture() }
private fun reader() = checkNotNull(ImageReader.created.poll(2, SECONDS))
private fun CompletableFuture<Bitmap?>.image() = checkNotNull(get(2, SECONDS))

private fun primary() {
    val screens = ScreenManager()
    val context = Context()
    val first = screens.startPrimary(context)
    check(ImageReader.created.isEmpty())
    val request = first.next()
    val source = reader()
    val padded = Image(6, 4, 5, padding = 13)
    source.offer(padded)
    val bitmap = request.image()
    check(bitmap.width == 6 && bitmap.height == 4 && padded.closes == 1)
    check(bitmap.bytes.indices.all { bitmap.bytes[it] == (5 + it / 24 + it % 24).toByte() })

    // A buffer already in the queue before a request must not count as fresh evidence.
    source.drains.clear()
    // K60's recipe OCR routinely takes more than two seconds. Keep the mirror, not the pixels.
    Thread.sleep(2_200L)
    check(source.closes == 0 && DisplayManager.mirrors.size == 1)
    val old = Image(6, 4, 47)
    source.current.set(old)
    val recheck = first.next()
    check(source.drains.poll(2, SECONDS) == true)
    source.offer(Image(6, 4, 9))
    check(recheck.image().bytes[0].toInt() == 9 && old.closes == 1)
    check(first.capture() == null)
    check(source.closes == 0 && DisplayManager.mirrors.size == 1)

    // Change the actual logical canvas between acquisition and publication.
    source.drains.clear()
    val rotate = first.next()
    check(source.drains.poll(2, SECONDS) == false)
    DisplayManagerGlobal.info.logicalWidth = 8
    source.offer(Image(6, 4, 44))
    check(rotate.get(2, SECONDS) == null && source.closes == 1)
    check(DisplayManager.mirrors.first().releases == 1)
    DisplayManagerGlobal.info.logicalHeight = 67
    val resized = first.next()
    val next = reader()
    next.offer(Image(8, 67, 55, padding = 8))
    val tall = resized.image()
    check(tall.width == 8 && tall.height == 67)
    check(tall.bytes.indices.all { tall.bytes[it] == (55 + it / 32 + it % 32).toByte() })
    check(next.worker.looper.queue.awaitTermination(5, SECONDS))
    check(next.closes == 1 && next.listener == null)

    // Stop a pending capture. A delayed callback must ignore a closed reader.
    val pending = first.next()
    val last = reader()
    val late = checkNotNull(last.listener)
    first.stop()
    late.onImageAvailable(last)
    check(pending.get(2, SECONDS) == null && last.closes == 1 && first.capture() == null)
    screens.destroy()
    DisplayManagerGlobal.info.logicalHeight = 4
    check(DisplayManager.mirrors.all { it.releases == 1 })
    println("PASS primary fresh and padded frames, 2.2s inter-scroll reuse, queue drain, timeout, rotation, idle release, cancellation")
}

private fun primaryFallback() {
    val screens = ScreenManager()
    val context = Context()
    // Missing hidden display info and an unsupported usage mask must not block.
    DisplayManagerGlobal.available = false
    ImageReader.rejectUsage = true
    val primary = screens.startPrimary(context)
    val fallback = primary.next()
    val plain = reader()
    plain.offer(Image(8, 3, 29))
    check(fallback.image().height == 3)
    // Optional layer-stack metadata returning on the next frame at the same
    // dimensions must not recreate a working DisplayManager mirror.
    DisplayManagerGlobal.info.logicalHeight = 3
    DisplayManagerGlobal.available = true
    check(primary.capture() == null && ImageReader.created.isEmpty())
    DisplayManager.mirrors.last().failRelease = true
    screens.destroy()
    check(plain.closes == 1 && plain.worker.looper.queue.awaitTermination(2, SECONDS))
    DisplayManagerGlobal.info.logicalHeight = 4
    ImageReader.rejectUsage = false

    DisplayManager.failMirror = true
    val earlier = screens.startPrimary(context).next()
    val source = reader()
    source.offer(Image(8, 4, 5))
    check(earlier.image().bytes[0].toInt() == 5)
    screens.destroy()
    check(SurfaceControl.opened == 1 && SurfaceControl.closed == 1 && SurfaceControl.destroyed == 1)

    SurfaceControl.failProjection = true
    val failed = screens.startPrimary(context)
    check(failed.capture() == null && failed.capture() == null)
    check(reader().closes == 1 && ImageReader.created.isEmpty())
    check(SurfaceControl.opened == 2 && SurfaceControl.closed == 2 && SurfaceControl.destroyed == 2)
    DisplayManager.failMirror = false
    val badLayout = screens.startPrimary(context)
    val request = badLayout.next()
    val truncated = Image(8, 4, 13, padding = 4, cut = 1)
    val stream = reader()
    stream.offer(truncated)
    check(request.get(2, SECONDS) == null && stream.closes == 1 && truncated.closes == 1)
    check(badLayout.capture() == null && ImageReader.created.isEmpty())
    screens.destroy()
    println("PASS public display size, plain ImageReader, SurfaceControl fallback, rollback, corrupt layout")
}

private class Renderer : VirtualFrameCapture.Renderer {
    val texture = SurfaceTexture()
    var acquireFailure = false
    var attachFailure = false
    var readFailure = false
    var probeFailure = false
    var swapFailure = false
    var initFailure = false
    var reads = 0
    var frames = 0
    var attached = 0
    var released = 0
    var errors = 0
    var cached: Bitmap? = null
    var blocked = false
    val reading = CountDownLatch(1)
    val resume = CountDownLatch(1)
    override fun init(): SurfaceTexture { check(!initFailure); return texture }
    override fun acquire(source: SurfaceTexture) { check(source === texture && !acquireFailure) }
    override fun onFrame(received: Long) { frames++; check(!probeFailure) }
    override fun readPixels(output: Bitmap) {
        check(!readFailure)
        if (blocked) { reading.countDown(); check(resume.await(2, SECONDS)) }
        cached = output
        output.bytes.fill(frames.toByte())
        reads++
    }
    override fun attachPreview(target: SurfaceTexture) { check(!attachFailure); attached++ }
    override fun renderPreview(): Boolean { check(!swapFailure); return true }
    override fun detachPreview() { attached = 0 }
    override fun releaseRenderer() { released++ }
    override fun report(message: String, failure: RuntimeException) { errors++ }
}

private fun virtualFrames() {
    val renderer = Renderer()
    val frames = VirtualFrameCapture(renderer, 4, 3)
    val texture = renderer.texture
    val stamp = longArrayOf(-1L, -1L)
    check(texture.size == 4 to 3 && frames.snapshot(stamp) == null && stamp[0] == -1L)
    texture.signal(4)
    val first = checkNotNull(frames.snapshot(stamp))
    check(stamp.contentEquals(longArrayOf(1, 1_000)) && first.bytes[0].toInt() == 1)
    first.bytes.fill(49)
    first.recycle()
    check(frames.snapshot(stamp)?.bytes?.first()?.toInt() == 1 && renderer.reads == 1)
    check(stamp[0] == 1L && stamp[1] == 1_000L)
    val preview = SurfaceTexture()
    frames.setPreview(preview)
    frames.setPreview(preview)
    check(renderer.attached == 1 && frames.swaps == 1L)
    renderer.swapFailure = true
    texture.signal()
    check(frames.snapshot(stamp) != null && stamp[0] == 2L && renderer.attached == 0)
    renderer.swapFailure = false
    renderer.attachFailure = true
    frames.setPreview(preview)
    check(renderer.attached == 0)
    renderer.attachFailure = false
    frames.setPreview(preview)
    check(renderer.attached == 1 && frames.swaps == 2L)
    frames.setPreview(null)
    renderer.acquireFailure = true
    texture.signal()
    check(frames.snapshot(stamp) != null && stamp[0] == 2L)
    renderer.acquireFailure = false
    renderer.readFailure = true
    texture.signal()
    check(frames.snapshot(stamp) == null && stamp[0] == 2L)
    renderer.readFailure = false
    check(frames.snapshot(stamp) != null && stamp[0] == 3L && renderer.errors == 4)
    SystemClock.now += 10_000L
    check(frames.snapshot(stamp) != null)
    SystemClock.now++
    check(frames.snapshot(stamp) == null && frames.frame == 3L)
    val late = checkNotNull(texture.listener)
    renderer.blocked = true
    texture.signal()
    val incident = frames.incidentFrame()
    check(renderer.reading.await(2, SECONDS))
    val released = CompletableFuture.runAsync { frames.close() }
    renderer.resume.countDown()
    check(incident.image().bytes[0].toInt() == 4)
    released.get(2, SECONDS)
    frames.close()
    late.onFrameAvailable(texture)
    check(frames.snapshot(stamp) == null && frames.incidentFrame().get(2, SECONDS) == null)
    check(checkNotNull(renderer.cached).recycled && frames.surface.releases == 1 && texture.releases == 1)
    check(renderer.released == 1 && preview.releases == 0 && frames.frame == 4L)
    val failing = Renderer().apply { initFailure = true }
    check(runCatching { VirtualFrameCapture(failing, 4, 3) }.isFailure && failing.released == 1)
    // An unread texture followed by a partial acquire must not get the old stamp.
    val partial = Renderer().apply { readFailure = true }
    VirtualFrameCapture(partial, 4, 3).use { capture ->
        partial.texture.signal()
        check(capture.snapshot(stamp) == null && capture.frame == 1L)
        partial.readFailure = false
        partial.acquireFailure = true
        partial.texture.signal()
        check(capture.snapshot(stamp) == null && capture.frame == 1L)
        partial.acquireFailure = false
        partial.probeFailure = true
        partial.texture.signal()
        check(capture.snapshot(stamp) != null && stamp[0] == 2L && partial.errors == 3)
    }
    println("PASS virtual stamp and copy ownership, preview detach/reattach, EGL errors, TTL, incident before close")
}

private fun concurrentClose() {
    val pool = Executors.newFixedThreadPool(4) { Thread(it).apply { isDaemon = true } }
    try {
        repeat(40) {
            val renderer = Renderer()
            val capture = VirtualFrameCapture(renderer, 4, 3)
            renderer.texture.signal()
            val start = CyclicBarrier(4)
            val actions = listOf<() -> Unit>(
                { capture.snapshot(null)?.recycle() },
                { capture.incidentFrame().get(2, SECONDS)?.recycle() },
                { capture.setPreview(SurfaceTexture()); capture.close() },
                { capture.close() }
            )
            val races = actions.map { action ->
                CompletableFuture.runAsync({ start.await(2, SECONDS); action() }, pool)
            }
            CompletableFuture.allOf(*races.toTypedArray()).get(3, SECONDS)
            check(renderer.released == 1 && renderer.texture.releases == 1 && capture.surface.releases == 1)
        }
    } finally {
        pool.shutdownNow()
    }
    println("PASS 40 concurrent preview, snapshot, incident and double-close races")
}

private fun lifecycle() {
    val screens = ScreenManager()
    val context = Context()
    context.dm.rejectTrusted = true
    val first = Surface(null)
    screens.prepareVirtual(first)
    val display = screens.startVirtual(context)
    val session = screens.virtual
    val epoch = session.updateUse(0L, false, false)
    check(epoch > 0 && session.getFlagTier() == 1 && session.groupId == -1 && screens.surfaceValid())
    check(context.dm.requests.size == 2)
    val primary = screens.startPrimary(context)
    check(first.releases == 1 && display.releases == 1 && display.surfaceValidOnRelease)
    check(session.updateUse(epoch, true, true) == 0L)
    val second = Surface(null)
    screens.prepareVirtual(second)
    check(primary.capture() == null && ImageReader.created.isEmpty())
    screens.startVirtual(context)
    check(session.updateUse(epoch, true, true) > epoch)
    screens.destroy()
    screens.destroy()
    check(second.releases == 1 && !screens.surfaceValid())
    context.dm.rejectAll = true
    val denied = Surface(null)
    screens.prepareVirtual(denied)
    check(runCatching { screens.startVirtual(context) }.isFailure && denied.releases == 1)
    context.dm.rejectAll = false
    context.dm.invalid = true
    val invalid = Surface(null)
    screens.prepareVirtual(invalid)
    check(runCatching { screens.startVirtual(context) }.isFailure && invalid.releases == 1)
    check(context.dm.targets.all { it.releases == 1 && it.surfaceValidOnRelease })
    val early = Surface(null)
    screens.prepareVirtual(early)
    screens.destroy()
    check(early.releases == 1)
    println("PASS display downgrade, mode switch, epoch isolation, producer-before-surface release, partial launch")
}

fun main() {
    primary()
    primaryFallback()
    virtualFrames()
    concurrentClose()
    lifecycle()
}
