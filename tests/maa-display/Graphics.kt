// CPU-only RGBA stand-ins. No device bitmap or file input.
package android.graphics

import android.os.Handler
import java.nio.Buffer
import java.nio.ByteBuffer

class Point { @JvmField var x = 0; @JvmField var y = 0 }
class Rect(val left: Int, val top: Int, val right: Int, val bottom: Int)

class Bitmap(val width: Int, val height: Int) {
    enum class Config { ARGB_8888 }
    companion object {
        @JvmStatic fun createBitmap(w: Int, h: Int, config: Config) = Bitmap(w, h)
        @JvmStatic fun createScaledBitmap(source: Bitmap, w: Int, h: Int, filter: Boolean) =
            if (source.width == w && source.height == h) source else Bitmap(w, h).also { it.bytes.fill(source.bytes[0]) }
    }
    val rowBytes = width * 4
    val bytes = ByteArray(rowBytes * height)
    var recycled = false
    fun copyPixelsFromBuffer(input: Buffer) { (input as ByteBuffer).get(bytes) }
    fun getPixel(x: Int, y: Int): Int {
        val offset = y * rowBytes + x * 4
        fun channel(at: Int) = bytes[offset + at].toInt() and 255
        return (channel(3) shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
    }
    fun copy(config: Config, mutable: Boolean) = Bitmap(width, height).also { bytes.copyInto(it.bytes) }
    fun recycle() { check(!recycled); recycled = true }
}

class Canvas(private val target: Bitmap) {
    fun drawBitmap(strip: Bitmap, x: Float, y: Float, paint: Paint?) {
        val at = y.toInt() * target.rowBytes
        strip.bytes.copyInto(target.bytes, at, 0, minOf(strip.bytes.size, target.bytes.size - at))
    }
}

object BitmapFactory {
    @JvmStatic fun decodeStream(input: java.io.InputStream): Bitmap {
        check(input.read() == 7)
        return Bitmap(1280, 720)
    }
}

class SurfaceTexture {
    fun interface OnFrameAvailableListener { fun onFrameAvailable(texture: SurfaceTexture) }
    var listener: OnFrameAvailableListener? = null
    lateinit var handler: Handler
    var releases = 0
    var size = 0 to 0
    fun setDefaultBufferSize(w: Int, h: Int) { size = w to h }
    fun setOnFrameAvailableListener(callback: OnFrameAvailableListener?, worker: Handler) {
        listener = callback
        handler = worker
    }
    fun setOnFrameAvailableListener(callback: OnFrameAvailableListener?) { listener = callback }
    fun signal(burst: Int = 1) {
        val callback = checkNotNull(listener)
        check(handler.post { repeat(burst) { callback.onFrameAvailable(this) } })
    }
    fun release() { check(listener == null); releases++ }
}
