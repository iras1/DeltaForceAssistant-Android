/*
 * Delta Assistant, 2026-12-20. AGPL-3.0.
 * Privilege separation adapted from Aliothmoon/MaaFwApp 66ba63ed, launcher.c.
 * The existing controller supplies a one-use invitation on stdin, never argv.
 * No mount changes, file ownership repair or background root supervisor.
 * 2026-12-25: keep ext_data_rw as adb shell does, to read the note left by a waiting task.
 */
#define _GNU_SOURCE
#include <grp.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

int main(int argc, char **argv) {
    if (argc != 4 || getuid() != 0 || geteuid() != 0 || argv[1][0] != '/') return 10;
    const int detach = !strcmp(argv[3], "detach");
    if (!detach && strcmp(argv[3], "direct")) return 11;
    // Keep only shell, input, audio, log, storage, readproc and wakelock groups.
    const gid_t groups[] = {2000, 1004, 1005, 1007, 1015, 1028, 1078, 3009, 3010};
    if (setgroups(sizeof(groups) / sizeof(groups[0]), groups)) return 12;
    if (setresgid(2000, 2000, 2000)) return 13;
    if (setresuid(2000, 2000, 2000)) return 14;
    if (getuid() != 2000 || geteuid() != 2000 || getgid() != 2000 || getegid() != 2000) return 15;
    if (setenv("CLASSPATH", argv[1], 1)) return 16;
    // Shizuku owns its foreground process. Only a libsu job needs to return
    // before the service exits. Its result is never treated as a handshake.
    if (detach) {
        pid_t pid = fork();
        if (pid < 0) return 17;
        if (pid != 0) return 0;
        if (setsid() < 0) _exit(18);
    }
    execl("/system/bin/app_process", "app_process", "/system/bin",
          "--nice-name=delta_shell_worker", argv[2], (char *)NULL);
    return 19;
}
