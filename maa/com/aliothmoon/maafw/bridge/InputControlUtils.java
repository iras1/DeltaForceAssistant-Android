// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/bridge/InputControlUtils.java
// The game needs one contact at a time. Keep the upstream pointer planner and MotionEvent pipeline, no key events or coordinates in logs.
package com.aliothmoon.maafw.bridge;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import com.aliothmoon.maafw.third.wrappers.InputManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

public final class InputControlUtils {
    public enum Outcome { DELIVERED, UNAVAILABLE, CANCELLED, DENIED, UNCERTAIN }
    // Match MaaFramework ControllerAgent::handle_click (v6.0.0, eef3b7d0) for split touch events.
    private static final int CLICK_HOLD_MS = 50;
    private static final int DEFAULT_DEVICE_ID = 0;
    private static final int DEFAULT_SOURCE = InputDevice.SOURCE_TOUCHSCREEN;
    private static final MotionEvent.PointerProperties[] POINTER_PROPERTIES =
            new MotionEvent.PointerProperties[TouchPointerSequence.MAX_CONTACTS];
    private static final MotionEvent.PointerCoords[] POINTER_COORDS =
            new MotionEvent.PointerCoords[TouchPointerSequence.MAX_CONTACTS];
    private static List<TouchPointerSequence.Pointer> slots = Collections.emptyList();
    private static long gestureDownTime = 0;
    static {
        for (int i = 0; i < TouchPointerSequence.MAX_CONTACTS; i++) {
            MotionEvent.PointerProperties props = new MotionEvent.PointerProperties();
            props.toolType = MotionEvent.TOOL_TYPE_FINGER;
            POINTER_PROPERTIES[i] = props;
            POINTER_COORDS[i] = new MotionEvent.PointerCoords();
        }
    }
    private InputControlUtils() {
    }

