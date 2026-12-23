// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/DisplayLifecycle.kt
// The client owns the EGL Surface. Serialize start, stop and rollback in the controller.
package com.aliothmoon.maafw.remote.internal

internal object DisplayLifecycle {
    val lock = Any()
}
