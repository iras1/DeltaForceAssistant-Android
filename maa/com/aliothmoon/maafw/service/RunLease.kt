// Local Delta Assistant owner state, 2026-12-21 (AGPL-3.0). Split task ownership from CPU demand.
package com.aliothmoon.maafw.service

/** Process local. All calls run on Android's main looper. Delayed intents carry no authority to start work. */
internal class RunLease {
    private var serial = 0L
    var current = 0L
        private set
    var test = false
        private set
    var cpuTimeout = 0L
        private set
    val busy get() = current != 0L

    fun begin(owner: Long, testing: Boolean): Long {
        if (busy && !test && testing) return 0L
        if (busy && owner == current && !test && !testing) return current
        current = ++serial
        test = testing
        cpuTimeout = CPU_MS
        return current
    }

    fun power(owner: Long, timeoutMs: Long, refresh: Boolean): Boolean {
        if (!busy || owner != current || test || !refresh && (cpuTimeout > 0L) == (timeoutMs > 0L)) return false
        cpuTimeout = timeoutMs
        return true
    }

    fun end(owner: Long, expiry: Boolean = false): Boolean {
        if (!busy || current != owner || expiry && !test) return false
        current = 0L
        test = false
        cpuTimeout = 0L
        return true
    }

    companion object {
        const val CPU_MS = 180_000L
    }
}
