package android.media

import android.os.Handler
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicReference

class Image(val width: Int, val height: Int, val sample: Int, padding: Int = 0, cut: Int = 0) : AutoCloseable {
    class Plane(val buffer: ByteBuffer, val rowStride: Int, val pixelStride: Int = 4)
    val format = 1
    var closes = 0
    val planes: Array<Plane>
    init {
        val stride = 4 * width + padding
        // Non-zero offset and no trailing padding on the final row.
        val bytes = ByteBuffer.allocate(3 + stride * height - padding)
        for (y in 0 until height) for (x in 0 until width * 4)
            bytes.put(3 + y * stride + x, (sample + y + x).toByte())
        bytes.position(3)
        bytes.limit(bytes.limit() - cut)
        planes = arrayOf(Plane(bytes, stride))
    }
    override fun close() { closes++ }
}

class ImageReader(val width: Int, val height: Int) {
    companion object {
        val created = LinkedBlockingQueue<ImageReader>()
        var rejectUsage = false
        @JvmStatic fun newInstance(w: Int, h: Int, format: Int, count: Int, usage: Long): ImageReader {
            if (rejectUsage) throw IllegalArgumentException("usage")
            return newInstance(w, h, format, count)
        }
        @JvmStatic fun newInstance(w: Int, h: Int, format: Int, count: Int) = ImageReader(w, h)
    }
    fun interface OnImageAvailableListener { fun onImageAvailable(reader: ImageReader) }
    val surface = Surface(null)
    val current = AtomicReference<Image?>()
    @Volatile var closes = 0
    @Volatile var listener: OnImageAvailableListener? = null
    lateinit var worker: Handler
    val drains = LinkedBlockingQueue<Boolean>()
    fun setOnImageAvailableListener(callback: OnImageAvailableListener?, handler: Handler?) {
        listener = callback
        if (handler != null) { worker = handler; created.add(this) }
    }
    fun offer(image: Image) {
        check(current.getAndSet(image) == null)
        val callback = checkNotNull(listener)
        check(worker.post { callback.onImageAvailable(this) })
    }
    fun acquireLatestImage(): Image? {
        check(closes == 0)
        val image = current.getAndSet(null)
        drains.add(image != null)
        return image
    }
    fun close() {
        check(listener == null)
        current.getAndSet(null)?.close()
        closes++
    }
}
