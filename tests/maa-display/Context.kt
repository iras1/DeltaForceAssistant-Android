package android.content

import android.hardware.display.DisplayManager

class Context {
    val dm = DisplayManager()
    fun <T : Any> getSystemService(type: Class<T>): T = checkNotNull(type.cast(dm))
}
