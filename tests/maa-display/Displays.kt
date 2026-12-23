package android.hardware.display

import android.view.Display
import android.view.Surface

class DisplayManagerGlobal {
    class Info {
        @JvmField @Volatile var logicalWidth = 6
        @JvmField @Volatile var logicalHeight = 4
        @JvmField val displayGroupId = -1
        @JvmField val layerStack = 9
    }
    companion object {
        val info = Info()
        var available = true
        @JvmStatic fun getInstance() = DisplayManagerGlobal()
    }
    fun getDisplayInfo(id: Int): Info? = if (available) info else null
}

class VirtualDisplay(val display: Display, private val target: Surface) {
    var releases = 0
    var surfaceValidOnRelease = false
    var failRelease = false
    fun release() {
        releases++
        surfaceValidOnRelease = target.isValid
        check(!failRelease)
    }
}

class DisplayManager {
    companion object {
        var failMirror = false
        val mirrors = mutableListOf<VirtualDisplay>()
        @JvmStatic fun createVirtualDisplay(name: String, w: Int, h: Int, id: Int, target: Surface): VirtualDisplay {
            check(id == 0 && w > 0 && h > 0)
            if (failMirror) throw UnsupportedOperationException("mirror API unavailable")
            return VirtualDisplay(Display(5), target).also { mirrors.add(it) }
        }
    }
    var rejectTrusted = false
    var rejectAll = false
    var invalid = false
    val targets = mutableListOf<VirtualDisplay>()
    val requests = mutableListOf<Int>()
    fun getDisplay(id: Int) = Display(id)
    fun createVirtualDisplay(name: String, w: Int, h: Int, dpi: Int, target: Surface, flags: Int): VirtualDisplay {
        requests.add(flags)
        check(name == "MaaFwVirtualDisplay" && w == 1280 && h == 720 && dpi == 240)
        if (rejectAll || (rejectTrusted && flags and 1024 != 0)) throw SecurityException("tier denied")
        return VirtualDisplay(Display(7).also { it.isValid = !invalid }, target).also { targets.add(it) }
    }
}