    private static MotionEvent obtainEvent(List<TouchPointerSequence.Pointer> pointers, long eventTime,
                                           int action, int liftingIndex) {
        boolean cancel = (action & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_CANCEL;
        int n = pointers.size();
        for (int i = 0; i < n; i++) {
            TouchPointerSequence.Pointer p = pointers.get(i);
            // contact 隔离手动与自动操作；发给应用的 pointerId 独立分配并保持稳定。
            POINTER_PROPERTIES[i].id = p.getPointerId();
            MotionEvent.PointerCoords coord = POINTER_COORDS[i];
            coord.x = Math.max(0, p.getX());
            coord.y = Math.max(0, p.getY());
            coord.pressure = (cancel || i == liftingIndex) ? 0.0f : 1.0f;
            coord.size = 1.0f;
        }
        return MotionEvent.obtain(
                gestureDownTime, eventTime, action,
                n, POINTER_PROPERTIES, POINTER_COORDS,
                0, 0,
                1.0f, 1.0f,
                DEFAULT_DEVICE_ID, 0, DEFAULT_SOURCE, 0
        );
    }

    private static int encodeAction(int masked, int index) {
        if (masked == TouchPointerSequence.ACTION_POINTER_DOWN
                || masked == TouchPointerSequence.ACTION_POINTER_UP) {
            return masked | (index << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        }
        return masked;
    }

    private static List<TouchPointerSequence.Pointer> without(List<TouchPointerSequence.Pointer> pointers,
                                                              int index) {
        List<TouchPointerSequence.Pointer> next = new ArrayList<>(pointers);
        next.remove(index);
        return next;
    }

    private static boolean inject(InputManager manager, MotionEvent event, int mode)
            throws ReflectiveOperationException {
        try { return manager.injectInputEvent(event, mode); }
        finally { event.recycle(); }
    }

    private static boolean injectStep(TouchPointerSequence.Step step, InputManager manager)
            throws ReflectiveOperationException {
        if (!step.getOk() || step.getCancelFirst()) return false;
        if (step.getNoop()) return true;
        long now = SystemClock.uptimeMillis();
        if (slots.isEmpty()) {
            gestureDownTime = now;
        }
        int masked = step.getActionMasked();
        int index = step.getChangingIndex();
        List<TouchPointerSequence.Pointer> pointers = step.getPointers();
        boolean isDown = masked == TouchPointerSequence.ACTION_DOWN
                || masked == TouchPointerSequence.ACTION_POINTER_DOWN;
        boolean isUp = masked == TouchPointerSequence.ACTION_UP
                || masked == TouchPointerSequence.ACTION_POINTER_UP;
        List<TouchPointerSequence.Pointer> next = masked == TouchPointerSequence.ACTION_UP
                ? Collections.<TouchPointerSequence.Pointer>emptyList()
                : masked == TouchPointerSequence.ACTION_POINTER_UP ? without(pointers, index) : pointers;

        // DOWN 必须 WAIT_FOR_FINISH，确保起始状态被系统接收
        // A timed-out DOWN may have reached the device. Retain its contact for
        // exactly one CANCEL, never an UP or another tap, even if the reply was lost.
        if (isDown) slots = pointers;
        boolean delivered = inject(manager,
                obtainEvent(pointers, now, encodeAction(masked, index), isUp ? index : -1),
                isDown ? InputManager.INJECT_INPUT_EVENT_MODE_WAIT_FOR_FINISH
                        : InputManager.INJECT_INPUT_EVENT_MODE_ASYNC);
        if (delivered) slots = next;
        return delivered;
    }

    private static boolean step(InputManager manager, TouchPointerSequence.Kind kind, int x, int y)
            throws ReflectiveOperationException {
        return injectStep(TouchPointerSequence.INSTANCE.plan(kind, slots, 0, x, y), manager);
    }

    // Only UNAVAILABLE authorizes a fall back, and only before any event has been submitted.
    public static synchronized Outcome gesture(Context context, int displayId, int x, int y,
            int endX, int endY, int ms, BooleanSupplier current) {
        InputManager manager = null;
        try {
            if (!current.getAsBoolean()) return Outcome.CANCELLED;
            manager = new InputManager(context, displayId);
            if (!current.getAsBoolean()) return Outcome.CANCELLED;
            if (!step(manager, TouchPointerSequence.Kind.Down, x, y)) return Outcome.UNCERTAIN;
            int duration = Math.min(2000, Math.max(0,ms));
            if (duration == 0) {
                if (!current.getAsBoolean()) return Outcome.CANCELLED;
                SystemClock.sleep(CLICK_HOLD_MS);
            } else {
                long start = SystemClock.uptimeMillis();
                long elapsed = 0;
                while (elapsed < duration) {
                    if (!current.getAsBoolean()) return Outcome.CANCELLED;
                    SystemClock.sleep(Math.min(12L, duration - elapsed));
                    elapsed = SystemClock.uptimeMillis() - start;
                    float progress = Math.min(1f, (float) elapsed / duration);
                    int a = Math.round(x + (endX - x) * progress);
                    int b = Math.round(y + (endY - y) * progress);
                    if (!current.getAsBoolean()) return Outcome.CANCELLED;
                    if (!step(manager, TouchPointerSequence.Kind.Move, a, b)) return Outcome.UNCERTAIN;
                }
            }
            if (!current.getAsBoolean()) return Outcome.CANCELLED;
            return step(manager, TouchPointerSequence.Kind.Up, duration==0?x:endX, duration==0?y:endY)
                    ? Outcome.DELIVERED : Outcome.UNCERTAIN;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (failure instanceof SecurityException && failure.getMessage() != null
                    && failure.getMessage().contains("INJECT_EVENTS")) {
                slots = Collections.emptyList();
                return Outcome.DENIED;
            }
            if (manager == null || !manager.attempted()) return Outcome.UNAVAILABLE;
            return Outcome.UNCERTAIN;
        } finally {
            if (manager != null && manager.attempted() && !slots.isEmpty()) {
                try {
                    MotionEvent cancel = obtainEvent(slots, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, -1);
                    inject(manager, cancel, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    // No retry and never convert a cancelled drag into a click.
                }
            }
            slots = Collections.emptyList();
        }
    }
}
