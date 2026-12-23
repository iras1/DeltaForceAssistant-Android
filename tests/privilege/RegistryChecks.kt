package checks

import android.os.IBinder
import com.aliothmoon.maafw.domain.RemoteBackend
import com.aliothmoon.maafw.privileged.ProcessServiceConnectorBackend
import com.aliothmoon.maafw.privileged.RemoteServiceConnectorBackend
import com.aliothmoon.maafw.remote.OwnerHeartbeat
import com.aliothmoon.maafw.root.BootstrapOwner
import com.aliothmoon.maafw.root.RootServiceBootstrapRegistry as Registry
import java.lang.reflect.Proxy
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BooleanSupplier

private class BinderProxy {
    @Volatile var alive = true
    val linking = CountDownLatch(1)
    val unlinked = CountDownLatch(1)
    @Volatile var blocked: CountDownLatch? = null
    @Volatile var death: IBinder.DeathRecipient? = null
    val value = Proxy.newProxyInstance(IBinder::class.java.classLoader, arrayOf(IBinder::class.java)) { target, method, args ->
        when (method.name) {
            "linkToDeath" -> {
                linking.countDown()
                blocked?.await(4, TimeUnit.SECONDS)
                death = args!![0] as IBinder.DeathRecipient
                null
            }
            "unlinkToDeath" -> { check(death === args!![0]); death = null; unlinked.countDown(); true }
            "isBinderAlive", "pingBinder" -> alive
            "hashCode" -> System.identityHashCode(target)
            "equals" -> target === args!![0]
            "toString" -> "test binder"
            else -> error(method.name)
        }
    } as IBinder
}

private class Callbacks : RemoteServiceConnectorBackend.Callbacks {
    val result = LinkedBlockingQueue<Any>()
    override fun onConnected(backend: RemoteBackend, binder: IBinder) { result.add(binder) }
    override fun onDisconnected(backend: RemoteBackend) { result.add("dead") }
    override fun onError(backend: RemoteBackend, throwable: Throwable) { result.add(throwable) }
}

private fun registry() {
    val owner = BinderProxy()
    val service = BinderProxy()
    val token = "same-key"
    val claims = AtomicInteger()
    val issuer = BootstrapOwner { uid, pid, key ->
        if (uid != 2000 || pid <= 0 || key != token) null
        else { claims.incrementAndGet(); owner.value }
    }
    val events = Callbacks()
    val link = ProcessServiceConnectorBackend(RemoteBackend.SHIZUKU, token, 6000, issuer)
    check(Registry.claim(token, 2000, 123) == null)
    link.connect(events)
    check(!link.attach(service.value))
    check(Registry.claim(token, 0, 123) == null)
    check(Registry.claim(token, 2000, -1) == null)
    check(Registry.claim("other", 2000, 123) == null)

    val pool = Executors.newFixedThreadPool(8)
    try {
        val gate = CountDownLatch(1)
        val claimsRace = (1..128).map { pid ->
            pool.submit<Boolean> { gate.await(); Registry.claim(token, 2000, pid) === owner.value }
        }
        gate.countDown()
        check(claimsRace.count { it.get(3, TimeUnit.SECONDS) } == 1 && claims.get() == 1)
        check(!Registry.attach(token, service.value))
        check(link.attach(service.value) && !link.attach(service.value))
        check(events.result.poll(3, TimeUnit.SECONDS) === service.value)
        val oldDeath = checkNotNull(service.death)

        // Even a deliberately reused token cannot let an old connector attach to the next registration.
        val replacement = ProcessServiceConnectorBackend(RemoteBackend.ROOT, token, 6000, issuer)
        replacement.connect(events)
        check(Registry.claim(token, 2000, 999) === owner.value)
        check(!link.attach(owner.value))
        link.disconnect(service.value)
        oldDeath.binderDied()
        check(replacement.attach(service.value))
        check(events.result.poll(3, TimeUnit.SECONDS) === service.value && events.result.isEmpty())
        replacement.disconnect(service.value)
        check(service.death == null)

        repeat(300) {
            val a = Registry.register(token, issuer)
            val race = pool.submit { Registry.claim(token, 2000, 42) }
            Registry.unregister(token, a)
            race.get(3, TimeUnit.SECONDS)
            val b = Registry.register(token, issuer)
            Registry.unregister(token, a)
            check(a.isCancelled && !Registry.attach(token, a, service.value))
            check(!Registry.attach(token, b, service.value))
            check(Registry.claim(token, 2000, 42) === owner.value)
            check(Registry.attach(token, b, service.value) && b.isCompleted)
        }
    } finally { pool.shutdownNow() }
    println("PASS one invitation, 128 claimants, token reuse, stale death, 300 cancellation/registration races")
}

