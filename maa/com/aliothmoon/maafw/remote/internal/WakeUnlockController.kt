// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/WakeUnlockController.kt
// Share directional power requests and cancellable observations. Host-owned input, no power toggle.
// Settling after a cold wake and the single repeated dismissal follow main @ 41c6c014.
package com.aliothmoon.maafw.remote.internal

import com.aliothmoon.maafw.remote.internal.ScreenPowerAttempts.SleepAction
import com.aliothmoon.maafw.remote.internal.ScreenPowerAttempts.WakeAction
import java.util.function.BooleanSupplier
import com.aliothmoon.maafw.constant.WakeUnlockResult as Result

/**
 * Power transitions only. Android services, profile selection and stored secrets remain
 * in the host. The calling round can choose to distinguish command acceptance from observation.
 * Use the existing single-direction transport and never send POWER (a state toggle).
 */
object WakeUnlockController {
    enum class State { REACHED, REQUESTED, UNKNOWN, CANCELLED }

    // Explicit user commands and the timer can request a transition. No periodic wake loop.
    @JvmStatic
    fun request(
        wake: Boolean, interactive: BooleanSupplier, cancelled: BooleanSupplier,
        send: BooleanSupplier, settleMs: Long
    ): State {
        fun stopped() = Thread.currentThread().isInterrupted || cancelled.asBoolean
        fun done() = runCatching { interactive.asBoolean }.getOrNull() == wake
        if (stopped()) return State.CANCELLED
        var accepted = false
        fun submit() {
            if (!stopped() && !done()) accepted = send.asBoolean
        }
        fun observe(): Boolean = pollUntil(settleMs.coerceIn(0L, 3000L)) { stopped() || done() }
        val reached = try {
            if (wake) ScreenPowerAttempts.run(
                actions = ScreenPowerAttempts.wakeActions.filter { it == WakeAction.KEY_WAKEUP },
                alreadyDone = { done() },
                perform = { submit() },
                pollAfter = { observe() }
            ) else ScreenPowerAttempts.run(
                actions = ScreenPowerAttempts.sleepActions.filter { it == SleepAction.KEY_SLEEP },
                alreadyDone = { done() },
                perform = { submit() },
                pollAfter = { observe() }
            )
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return State.CANCELLED
        }
        return when {
            stopped() -> State.CANCELLED
            reached -> State.REACHED
            accepted -> State.REQUESTED
            else -> State.UNKNOWN
        }
    }

    @JvmStatic
    @Throws(InterruptedException::class)
    fun awaitReady(timeoutMs: Long, cancelled: BooleanSupplier, ready: BooleanSupplier): Boolean {
        fun stopped() = Thread.currentThread().isInterrupted || cancelled.asBoolean
        return pollUntil(timeoutMs) { stopped() || ready.asBoolean } && !stopped()
    }

    // Port of testUnlockTraced, lockAndSleep, doUnlock and doUnlockWithGesture.
    // Android calls live behind this interface so no credential crosses into tracing.
    interface Host {
        fun cancelled(): Boolean
        fun lockNow(): Boolean
        fun keyguard(): Boolean
        fun secure(): Boolean
        fun ready(): Boolean
        fun sleepDisplay()
        fun wakeDisplay(): Boolean
        fun dismiss(): Boolean

        /** True once after the system has cancelled or refused the last dismissal. */
        fun dismissInterrupted(): Boolean
        fun pause(ms: Long)
        fun now(): Long
        fun waitFor(ms: Long, condition: BooleanSupplier): Boolean
        fun sendDigit(digit: Int): Boolean
        fun confirm()
        fun replay(data: ByteArray): Int
    }

    private const val KEYGUARD_GONE_TIMEOUT_MS = 5_000L
    private const val LOCK_SETTLE_MS = 500L
    private const val POST_WAKE_DISMISS_DELAY_MS = 300L
    private const val REDISMISS_DELAY_MS = 300L
    private const val REDISMISS_SETTLE_MS = 1_200L
    private const val BOUNCER_SETTLE_MAX_MS = 5_000L
    private const val DIGIT_GAP_MS = 50L
    private const val PIN_INJECT_BUDGET_MS = 1_000L

    // The alarm or an earlier call has often lit the screen already, so every attempt
    // allows for a display that has only just come on.
    @JvmStatic fun bouncerSettleMs(wakeCostMs: Long): Long =
        (2000L + 2L * wakeCostMs.coerceIn(0L, 5000L)).coerceAtMost(BOUNCER_SETTLE_MAX_MS)

