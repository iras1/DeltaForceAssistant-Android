// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/third/wrappers/ActivityManager.java
// Direct start/stop for an explicit Android user. Distinguish pre-dispatch failure from a lost reply.
package com.aliothmoon.maafw.remote.internal;

import android.app.ActivityOptions;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import java.lang.reflect.Method;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Only used inside the already authorized controller. No delayed queue of system actions. */
final class ActivityManagerBridge {
    private ActivityManagerBridge() {}

    private static final ThreadPoolExecutor CALLS = new ThreadPoolExecutor(0, 4, 12,
            TimeUnit.SECONDS, new SynchronousQueue<>(), task -> {
                Thread t = new Thread(task, "maa-activity");
                t.setDaemon(true);
                return t;
            });

    private static Object manager() throws ReflectiveOperationException {
        return Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
    }

    interface Request {
        boolean run(Dispatch gate) throws Exception;
    }

    static final class Dispatch {
        private final AtomicBoolean available = new AtomicBoolean(true);
        private final BooleanSupplier cancelled;
        Dispatch(BooleanSupplier cancelled) { this.cancelled = cancelled; }

        void claim() throws InterruptedException {
            if (Thread.currentThread().isInterrupted() || cancelled.getAsBoolean()
                    || !available.compareAndSet(true, false)) throw new InterruptedException();
        }
    }

    // False permits a bounded am fallback ONLY when the service method could not be linked.
    // Even an interrupted Binder thread may still act. Never try a second path after dispatch.
    static boolean execute(long timeout, BooleanSupplier cancelled, Request request) throws Exception {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new InterruptedException();
        Dispatch gate = new Dispatch(cancelled);
        FutureTask<Boolean> call = new FutureTask<>(() -> request.run(gate));
        CALLS.execute(call);
        try {
            long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
            while (!cancelled.getAsBoolean()) {
                long ns = until - System.nanoTime();
                if (ns <= 0) throw new TimeoutException("系统操作响应超时，未重试");
                try {
                    return call.get(Math.min(ns, 50_000_000L), TimeUnit.NANOSECONDS);
                } catch (TimeoutException pending) { /* also poll cancellation */ }
            }
            throw new InterruptedException();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof InterruptedException) throw new InterruptedException();
            if (cause instanceof Rejected) throw new IllegalStateException("系统未接受启动请求");
            throw new IllegalStateException("系统操作结果不明，未重试");
        } finally {
            gate.available.set(false);
            call.cancel(true);
        }
    }

    private static final class Rejected extends Exception {}

    static boolean start(Intent intent, ActivityOptions options, int user, BooleanSupplier cancelled)
            throws Exception {
        if (user < 0) throw new IllegalArgumentException();
        return execute(20_000, cancelled, gate -> {
            Object am;
            Method method;
            Bundle args;
            try {
                am = manager();
                method = am.getClass().getMethod("startActivityAsUser",
                        Class.forName("android.app.IApplicationThread"), String.class,
                        Intent.class, String.class, IBinder.class, String.class, int.class,
                        int.class, Class.forName("android.app.ProfilerInfo"), Bundle.class, int.class);
                args = options.toBundle();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
            gate.claim();
            int result = (Integer)method.invoke(am, null, "com.android.shell", intent, null,
                    null, null, 0, 0, null, args, user);
            if (result < 0 || result >= 100) throw new Rejected();
            return true;
        });
    }

    static boolean stop(String pkg, int user) throws Exception {
        if (user < 0) throw new IllegalArgumentException();
        return execute(8_000, () -> false, gate -> {
            Object am;
            Method method;
            try {
                am = manager();
                method = am.getClass().getMethod("forceStopPackage", String.class, int.class);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
            gate.claim();
            method.invoke(am, pkg, user);
            return true;
        });
    }

    static Integer read(Callable<Integer> query) {
        FutureTask<Integer> work = new FutureTask<>(query);
        try {
            CALLS.execute(work);
            return work.get(450, TimeUnit.MILLISECONDS);
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException | TimeoutException | RejectedExecutionException unavailable) {
            return null;
        } finally { work.cancel(true); }
    }
}
