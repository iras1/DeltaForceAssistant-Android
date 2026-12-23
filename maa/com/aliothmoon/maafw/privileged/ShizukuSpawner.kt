// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/privileged/ShizukuSpawner.kt
// Keep the approved source binder rather than reacquiring a different authorization. Preserve private stdin.
package com.aliothmoon.maafw.privileged

import android.os.IBinder
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku

/** Direct launch only with the exact still-authorized server. Stdin carries the one-use invitation. */
object ShizukuSpawner {
    @JvmStatic
    fun spawn(source: IBinder, command: String): IRemoteProcess {
        check(Shizuku.getBinder() === source) { "Shizuku binder replaced" }
        val server = IShizukuService.Stub.asInterface(source)
        return checkNotNull(server.newProcess(arrayOf("/system/bin/sh", "-c", command + " >/dev/null 2>&1"), null, null))
    }

    @JvmStatic
    fun handle(process: IRemoteProcess): SpawnHandle = RemoteProcessHandle(process)

    private class RemoteProcessHandle(private val process: IRemoteProcess) : SpawnHandle {

        // server 侧异常（如 Shizuku 自身重启）判不了生死，按存活继续等
        override fun isAlive(): Boolean = runCatching { process.alive() }.getOrDefault(true)

        override fun exitCode(): Int? = runCatching { process.exitValue() }.getOrNull()
    }
}
