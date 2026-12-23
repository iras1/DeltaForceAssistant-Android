// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/privileged/SuSpawner.kt
// Reuse the already approved libsu session. Native detach and stdin replace nsenter and shell text arguments.
package com.aliothmoon.maafw.privileged

import com.topjohnwu.superuser.Shell
import java.io.ByteArrayInputStream

object SuSpawner {
    @JvmStatic fun spawn(session: Shell, script: ByteArray): Int {
        check(session.isRoot && session.isAlive) { "Root 会话已失效" }
        return try {
            val result = session.newJob().add(ByteArrayInputStream(script)).exec()
            result.code
        } finally {
            script.fill(0)
        }
    }
}
