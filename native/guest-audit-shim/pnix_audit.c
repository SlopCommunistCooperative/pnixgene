/*
 * Inert libaudit entry points for Debian shadow tools running under PnixRoot.
 *
 * Android's SELinux policy denies NETLINK_AUDIT sockets to app processes, which makes
 * shadow's groupadd/useradd abort with "Cannot open audit interface". The guest's
 * /etc/ld.so.preload loads this shim first, providing the same exported functions without
 * touching libc or the network. Built freestanding so it runs in a glibc guest without a
 * cross sysroot and works with both supported rootfs ABIs.
 */
#if defined(__aarch64__)
static long pnix_open_dev_null(void) {
    register long x8 __asm__("x8") = 56; /* __NR_openat */
    register long x0 __asm__("x0") = -100; /* AT_FDCWD */
    register long x1 __asm__("x1") = (long)"/dev/null";
    register long x2 __asm__("x2") = 0x80002; /* O_RDWR | O_CLOEXEC */
    register long x3 __asm__("x3") = 0;
    __asm__ volatile("svc #0"
                     : "+r"(x0)
                     : "r"(x8), "r"(x1), "r"(x2), "r"(x3)
                     : "memory");
    return x0;
}
static void pnix_close(long fd) {
    register long x8 __asm__("x8") = 57; /* __NR_close */
    register long x0 __asm__("x0") = fd;
    __asm__ volatile("svc #0" : "+r"(x0) : "r"(x8) : "memory");
}
#elif defined(__x86_64__)
static long pnix_open_dev_null(void) {
    register long rax __asm__("rax") = 257; /* __NR_openat */
    register long rdi __asm__("rdi") = -100; /* AT_FDCWD */
    register long rsi __asm__("rsi") = (long)"/dev/null";
    register long rdx __asm__("rdx") = 0x80002; /* O_RDWR | O_CLOEXEC */
    register long r10 __asm__("r10") = 0;
    __asm__ volatile("syscall"
                     : "+r"(rax)
                     : "r"(rdi), "r"(rsi), "r"(rdx), "r"(r10)
                     : "rcx", "r11", "memory");
    return rax;
}
static void pnix_close(long fd) {
    register long rax __asm__("rax") = 3; /* __NR_close */
    register long rdi __asm__("rdi") = fd;
    __asm__ volatile("syscall" : "+r"(rax) : "r"(rdi) : "rcx", "r11", "memory");
}
#else
#error "Unsupported audit shim architecture"
#endif

__attribute__((visibility("default"))) int audit_open(void) {
    return (int)pnix_open_dev_null();
}

__attribute__((visibility("default"))) void audit_close(int fd) {
    pnix_close(fd);
}

__attribute__((visibility("default"))) int audit_log_acct_message(void) {
    return 1;
}

__attribute__((visibility("default"))) int audit_log_user_message(void) {
    return 1;
}

__attribute__((visibility("default"))) int audit_log_user_avc_message(void) {
    return 1;
}

__attribute__((visibility("default"))) int audit_log_user_comm_message(void) {
    return 1;
}

__attribute__((visibility("default"))) int audit_log_user_command(void) {
    return 1;
}

__attribute__((visibility("default"))) int audit_log_system_message(void) {
    return 1;
}

__attribute__((visibility("default"))) int audit_log_user_groups_message(void) {
    return 1;
}
