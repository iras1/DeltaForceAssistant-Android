// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/domain/UnlockGesture.kt
// Keep only the in-memory gesture model. Delta retains its binary format and local storage.
package com.aliothmoon.maafw.domain

data class UnlockGesture(
    val version: Int = VERSION,
    val screenWidth: Int,
    val screenHeight: Int,
    val rotation: Int,
    val steps: List<UnlockStep>,
) {
    companion object { const val VERSION = 1 }
}

data class GesturePoint(
    val x: Int,
    val y: Int,
    /** 相对本步骤起点的毫秒偏移 */
    val tMs: Int,
)

sealed interface UnlockStep {

    /** 与上一步之间的间隔，首步恒为 0 */
    val delayBeforeMs: Int

    data class Tap(
        val x: Int,
        val y: Int,
        override val delayBeforeMs: Int = 0,
    ) : UnlockStep

    data class LongPress(
        val x: Int,
        val y: Int,
        val holdMs: Int,
        override val delayBeforeMs: Int = 0,
    ) : UnlockStep

    data class Swipe(
        val points: List<GesturePoint>,
        override val delayBeforeMs: Int = 0,
    ) : UnlockStep
}