    @JvmStatic fun gestureSettleMs(wakeCostMs: Long): Long =
        (2400L + 2L * wakeCostMs.coerceIn(0L, 5000L)).coerceAtMost(3000L)

    @JvmStatic fun lockAndSleep(h: Host): Int {
        if (h.cancelled()) return Result.RECORD_CANCELLED
        val requested = h.lockNow()
        if (h.cancelled()) return Result.RECORD_CANCELLED
        // ROMs without lockNow retain the previous one-way sleep request as fallback.
        if (!requested) h.sleepDisplay()
        val locked = h.waitFor(KEYGUARD_GONE_TIMEOUT_MS, h::keyguard)
        if (h.cancelled()) return Result.RECORD_CANCELLED
        if (!locked) return when {
            !h.secure() && requested -> Result.NO_KEYGUARD
            !requested -> Result.UNSUPPORTED
            else -> Result.LOCK_FAILED
        }
        if (requested) h.sleepDisplay()
        return if (h.cancelled()) Result.RECORD_CANCELLED else Result.OK
    }

    @JvmStatic fun testUnlock(h: Host, delay: Long, pin: ByteArray?, gesture: ByteArray?): Int {
        val code = lockAndSleep(h)
        if (code != Result.OK) {
            if (!h.cancelled()) h.wakeDisplay()
            return code
        }
        h.pause(if (delay == 15000L) delay else LOCK_SETTLE_MS)
        return unlock(h, pin, gesture)
    }

    @JvmStatic fun unlock(h: Host, pin: ByteArray?, gesture: ByteArray?): Int {
        if (h.cancelled()) return Result.RECORD_CANCELLED
        val start = h.now()
        if (!h.wakeDisplay()) return Result.WAKE_FAILED
        val wakeCost = h.now() - start
        if (h.cancelled()) return Result.RECORD_CANCELLED
        if (!h.keyguard()) return verify(h)
        if (gesture != null) {
            // The recording starts on the first lock screen, before dismissal.
            if (gesture.isEmpty()) return Result.GESTURE_EMPTY
            h.pause(gestureSettleMs(wakeCost))
            if (h.cancelled() || !h.keyguard()) return verify(h)
            val code = h.replay(gesture)
            if (code != Result.OK) return code
            return verify(h)
        }
        val secure = h.secure()
        h.pause(POST_WAKE_DISMISS_DELAY_MS)
        if (h.cancelled() || !h.keyguard()) return verify(h)
        if (!h.dismiss()) return Result.UNSUPPORTED
        if (!secure) return verify(h)
        if (pin == null || pin.size !in 4..16 || pin.any { it.toInt() !in 0..9 })
            return Result.CREDENTIAL_REQUIRED
        awaitBouncer(h, bouncerSettleMs(wakeCost))
        val injectStart = h.now()
        for (digit in pin) {
            if (h.cancelled() || !h.keyguard() || !h.sendDigit(digit.toInt())) return verify(h)
            h.pause(DIGIT_GAP_MS)
        }
        if (!h.cancelled() && h.keyguard()) h.confirm()
        val pad = PIN_INJECT_BUDGET_MS - (h.now() - injectStart)
        if (pad > 0 && !h.cancelled()) h.pause(pad)
        return verify(h)
    }

    /** Wait for the password page. Repeat only the dismissal, and only once. Never the input. */
    private fun awaitBouncer(h: Host, settleMs: Long) {
        val limit = h.now() + BOUNCER_SETTLE_MAX_MS
        var until = h.now() + settleMs
        var repeated = false
        while (!h.cancelled() && h.keyguard() && h.now() < until) {
            if (!repeated && h.dismissInterrupted()) {
                repeated = true
                h.pause(REDISMISS_DELAY_MS)
                if (h.cancelled() || !h.keyguard()) return
                if (h.dismiss()) until = (h.now() + REDISMISS_SETTLE_MS).coerceAtMost(limit)
            }
            h.pause(100L)
        }
    }

    private fun verify(h: Host): Int {
        val gone = !h.cancelled() && h.waitFor(KEYGUARD_GONE_TIMEOUT_MS, h::ready)
        return when {
            h.cancelled() -> Result.RECORD_CANCELLED
            gone -> Result.OK
            else -> Result.CREDENTIAL_REJECTED
        }
    }
}
