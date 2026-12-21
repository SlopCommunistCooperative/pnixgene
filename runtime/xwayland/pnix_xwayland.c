/*
 * Pnixgene XWayland launcher helper.
 *
 * wlroots forks and execs the binary named by WLR_XWAYLAND from the Android app process.
 * Android 10+ forbids executing scripts from app-private cache directories, so the wrapper is
 * this native executable packaged in nativeLibraryDir. It receives XWayland's inherited file
 * descriptors (-listenfd, -wm, -displayfd, ...) and execs PnixRoot inside the Debian rootfs,
 * which in turn execs /usr/bin/Xwayland with every original argument intact.
 */
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#define MAX_ARGS 96

static int mkdir_if_needed(const char *path) {
    if (mkdir(path, 0700) == 0 || errno == EEXIST)
        return 0;
    return -1;
}

int main(int argc, char **argv) {
    const char *rootfs = getenv("PNIX_XWAYLAND_ROOTFS");
    const char *proot = getenv("PNIX_XWAYLAND_PROOT");
    const char *loader = getenv("PNIX_XWAYLAND_LOADER");
    const char *tmp = getenv("PNIX_XWAYLAND_TMP");
    if (!rootfs || !proot || !loader || !tmp) {
        dprintf(2, "pnix-xwayland: missing PNIX_XWAYLAND_* configuration\n");
        return 127;
    }

    char proot_tmp[512], shm[512], guest_tmp[512], x11[512];
    char shm_bind[640], tmp_bind[640], x11_bind[640];
    snprintf(proot_tmp, sizeof(proot_tmp), "%s/proot-tmp", tmp);
    snprintf(shm, sizeof(shm), "%s/shm", tmp);
    snprintf(guest_tmp, sizeof(guest_tmp), "%s/tmp", tmp);
    snprintf(x11, sizeof(x11), "%s/.X11-unix", tmp);
    snprintf(shm_bind, sizeof(shm_bind), "%s:/dev/shm", shm);
    snprintf(tmp_bind, sizeof(tmp_bind), "%s:/tmp", guest_tmp);
    snprintf(x11_bind, sizeof(x11_bind), "%s:/tmp/.X11-unix", x11);
    if (mkdir_if_needed(tmp) || mkdir_if_needed(proot_tmp) || mkdir_if_needed(shm) ||
        mkdir_if_needed(guest_tmp) || mkdir_if_needed(x11)) {
        dprintf(2, "pnix-xwayland: cannot create runtime directories under %s: %s\n", tmp,
                strerror(errno));
        return 127;
    }

    setenv("PROOT_TMP_DIR", proot_tmp, 1);
    setenv("PROOT_LOADER", loader, 1);
    setenv("PROOT_IGNORE_MISSING_BINDINGS", "1", 1);
    // Xwayland's inherited X11 listen sockets repeatedly fail accept() through the
    // seccomp fast path under this PRoot build, spinning a core. Xwayland only
    // services X11 clients, so use the fully translated ptrace path here.
    setenv("PROOT_NO_SECCOMP", "1", 1);
    setenv("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin", 1);

    char *args[MAX_ARGS];
    int n = 0;
    args[n++] = (char *)proot;
    args[n++] = "-0";
    args[n++] = "-r";
    args[n++] = (char *)rootfs;
    args[n++] = "-b";
    args[n++] = "/dev";
    args[n++] = "-b";
    args[n++] = shm_bind;
    args[n++] = "-b";
    args[n++] = tmp_bind;
    args[n++] = "-b";
    args[n++] = "/proc";
    args[n++] = "-b";
    args[n++] = "/sys";
    args[n++] = "-b";
    args[n++] = x11_bind;
    args[n++] = "--link2symlink";
    args[n++] = "-w";
    args[n++] = "/";
    args[n++] = "/usr/bin/Xwayland";
    for (int i = 1; i < argc && n < MAX_ARGS - 1; i++)
        args[n++] = argv[i];
    args[n] = NULL;

    execv(proot, args);
    dprintf(2, "pnix-xwayland: exec %s failed: %s\n", proot, strerror(errno));
    return 127;
}
