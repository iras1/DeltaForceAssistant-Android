// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/DisplayHelper.kt
// app/src/main/java/com/aliothmoon/maafw/third/wrappers/DisplayManager.java
// app/src/main/native/bridge_frame_buffer.cpp
// Primary display only. Resolve rotated logical size, tolerate missing hidden fields and
// copy RGBA to an Android bitmap without row padding or the optional BGR engine bridge.
package com.aliothmoon.maafw.remote.internal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.HardwareBuffer
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.view.Display
import android.view.Surface
import java.nio.ByteBuffer

internal object DisplayHelper {
    private const val MAX_IMAGES = 3
    private const val PRIMARY = Display.DEFAULT_DISPLAY

    data class Info(val width: Int, val height: Int, val layerStack: Int?) {
        init {
            // Apply the same bounds as the existing raw screenshot decoder.
            require(width in 1..8192 && height > 0 && width.toLong() * height <= 16_777_216)
        }
    }

    @Suppress("DEPRECATION")
    fun getDisplayInfo(context: Context): Info {
        // DisplayInfo dimensions already include rotation. Layer stack is only needed
        // for the older SurfaceControl route, never to authorize capture or input.
        return runCatching {
            val api = Class.forName("android.hardware.display.DisplayManagerGlobal")
            val manager = api.getMethod("getInstance").invoke(null)
            val info = checkNotNull(api.getMethod("getDisplayInfo", Integer.TYPE).invoke(manager, PRIMARY))
            fun field(name: String) = info.javaClass.getDeclaredField(name).getInt(info)
            Info(field("logicalWidth"), field("logicalHeight"), runCatching { field("layerStack") }.getOrNull())
        }.getOrElse {
            val dm = checkNotNull(context.getSystemService(DisplayManager::class.java))
            val size = Point()
            checkNotNull(dm.getDisplay(PRIMARY)).getRealSize(size)
            Info(size.x, size.y, null)
        }
    }

    fun newImageReader(width: Int, height: Int): ImageReader = try {
        ImageReader.newInstance(
            width, height, PixelFormat.RGBA_8888, MAX_IMAGES,
            HardwareBuffer.USAGE_CPU_READ_OFTEN or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
        )
    } catch (_: IllegalArgumentException) {
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, MAX_IMAGES)
    } catch (_: UnsupportedOperationException) {
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, MAX_IMAGES)
    }

    fun createVirtualDisplay(name: String, info: Info, surface: Surface) =
        checkNotNull(DisplayManager::class.java.getMethod(
            "createVirtualDisplay", String::class.java, Integer.TYPE, Integer.TYPE,
            Integer.TYPE, Surface::class.java
        ).invoke(null, name, info.width, info.height, PRIMARY, surface) as? android.hardware.display.VirtualDisplay)

    fun copy(image: Image, info: Info): Bitmap {
        val (width, height) = info
        require(image.width == width && image.height == height && image.format == PixelFormat.RGBA_8888)
        val plane = image.planes.single()
        require(plane.pixelStride == 4)
        val rowBytes = width * 4
        val bytes = plane.buffer.duplicate()
        val stride = plane.rowStride
        require(stride >= rowBytes && (height - 1L) * stride + rowBytes <= bytes.remaining())
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            check(result.rowBytes == rowBytes)
            if (stride == rowBytes) result.copyPixelsFromBuffer(bytes)
            else copyPadded(bytes, stride, result)
            return result
        } catch (failure: Throwable) {
            result.recycle()
            throw failure
        }
    }

    // Use the assistant's small-strip approach for padded planes. Never retain a
    // second full primary frame while waiting for the next capture or idle release.
    private fun copyPadded(bytes: ByteBuffer, stride: Int, result: Bitmap) {
        val rows = minOf(32, result.height)
        val strip = Bitmap.createBitmap(result.width, rows, Bitmap.Config.ARGB_8888)
        try {
            val rowBytes = result.rowBytes
            check(strip.rowBytes == rowBytes)
            val packed = ByteBuffer.allocate(rowBytes * rows)
            val canvas = Canvas(result)
            val base = bytes.position()
            for (first in 0 until result.height step rows) {
                packed.clear()
                for (y in first until minOf(result.height, first + rows)) {
                    val start = base + y * stride
                    bytes.limit(start + rowBytes)
                    bytes.position(start)
                    packed.put(bytes)
                }
                packed.rewind()
                strip.copyPixelsFromBuffer(packed)
                // The canvas clips unused rows of the final strip.
                canvas.drawBitmap(strip, 0f, first.toFloat(), null)
            }
        } finally {
            strip.recycle()
        }
    }
}
