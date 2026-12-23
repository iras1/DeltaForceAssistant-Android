package checks

import android.os.IBinder
import com.aliothmoon.maafw.bridge.TouchPointerSequence as Touch
import com.aliothmoon.maafw.domain.RemoteBackend
import com.aliothmoon.maafw.privileged.*
import com.aliothmoon.maafw.remote.internal.PowerController
import com.aliothmoon.maafw.remote.internal.VirtualDisplayManager
import com.aliothmoon.maafw.root.RootServiceBootstrapRegistry as Registry
import com.aliothmoon.maafw.service.RunLease
import kotlinx.coroutines.TimeoutCancellationException
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private class Endpoint {
    @Volatile var listener: IBinder.DeathRecipient? = null
    val binder: IBinder = Proxy.newProxyInstance(IBinder::class.java.classLoader, arrayOf(IBinder::class.java)) { target, method, args ->
        when (method.name) {
            "linkToDeath" -> { listener = args!![0] as IBinder.DeathRecipient; null }
            "unlinkToDeath" -> { check(listener === args!![0]); listener = null; true }
            "isBinderAlive", "pingBinder" -> true
            "hashCode" -> System.identityHashCode(target)
            "equals" -> target === args!![0]
            "toString" -> "test endpoint"
            else -> error("Unexpected method " + method.name)
        }
    } as IBinder
}

private class Events(val expected: RemoteBackend) : RemoteServiceConnectorBackend.Callbacks {
    private val result = LinkedBlockingQueue<Any>()
    override fun onConnected(backend: RemoteBackend, binder: IBinder) { check(backend == expected); result.add(binder) }
    override fun onDisconnected(backend: RemoteBackend) { check(backend == expected); result.add("dead") }
    override fun onError(backend: RemoteBackend, throwable: Throwable) { check(backend == expected); result.add(throwable) }
    fun next(): Any = result.poll(2400L, TimeUnit.MILLISECONDS) ?: error("No callback")
    fun none() = check(result.poll(90L, TimeUnit.MILLISECONDS) == null)
}

private fun testConnector() {
    val sh = RemoteBackend.SHIZUKU
    val root = RemoteBackend.ROOT
    fun link(token: String, kind: RemoteBackend = sh, limit: Long = 1200) =
        ProcessServiceConnectorBackend(kind, token, limit)
    val a = Endpoint()
    val b = Endpoint()
    val left = link("left")
    val right = link("right", root)
    val first = Events(sh)
    val second = Events(root)
    left.connect(first)
    right.connect(second)
    check(runCatching { left.connect(first) }.isFailure)
    check(!Registry.attach("not-issued", b.binder))
    check(right.attach(b.binder))
    check(left.attach(a.binder))
    check(!left.attach(b.binder))
    check(first.next() === a.binder && second.next() === b.binder)
    val death = checkNotNull(a.listener)
    death.binderDied()
    death.binderDied()
    check(first.next() == "dead")
    left.disconnect(a.binder)
    left.disconnect(null)
    val late = checkNotNull(b.listener)
    right.disconnect(b.binder)
    late.binderDied()
    check(b.listener == null && a.listener == null)
    first.none()
    second.none()

    val duplicate = Registry.register("reused")
    check(runCatching { Registry.register("reused") }.isFailure)
    check(Registry.attach("reused", b.binder))
    val fresh = Registry.register("reused")
    Registry.unregister("reused", duplicate)
    check(Registry.attach("reused", a.binder) && fresh.isCompleted)

    val cancelled = link("cancel")
    cancelled.connect(first)
    cancelled.disconnect(null)
    check(!cancelled.attach(a.binder))
    first.none()

    val timeout = link("timer", root, 100)
    timeout.connect(second)
    check(second.next() is TimeoutCancellationException)
    timeout.disconnect(null)
    check(!timeout.attach(b.binder))
    val exited = link("exited")
    exited.observe(object : SpawnHandle {
        override fun isAlive() = false
        override fun exitCode() = 37
    })
    exited.connect(first)
    check((first.next() as ProcessExitedException).exitCode == 37)
    exited.disconnect(null)

    // A blocked liveness RPC must not hold a good callback hostage, nor suspend its timer.
    for (attach in listOf(true, false)) {
        val ready = CountDownLatch(1)
        val stop = CountDownLatch(1)
        val hanging = link("blocked$" + attach, sh, if (attach) 1400 else 230)
        hanging.observe(object : SpawnHandle {
            override fun isAlive(): Boolean { ready.countDown(); stop.await(4, TimeUnit.SECONDS); return false }
            override fun exitCode() = 1
        })
        try {
            hanging.connect(first)
            check(ready.await(1, TimeUnit.SECONDS))
            if (attach) {
                check(hanging.attach(a.binder))
                check(first.next() === a.binder)
            } else check(first.next() is TimeoutCancellationException)
        } finally {
            hanging.disconnect(null)
            stop.countDown()
        }
        first.none()
    }
    println("PASS independent binders, duplicate/late/cancel/death, early exit, stalled probe, timeout")
}