private fun stalledDeathLink() {
    val service = BinderProxy()
    val gate = CountDownLatch(1)
    service.blocked = gate
    val events = Callbacks()
    val connector = ProcessServiceConnectorBackend(RemoteBackend.ROOT, "blocked-link", 3000)
    val owner = Executors.newSingleThreadExecutor()
    try {
        connector.connect(events)
        check(connector.attach(service.value))
        check(service.linking.await(1, TimeUnit.SECONDS))
        owner.submit { connector.disconnect(service.value) }.get(1, TimeUnit.SECONDS)
    } finally {
        gate.countDown()
        owner.shutdownNow()
    }
    check(service.unlinked.await(1, TimeUnit.SECONDS))
    check(service.death == null && events.result.isEmpty())
    println("PASS stalled linkToDeath does not block disconnect or publish a late service")
}

private fun accessMonitor() {
    for (closeDuringProbe in listOf(true, false)) {
        val service = BinderProxy()
        val events = Callbacks()
        val connector = ProcessServiceConnectorBackend(RemoteBackend.SHIZUKU, "monitor", 3000)
        connector.connect(events)
        check(connector.attach(service.value))
        check(events.result.poll(3, TimeUnit.SECONDS) === service.value)
        val entered = CountDownLatch(1)
        val allow = CountDownLatch(1)
        val done = CountDownLatch(1)
        val denied = CountDownLatch(1)
        val calls = AtomicInteger()
        connector.watchAccess(20, {
            calls.incrementAndGet()
            entered.countDown()
            allow.await(2, TimeUnit.SECONDS)
            done.countDown()
            false
        }, denied::countDown)
        connector.watchAccess(20, { calls.incrementAndGet(); false }, denied::countDown)
        check(entered.await(1, TimeUnit.SECONDS))
        if (closeDuringProbe) connector.disconnect(service.value)
        allow.countDown()
        check(done.await(1, TimeUnit.SECONDS))
        check(denied.await(if (closeDuringProbe) 100L else 1000L, TimeUnit.MILLISECONDS) != closeDuringProbe)
        check(calls.get() == 1)
        connector.disconnect(service.value)
    }
    println("PASS one access monitor, denied callback, late probe ignored after disconnect")
}

private fun heartbeat() {
    val dead = BinderProxy().apply { alive = false }
    val live = BinderProxy()
    val retired = CountDownLatch(2)
    val unexpected = AtomicInteger()
    for ((owner, active) in listOf(dead to true, live to false)) {
        val destroyed = AtomicBoolean()
        OwnerHeartbeat.start(owner.value, destroyed, {
            check(destroyed.compareAndSet(false, true))
            retired.countDown()
        }, BooleanSupplier { active })
    }
    val closed = AtomicBoolean(true)
    OwnerHeartbeat.start(live.value, closed, { unexpected.incrementAndGet() }, BooleanSupplier { false })
    val healthy = AtomicBoolean()
    val tick = CountDownLatch(1)
    OwnerHeartbeat.start(live.value, healthy, { unexpected.incrementAndGet() }, BooleanSupplier { tick.countDown(); true })
    check(retired.await(8, TimeUnit.SECONDS) && tick.await(2, TimeUnit.SECONDS))
    healthy.set(true)
    check(unexpected.get() == 0)
    println("PASS heartbeat: dead binder, closed owner in live app, live owner, explicit close")
}

fun main() {
    registry()
    stalledDeathLink()
    accessMonitor()
    heartbeat()
}
