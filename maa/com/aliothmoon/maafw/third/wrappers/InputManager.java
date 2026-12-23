// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/third/wrappers/InputManager.java
// Limit reflection to the two touch methods; distinguish a missing API before dispatch from an uncertain send.
package com.aliothmoon.maafw.third.wrappers;

import android.content.Context;
import android.view.InputEvent;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Callers must not retry a command once injectInputEvent has been invoked. */
public final class InputManager {
    public static final int INJECT_INPUT_EVENT_MODE_ASYNC = 0;
    public static final int INJECT_INPUT_EVENT_MODE_WAIT_FOR_FINISH = 2;

    private final android.hardware.input.InputManager manager;
    private final Method injectInputEventMethod;
    private final Method setDisplayIdMethod;
    private final int displayId;
    private boolean attempted;

    public InputManager(Context context, int displayId) throws ReflectiveOperationException {
        this.displayId = displayId;
        manager = context.getSystemService(android.hardware.input.InputManager.class);
        if (manager == null || displayId < 0) throw new IllegalStateException("input unavailable");
        injectInputEventMethod = android.hardware.input.InputManager.class.getMethod("injectInputEvent", InputEvent.class, int.class);
        setDisplayIdMethod = InputEvent.class.getMethod("setDisplayId", int.class);
    }

    public boolean attempted() { return attempted; }

    public boolean injectInputEvent(InputEvent event, int mode) throws ReflectiveOperationException {
        setDisplayIdMethod.invoke(event, displayId);
        // From this point, a return value, exception or transport failure must never cause shell replay.
        boolean prior = attempted;
        attempted = true;
        try {
            return (boolean) injectInputEventMethod.invoke(manager, event, mode);
        } catch (IllegalAccessException | IllegalArgumentException rejectedBeforeCall) {
            attempted = prior;
            throw rejectedBeforeCall;
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof SecurityException) throw (SecurityException) cause;
            throw failure;
        }
    }
}
