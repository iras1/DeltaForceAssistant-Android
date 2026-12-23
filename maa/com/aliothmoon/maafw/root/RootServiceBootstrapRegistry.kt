// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/root/RootServiceBootstrapRegistry.kt
// Use one pending record for the one-use owner claim and subsequent authenticated service attachment.
package com.aliothmoon.maafw.root

import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

fun interface BootstrapOwner {
    /** The issuer checks the exact expected worker identity and accepts a single PID. */
    fun claim(uid: Int, pid: Int, token: String): IBinder?
}

interface BootstrapRegistry {
    fun register(token: String): CompletableDeferred<IBinder>
    fun unregister(token: String, expected: CompletableDeferred<IBinder>)
}

object RootServiceBootstrapRegistry : BootstrapRegistry {
    private class Pending(val owner: BootstrapOwner?) {
        val binder = CompletableDeferred<IBinder>()
        var claimed = false
    }

    private val pendingBinders = ConcurrentHashMap<String, Pending>()

    override fun register(token: String): CompletableDeferred<IBinder> = register(token, null)

    fun register(token: String, owner: BootstrapOwner?): CompletableDeferred<IBinder> {
        val next = Pending(owner)
        check(pendingBinders.putIfAbsent(token, next) == null) { "Duplicate bootstrap" }
        return next.binder
    }

    @JvmStatic
    fun claim(token: String, uid: Int, pid: Int): IBinder? {
        val entry = pendingBinders[token] ?: return null
        synchronized(entry) {
            if (entry.claimed || pendingBinders[token] !== entry || !entry.binder.isActive) return null
            // Only local comparisons, no Binder IPC while holding this lock.
            val owner = entry.owner?.claim(uid, pid, token) ?: return null
            entry.claimed = true
            return owner
        }
    }

    override fun unregister(token: String, expected: CompletableDeferred<IBinder>) {
        val entry = pendingBinders[token] ?: return
        synchronized(entry) {
            if (entry.binder === expected && pendingBinders.remove(token, entry)) expected.cancel()
        }
    }

    fun attach(token: String, binder: IBinder): Boolean {
        val entry = pendingBinders[token] ?: return false
        // This form is only for connectors without a provider handshake.
        return entry.owner == null && attach(token, entry.binder, binder)
    }

    fun attach(token: String, expected: CompletableDeferred<IBinder>, binder: IBinder): Boolean {
        val entry = pendingBinders[token] ?: return false
        synchronized(entry) {
            if (entry.binder !== expected || (entry.owner != null && !entry.claimed)) return false
            return pendingBinders.remove(token, entry) && expected.complete(binder)
        }
    }
}
