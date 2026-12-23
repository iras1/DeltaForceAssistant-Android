// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/VirtualDisplayManager.kt
// Use the existing Surface and shell context. Keep per-service ownership, identity checks and display-only rollback.
package com.aliothmoon.maafw.remote.internal

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.view.Surface
import android.content.Context
import android.view.Display
import android.util.Log
import com.aliothmoon.maafw.constant.DefaultDisplayConfig
import com.aliothmoon.maafw.constant.DefaultDisplayConfig.VD_NAME
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference


class VirtualDisplayManager {
    companion object {
        private const val TAG = "MaaVirtualDisplay"

        private const val STATE_IDLE = 0
        private const val STATE_CAPTURING = 1

        private const val VIRTUAL_DISPLAY_FLAG_PUBLIC: Int = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
        private const val VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY: Int =
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        private const val VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH: Int = 1 shl 6
        private const val VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT: Int = 1 shl 7
        private const val VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL: Int = 1 shl 8
        private const val VIRTUAL_DISPLAY_FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS: Int = 1 shl 9
        private const val VIRTUAL_DISPLAY_FLAG_TRUSTED: Int = 1 shl 10
        private const val VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP: Int = 1 shl 11
        private const val VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED: Int = 1 shl 12
        private const val VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED: Int = 1 shl 13
        private const val VIRTUAL_DISPLAY_FLAG_OWN_FOCUS: Int = 1 shl 14
        private const val VIRTUAL_DISPLAY_FLAG_DEVICE_DISPLAY_GROUP: Int = 1 shl 15
        private const val VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED: Int = 1 shl 16

        private const val VD_SYSTEM_DECORATIONS = false
        private const val VD_DESTROY_CONTENT = true

        const val DISPLAY_NONE = -1
        const val FLAG_TIER_NONE = -1

    }

    data class DisplayConfig(
        val width: Int = DefaultDisplayConfig.WIDTH,
        val height: Int = DefaultDisplayConfig.HEIGHT,
        val dpi: Int = DefaultDisplayConfig.DPI
    )

    private val state = AtomicInteger(STATE_IDLE)
    private val config = AtomicReference(DisplayConfig())
    private val displayId = AtomicInteger(DISPLAY_NONE)
    private val flagTier = AtomicInteger(FLAG_TIER_NONE)
    private val virtualDisplay = AtomicReference<VirtualDisplay?>()

    private val power = PowerController()
    var groupId: Int = -1
        private set
    var requested: Int = 0
        private set
    private val windows = DisplayWindows()
    private var shellContext: Context? = null
    private var epoch = 0L
    private var pulse = false

    // The Java caller owns the paired EGL surface. Never close a caller-owned surface here.
    fun start(shell: Context, surface: Surface): VirtualDisplay = synchronized(DisplayLifecycle.lock) {
        check(state.compareAndSet(STATE_IDLE, STATE_CAPTURING)) { "控制服务已有正在运行的虚拟屏" }
        try {
            val cfg = config.get()
            val dm = checkNotNull(shell.getSystemService(DisplayManager::class.java))
            val tiers = tiersFor(Build.VERSION.SDK_INT)
            val (tier, vd) = createWithFallback(tiers) { flags ->
                createDisplay(dm, cfg, surface, flags)
            }
            virtualDisplay.set(vd)
            val screen = vd.display
            check(screen != null && screen.isValid && screen.displayId > 0) { "系统未返回有效的虚拟屏" }
            val vdId = screen.displayId
            displayId.set(vdId)
            flagTier.set(tier)
            requested = tiers[tier]
            groupId = windows.group(vdId)
            windows.configure(dm, screen, cfg)
            shellContext = shell
            epoch++
            // Keep launch alive until the client publishes the actual runner/preview state.
            syncUserActivityKeepAlive(task = true, preview = false)
            Log.i(TAG, "id=$vdId group=$groupId tier=$tier flags=" + describeDisplayFlags(screen.flags))
            vd
        } catch (failure: Throwable) {
            releaseResources()
            throw failure
        }
    }

    fun stop(): Unit = synchronized(DisplayLifecycle.lock) {
        if (state.compareAndSet(STATE_CAPTURING, STATE_IDLE)) releaseResources()
    }

    fun getDisplayId(): Int = displayId.get()
    fun getFlagTier(): Int = flagTier.get()

    // An old Activity / preview event cannot switch power on a newly allocated display.
    fun updateUse(expected: Long, task: Boolean, preview: Boolean): Long = synchronized(DisplayLifecycle.lock) {
        if (virtualDisplay.get() == null) return 0L
        if (expected == epoch) syncUserActivityKeepAlive(task, preview)
        epoch
    }

    fun holdHostWhileInteractive(expected: Long, untilElapsed: Long) = synchronized(DisplayLifecycle.lock) {
        if (expected == epoch && expected > 0 && pulse && virtualDisplay.get() != null)
            power.updateHostDeadline(untilElapsed)
    }

    // Adapted from MaaFwApp remote/RemoteServiceImpl.kt. Only address an independent display group.
    private fun syncUserActivityKeepAlive(task: Boolean, preview: Boolean) {
        val screen = virtualDisplay.get()?.display ?: return
        val context = shellContext ?: return
        val next = PowerController.targetKeepAliveDisplay(screen.displayId, groupId, task, preview) != null
        if (!task) power.updateHostDeadline(0L)
        if (pulse == next) return
        pulse = next
        if (next) power.start(context, screen, groupId) else power.stopUserActivityKeepAlive()
        Log.i(TAG, "id=" + screen.displayId + " heartbeat=$next task=$task preview=$preview")
    }

