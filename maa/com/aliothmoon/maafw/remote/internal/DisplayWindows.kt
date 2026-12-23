// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/third/wrappers/WindowManager.java
// Also third/wrappers/DisplayManager.java. Keep the per-display branches only; no physical display override.
package com.aliothmoon.maafw.remote.internal

import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.Surface

internal class DisplayWindows {
    fun group(displayId: Int): Int = runCatching {
        val api = Class.forName("android.hardware.display.DisplayManagerGlobal")
        val manager = api.getMethod("getInstance").invoke(null)
        val info = api.getMethod("getDisplayInfo", Int::class.javaPrimitiveType).invoke(manager, displayId)
        if (info == null) -1 else info.javaClass.getDeclaredField("displayGroupId").getInt(info)
    }.getOrDefault(-1)

    fun configure(dm: DisplayManager, screen: Display, cfg: VirtualDisplayManager.DisplayConfig) {
        val id = screen.displayId
        if (id <= 0) return
        val wm = runCatching {
            Class.forName("android.view.WindowManagerGlobal").getMethod("getWindowManagerService").invoke(null)
        }.getOrNull() ?: return
        val api = runCatching { Class.forName("android.view.IWindowManager") }.getOrNull() ?: return
        val int = Integer.TYPE
        if (Build.VERSION.SDK_INT >= 31) runCatching {
            api.getMethod("setDisplayImePolicy", int, int).invoke(wm, id, 2)
        }.onFailure { Log.i("MaaWindows", "IME policy unavailable") }

        if (runCatching { screen.rotation }.getOrDefault(0) == Surface.ROTATION_0) return
        val physical = runCatching { dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation }.getOrNull()
        runCatching {
            try {
                api.getMethod("freezeDisplayRotation", int, int, String::class.java)
                    .invoke(wm, id, Surface.ROTATION_0, "MaaDelta#freezeRotation")
            } catch (_: NoSuchMethodException) {
                api.getMethod("freezeDisplayRotation", int, int).invoke(wm, id, Surface.ROTATION_0)
            }
        }.onFailure { Log.i("MaaWindows", "secondary rotation unavailable") }
        if (physical == Surface.ROTATION_0) runCatching {
            if (screen.isValid && screen.rotation != Surface.ROTATION_0) {
                api.getMethod("setForcedDisplaySize", int, int, int).invoke(wm, id, cfg.width, cfg.height)
            }
        }.onFailure { Log.i("MaaWindows", "secondary size unavailable") }
    }
}
