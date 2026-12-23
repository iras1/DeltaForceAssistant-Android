package android.view

import android.graphics.Point
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.IBinder
import java.lang.reflect.Proxy

class Surface(val input: SurfaceTexture?) {
    var releases = 0
    val isValid: Boolean get() = releases == 0
    fun release() { releases++ }
}

class Display(val displayId: Int) {
    val rotation = 0
    val flags = 0x380
    var isValid = true
    fun getRealSize(point: Point) { point.x = 8; point.y = 3 }
}

object SurfaceControl {
    var opened = 0
    var closed = 0
    var destroyed = 0
    var failProjection = false
    @JvmStatic fun createDisplay(name: String, secure: Boolean): IBinder {
        check(!secure)
        return Proxy.newProxyInstance(IBinder::class.java.classLoader, arrayOf(IBinder::class.java))
            { _, _, _ -> error("unexpected binder call") } as IBinder
    }
    @JvmStatic fun openTransaction() { opened++ }
    @JvmStatic fun closeTransaction() { closed++ }
    @JvmStatic fun setDisplaySurface(token: IBinder, surface: Surface) { check(surface.isValid) }
    @JvmStatic fun setDisplayProjection(token: IBinder, rotation: Int, input: Rect, output: Rect) {
        if (failProjection) error("projection")
        check(rotation == 0 && input == output)
    }
    @JvmStatic fun setDisplayLayerStack(token: IBinder, layer: Int) { check(layer == 9) }
    @JvmStatic fun destroyDisplay(token: IBinder) { destroyed++ }
}