    private fun releaseResources() {
        pulse = false
        shellContext = null
        power.stopUserActivityKeepAlive()
        val vd = virtualDisplay.getAndSet(null)
        displayId.set(DISPLAY_NONE)
        flagTier.set(FLAG_TIER_NONE)
        groupId = -1
        requested = 0
        state.set(STATE_IDLE)
        runCatching { vd?.release() }.onFailure { Log.w(TAG, "release failed", it) }
    }

    private fun createDisplay(
        dm: DisplayManager, cfg: DisplayConfig, surface: Surface, flags: Int
    ): VirtualDisplay {
        val hz = if (Build.VERSION.SDK_INT >= 34 && flags and VIRTUAL_DISPLAY_FLAG_TRUSTED != 0)
            runCatching { dm.getDisplay(Display.DEFAULT_DISPLAY)?.mode?.refreshRate }.getOrNull()
        else null
        return withRefreshFallback(hz) { rate ->
            if (rate != null) {
                val config = android.hardware.display.VirtualDisplayConfig.Builder(VD_NAME, cfg.width, cfg.height, cfg.dpi)
                    .setSurface(surface).setFlags(flags).setRequestedRefreshRate(rate).build()
                dm.createVirtualDisplay(config)
            } else dm.createVirtualDisplay(VD_NAME, cfg.width, cfg.height, cfg.dpi, surface, flags)
        }
    }

    // Retry a rejected refresh request once, never retry a null result or an arbitrary failure.
    internal fun <T : Any> withRefreshFallback(hz: Float?, create: (Float?) -> T?): T {
        if (hz != null && hz.isFinite() && hz > 0f) {
            try {
                return checkNotNull(create(hz)) { "系统拒绝创建虚拟屏" }
            } catch (_: IllegalArgumentException) {
                Log.i(TAG, "retry without requested refresh rate")
            } catch (_: NoSuchMethodError) {
                Log.i(TAG, "requested refresh rate unavailable")
            }
        }
        return checkNotNull(create(null)) { "系统拒绝创建虚拟屏" }
    }

    internal fun tiersFor(sdk: Int) = flagTiers(sdk).map { tier -> tier.fold(baseFlags(), Int::or) }

    /** Display 的隐藏位，13～17 未变 */
    internal fun describeDisplayFlags(flags: Int): String = listOf(
        1 shl 7 to "TRUSTED",
        1 shl 8 to "OWN_DISPLAY_GROUP",
        1 shl 9 to "ALWAYS_UNLOCKED",
        1 shl 10 to "TOUCH_FEEDBACK_DISABLED",
        1 shl 11 to "OWN_FOCUS",
        1 shl 12 to "STEAL_TOP_FOCUS_DISABLED",
    ).filter { (bit, _) -> flags and bit != 0 }
        .joinToString(prefix = "[", postfix = "]") { it.second }

    private fun packageMismatch(error: Throwable): Boolean {
        var cause: Throwable? = error
        repeat(5) {
            val here = cause ?: return false
            if (here is SecurityException && here.message?.contains("packageName must match the calling uid") == true) return true
            cause = here.cause
        }
        return false
    }

    /** 不加 PRESENTATION：会被别的应用当成投屏目标 */
    private fun baseFlags(): Int {
        var flags = (VIRTUAL_DISPLAY_FLAG_PUBLIC
                or VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                or VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH)

        if (VD_DESTROY_CONTENT) {
            flags = flags or VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL
        }
        if (VD_SYSTEM_DECORATIONS) {
            flags = flags or VIRTUAL_DISPLAY_FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS
        }
        return flags
    }

    /**
     * 只在 SecurityException 时降档。末档给 Shell 缺 ADD_TRUSTED_DISPLAY 的 15 QPR2（MuMu 15、redroid 15）：
     * 留在 group 0，熄屏锁屏随主屏停，注入会抢主屏焦点
     */
    internal fun flagTiers(sdkInt: Int): Array<IntArray> = when {
        sdkInt >= 34 -> arrayOf(
            intArrayOf(
                VIRTUAL_DISPLAY_FLAG_TRUSTED,
                VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP,
                VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED,
                VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED,
                VIRTUAL_DISPLAY_FLAG_OWN_FOCUS,
                VIRTUAL_DISPLAY_FLAG_DEVICE_DISPLAY_GROUP,
                VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED,
            ),
            intArrayOf(VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED),
        )

        sdkInt >= 33 -> arrayOf(
            intArrayOf(
                VIRTUAL_DISPLAY_FLAG_TRUSTED,
                VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP,
                VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED,
                VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED,
            ),
            intArrayOf(VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED),
        )

        else -> arrayOf(intArrayOf())
    }

    internal fun <T> createWithFallback(tiers: List<Int>, create: (flags: Int) -> T): Pair<Int, T> {
        for ((index, flags) in tiers.withIndex()) {
            try {
                return index to create(flags)
            } catch (e: SecurityException) {
                if (index == tiers.lastIndex || packageMismatch(e)) throw e
                Log.w(TAG, "createVirtualDisplay rejected at tier $index, flags=$flags")
            }
        }
        throw IllegalArgumentException("no flag tier")
    }
}
