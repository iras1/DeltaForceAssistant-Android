// Isolated host-only stand-ins for the Android capture worker.
package android.os

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

object SystemClock {
    @Volatile var now = 1_000L
    @JvmStatic fun elapsedRealtime() = now
}

class Looper(name: String, prepared: () -> Unit) {
    companion object {
        private val local = ThreadLocal<Looper>()
        @JvmStatic fun myLooper(): Looper? = local.get()
    }
    val queue = ScheduledThreadPoolExecutor(1) { task ->
        Thread({
            local.set(this)
            prepared()
            task.run()
        }, name).apply { isDaemon = true }
    }.apply { setExecuteExistingDelayedTasksAfterShutdownPolicy(false) }
    fun quitSafely() { queue.shutdown() }
}

open class HandlerThread(name: String) {
    val looper = Looper(name) { onLooperPrepared() }
    open fun onLooperPrepared() {}
    fun start() { looper.queue.prestartCoreThread() }
}

class Handler(val looper: Looper) {
    private val scheduled = ConcurrentHashMap<Runnable, ScheduledFuture<*>>()
    fun post(task: Runnable): Boolean = try {
        looper.queue.execute(task)
        true
    } catch (_: RejectedExecutionException) { false }
    fun postDelayed(task: Runnable, ms: Long): Boolean {
        scheduled[task] = looper.queue.schedule(task, ms, TimeUnit.MILLISECONDS)
        return true
    }
    fun removeCallbacks(task: Runnable) { scheduled.remove(task)?.cancel(false) }
}

object Build { object VERSION { @JvmField var SDK_INT = 33 } }