private fun testDisplay() {
    val manager = VirtualDisplayManager()
    for (sdk in 30..37) {
        val tiers = manager.tiersFor(sdk)
        val flags = when {
            sdk >= 34 -> listOf(329 or 0x1fc00, 329 or 0x2000)
            sdk >= 33 -> listOf(329 or 0x3c00, 329 or 0x2000)
            else -> listOf(329)
        }
        check(tiers == flags)
        check(manager.createWithFallback(tiers) { it } == (0 to flags[0]))
        val tried = mutableListOf<Int>()
        val fallback = runCatching { manager.createWithFallback(tiers) {
            tried.add(it)
            if (tried.size == 1) throw SecurityException("trusted flag")
            it
        } }
        check(tried == tiers)
        if (tiers.size == 1) check(fallback.exceptionOrNull() is SecurityException)
        else check(fallback.getOrThrow() == (1 to tiers.last()))
        for (issue in listOf(SecurityException("packageName must match the calling uid"),
            SecurityException("wrapper", SecurityException("packageName must match the calling uid")),
            IllegalStateException("no display"))) {
            var count = 0
            val failure = runCatching { manager.createWithFallback<Int>(tiers) { count++; throw issue } }
            check(count == 1 && failure.exceptionOrNull() === issue)
        }
        var count = 0
        val denied = runCatching { manager.createWithFallback<Int>(tiers) { count++; throw SecurityException() } }
        check(count == tiers.size && denied.exceptionOrNull() is SecurityException)
    }
    for (hz in listOf(null, 0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, 60f, 120f)) {
        val calls = mutableListOf<Float?>()
        check(manager.withRefreshFallback(hz) { calls.add(it); "display" } == "display")
        check(calls == listOf(hz?.takeIf { it.isFinite() && it > 0f }))
    }
    for (issue in listOf(IllegalArgumentException(), NoSuchMethodError(), SecurityException(), IllegalStateException())) {
        val calls = mutableListOf<Float?>()
        val result = runCatching {
            manager.withRefreshFallback(120f) { calls.add(it); if (it != null) throw issue; "display" }
        }
        if (issue is IllegalArgumentException || issue is NoSuchMethodError) {
            check(result.getOrThrow() == "display" && calls == listOf(120f, null))
        } else check(result.exceptionOrNull() === issue && calls == listOf(120f))
    }
    var calls = 0
    check(runCatching { manager.withRefreshFallback<Any>(120f) { calls++; null } }
        .exceptionOrNull() is IllegalStateException && calls == 1)
    for (id in listOf(null, -1, 0, 71)) for (group in listOf(-1, 0, 1))
        for (task in listOf(true, false)) for (preview in listOf(true, false)) {
            val wanted = if (id == 71 && group == 1 && (task || preview)) id else null
            check(PowerController.targetKeepAliveDisplay(id, group, task, preview) == wanted)
        }
    println("PASS SDK 30..37 tiers, refresh fallback, explicit denial, identity mismatch, 48 preview/task/group combinations")
}

private fun testLeases() {
    val state = RunLease()
    check(!state.busy && !state.end(0))
    val test = state.begin(0, true)
    check(state.busy && state.test)
    val patrol = state.begin(test, false)
    check(patrol != test && !state.test)
    check(!state.end(test, true) && state.current == patrol)
    check(state.begin(patrol, false) == patrol && state.begin(0, true) == 0L)
    check(!state.end(patrol, true))
    val next = state.begin(0, false)
    check(next != patrol && !state.end(patrol) && state.end(next))
    check(!state.end(next) && !state.busy)
    repeat(1000) {
        val prior = state.begin(0, true)
        val current = state.begin(prior, true)
        check(!state.end(prior, true) && state.end(current, true) && !state.busy)
    }
    println("PASS task reentry, owner replacement, 1000 stale expiry/rapid stop pairs")
}

private fun testContacts() {
    val empty = emptyList<Touch.Pointer>()
    fun plan(k: Touch.Kind, fingers: List<Touch.Pointer>, id: Int) = Touch.plan(k, fingers, id, 11f, 29f)
    check(!plan(Touch.Kind.Down, empty, -1).ok && !plan(Touch.Kind.Down, empty, 16).ok)
    check(plan(Touch.Kind.Move, empty, 0).noop && plan(Touch.Kind.Up, empty, 0).noop)
    val first = plan(Touch.Kind.Down, empty, 13)
    check(first.actionMasked == Touch.ACTION_DOWN && first.pointers.single().pointerId == 0)
    check(plan(Touch.Kind.Down, first.pointers, 13).cancelFirst)
    val second = plan(Touch.Kind.Down, first.pointers, 1)
    check(second.actionMasked == Touch.ACTION_POINTER_DOWN && second.pointers.last().pointerId == 1)
    val lifted = plan(Touch.Kind.Up, second.pointers, 13)
    check(lifted.actionMasked == Touch.ACTION_POINTER_UP && lifted.changingIndex == 0)
    val move = plan(Touch.Kind.Move, second.pointers.drop(1), 1)
    check(move.pointers.single().pointerId == 1)
    check(plan(Touch.Kind.Up, move.pointers, 1).actionMasked == Touch.ACTION_UP)
    println("PASS upstream contact planning, invalid and duplicate contacts, empty hover, pointer stability")
}

fun main() {
    testLeases()
    testContacts()
    testDisplay()
    testConnector()
}
