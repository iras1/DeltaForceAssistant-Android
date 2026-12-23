// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/privileged/ProcessServiceConnectorBackend.kt
// Bind through the authenticated owner provider. One backend per attempt, no global process reaping, logs or permission edits.
package com.aliothmoon.maafw.privileged

import android.os.IBinder
import com.aliothmoon.maafw.domain.RemoteBackend
import com.aliothmoon.maafw.root.BootstrapOwner
import com.aliothmoon.maafw.root.RootServiceBootstrapRegistry
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BooleanSupplier

/** A single registry record owns both phases of the provider handshake. */
class ProcessServiceConnectorBackend @JvmOverloads constructor(
    override val backend: RemoteBackend,
    private val token: String,
    private val spawnTimeoutMs: Long,
    private val owner: BootstrapOwner? = null
) : RemoteServiceConnectorBackend {
    override val worstCaseConnectMs get() = spawnTimeoutMs
    private val registry = RootServiceBootstrapRegistry
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @Volatile private var handle: SpawnHandle? = null
    @Volatile private var closed = false
    private var started = false
    private var invitation: CompletableDeferred<IBinder>? = null
    private val disconnected = AtomicBoolean()
    private var monitor: Job? = null
    private var linked: IBinder? = null
    private var death: IBinder.DeathRecipient? = null

    @Synchronized
    override fun connect(callbacks: RemoteServiceConnectorBackend.Callbacks) {
        check(!closed && !started) { "Connector already used" }
        started = true
        val deferred = registry.register(token, owner)
        invitation = deferred
        val launchHandle = if (backend == RemoteBackend.ROOT) null else object : SpawnHandle {
            override fun isAlive() = handle?.isAlive() ?: true
            override fun exitCode() = handle?.exitCode()
        }
        scope.launch {
            try {
                val binder = awaitBinder(deferred, launchHandle)
                onBinderArrived(binder, callbacks)
            } catch (ex: Throwable) {
                if (!closed) callbacks.onError(backend, ex)
            } finally {
                registry.unregister(token, deferred)
            }
        }
    }

    @Synchronized
    fun observe(child: SpawnHandle) {
        if (!closed) handle = child
    }

    @Synchronized
    fun attach(binder: IBinder): Boolean {
        val expected = invitation ?: return false
        return !closed && registry.attach(token, expected, binder)
    }

    /** The app-side access probe runs at most once at a time, for this connection only. */
    @Synchronized
    fun watchAccess(intervalMs: Long, granted: BooleanSupplier, denied: Runnable) {
        require(intervalMs > 0)
        if (closed || linked == null || monitor != null) return
        monitor = scope.launch {
            while (isActive && !disconnected.get()) {
                delay(intervalMs)
                if (closed || disconnected.get()) break
                if (!runCatching { granted.asBoolean }.getOrDefault(false)) {
                    if (isActive && !closed && !disconnected.get()) denied.run()
                    break
                }
            }
        }
    }

    @Synchronized
    override fun disconnect(currentBinder: IBinder?) {
        if (closed) return
        closed = true
        invitation?.let { registry.unregister(token, it) }
        invitation = null
        scope.cancel()
        monitor = null
        val current = linked
        val recipient = death
        linked = null
        death = null
        handle = null
        if (current != null && recipient != null) runCatching { current.unlinkToDeath(recipient, 0) }
    }

    private fun onBinderArrived(binder: IBinder, callbacks: RemoteServiceConnectorBackend.Callbacks) {
        val recipient = IBinder.DeathRecipient {
            if (!closed && disconnected.compareAndSet(false, true)) callbacks.onDisconnected(backend)
        }
        // A late/blocked registration cannot hold the owner loop in disconnect().
        if (closed) return
        binder.linkToDeath(recipient, 0)
        val accepted = synchronized(this) {
            if (closed || disconnected.get()) false else {
                linked = binder
                death = recipient
                true
            }
        }
        if (!accepted) {
            runCatching { binder.unlinkToDeath(recipient, 0) }
        } else if (!closed && !disconnected.get()) {
            callbacks.onConnected(backend, binder)
        }
    }

    private suspend fun awaitBinder(deferred: CompletableDeferred<IBinder>, handle: SpawnHandle?): IBinder {
        // The optional remote alive() probe can itself hang in Binder. Do not join it on
        // successful attachment or timeout. Its result is scoped to this invitation only.
        val watcher = if (handle == null) null else scope.launch {
            while (isActive && !deferred.isCompleted) {
                val alive = runCatching { handle.isAlive() }.getOrDefault(true)
                if (!alive && isActive && !deferred.isCompleted) {
                    val code = runCatching { handle.exitCode() }.getOrNull()
                    if (isActive) deferred.completeExceptionally(ProcessExitedException(code))
                    return@launch
                }
                delay(ALIVE_POLL_INTERVAL_MS)
            }
        }
        try {
            return withTimeout(spawnTimeoutMs) { deferred.await() }
        } finally {
            watcher?.cancel()
        }
    }

    private companion object { const val ALIVE_POLL_INTERVAL_MS = 400L }
}
