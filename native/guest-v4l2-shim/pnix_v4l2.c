/*
 * libpnix_v4l2.so — guest-side V4L2 memory-to-memory decoder shim for Pnixgene.
 *
 * Loaded with LD_PRELOAD inside the Debian guest. Intercepts opens of /dev/video*
 * and provides a virtual V4L2 M2M decoder backed by the authenticated Android
 * MediaCodec bridge (127.0.0.1:47619). Encoded H.264/HEVC/VP9/AV1 access units
 * are forwarded to a host hardware decoder; decoded NV12 frames are delivered
 * through MMAP capture buffers. Built for Linux glibc aarch64.
 */
#include <linux/videodev2.h>

#ifndef VIDIOC_QUERY_EXT_CTRLS
#define VIDIOC_QUERY_EXT_CTRLS _IOWR('V', 103, struct v4l2_ext_controls)
#endif

typedef __builtin_va_list va_list;
typedef unsigned long pnix_size_t;
typedef long pnix_ssize_t;
typedef long pnix_off_t;
typedef unsigned long pthread_t;

extern long syscall(long number, ...);
extern void *malloc(pnix_size_t size);
extern void free(void *ptr);
extern void *memcpy(void *dst, const void *src, pnix_size_t size);
extern void *memset(void *dst, int value, pnix_size_t size);
extern int snprintf(char *dst, pnix_size_t size, const char *format, ...);
extern int pthread_create(pthread_t *thread, const void *attr, void *(*start)(void *), void *arg);
extern int pthread_detach(pthread_t thread);
extern int *__errno_location(void);

#define pnix_errno (*__errno_location())
#define PNIX_NULL ((void *)0)
#define PNIX_MAP_FAILED ((void *)-1)

#define EPERM 1
#define ENOENT 2
#define EIO 5
#define EBADF 9
#define EBUSY 16
#define EAGAIN 11
#define ENOMEM 12
#define EINVAL 22
#define ENODEV 19
#define ENOSYS 38
#define ENOTTY 25
#define EINTR 4
#define EPIPE 32
#define EOPNOTSUPP 95

#define PNIX_O_RDONLY 0
#define PNIX_O_WRONLY 1
#define PNIX_O_RDWR 2
#define PNIX_O_CREAT 0100
#define PNIX_O_TRUNC 01000
#define PNIX_O_APPEND 02000
#define PNIX_O_NONBLOCK 04000
#define PNIX_O_CLOEXEC 02000000
#define PNIX_AT_FDCWD (-100)
#define PNIX_EFD_NONBLOCK 04000
#define PNIX_EFD_CLOEXEC 02000000

#define PNIX_MAP_SHARED 1
#define PNIX_MAP_PRIVATE 2
#define PNIX_PROT_READ 1
#define PNIX_PROT_WRITE 2

#define PNIX_AF_INET 2
#define PNIX_SOCK_STREAM 1
#define PNIX_SOCK_CLOEXEC 02000000
#define PNIX_MSG_NOSIGNAL 0x4000
#define PNIX_SHUT_RDWR 2

#define PNIX_POLLIN 0x0001
#define PNIX_POLLERR 0x0008
#define PNIX_POLLHUP 0x0010
#define PNIX_POLLNVAL 0x0020

/* aarch64 Linux syscall numbers (asm-generic). */
#define PNIX_SYS_eventfd2 19
#define PNIX_SYS_ioctl 29
#define PNIX_SYS_ftruncate 46
#define PNIX_SYS_openat 56
#define PNIX_SYS_close 57
#define PNIX_SYS_read 63
#define PNIX_SYS_write 64
#define PNIX_SYS_ppoll 73
#define PNIX_SYS_nanosleep 101
#define PNIX_SYS_clock_gettime 113
#define PNIX_SYS_recvfrom 207
#define PNIX_SYS_sendto 206
#define PNIX_SYS_shutdown 210
#define PNIX_SYS_socket 198
#define PNIX_SYS_connect 203
#define PNIX_SYS_munmap 215
#define PNIX_SYS_mmap 222
#define PNIX_SYS_memfd_create 279

#define PNIX_VIDEO_PORT 47619
#define PNIX_MAX_BUFS 8
#define PNIX_MAX_DEVS 1024
#define PNIX_MAX_FRAME_BYTES (8 * 1024 * 1024)
#define PNIX_MAX_RESPONSE_BYTES (16 * 1024 * 1024)
#define PNIX_OUT_SLOT 8192UL * 1024UL
#define PNIX_PENDING_MAX 4

#define PNIX_BUF_IDLE 0
#define PNIX_BUF_QUEUED 1
#define PNIX_BUF_DONE 2

#define PNIX_REQUEST_FRAME 1
#define PNIX_REQUEST_FLUSH 2
#define PNIX_REQUEST_CLOSE 3
#define PNIX_RESPONSE_FRAME 1
#define PNIX_RESPONSE_ERROR 2
#define PNIX_RESPONSE_FLUSHED 3

struct pnix_timeval {
    long tv_sec;
    long tv_usec;
};

struct pnix_timespec {
    long tv_sec;
    long tv_nsec;
};

struct pnix_sockaddr_in {
    unsigned short sin_family;
    unsigned short sin_port;
    unsigned int sin_addr;
    unsigned char sin_zero[8];
};

struct pnix_pollfd {
    int fd;
    short events;
    short revents;
};

typedef struct PnixBuf {
    int state;
    unsigned int length;
    unsigned int bytesused;
    unsigned int offset;
    unsigned int sequence;
    unsigned int flags;
    long long timestamp_us;
} PnixBuf;

typedef struct PnixPending {
    struct PnixPending *next;
    unsigned char *data;
    unsigned int size;
} PnixPending;

typedef struct PnixDev {
    volatile int lock;
    volatile int send_lock;
    volatile int closing;
    volatile int disconnected;
    volatile int error;
    int fd;
    int sock;
    int memfd;
    unsigned char *pool;
    unsigned long pool_size;
    unsigned int out_slot_size;
    unsigned int cap_slot_size;
    unsigned int out_fourcc;
    unsigned int out_width;
    unsigned int out_height;
    unsigned int cap_width;
    unsigned int cap_height;
    unsigned int cap_fourcc;
    int out_count;
    int cap_count;
    int streaming_out;
    int streaming_cap;
    int capture_sequence;
    PnixBuf out_bufs[PNIX_MAX_BUFS];
    PnixBuf cap_bufs[PNIX_MAX_BUFS];
    PnixPending *pending_head;
    PnixPending *pending_tail;
    int pending_count;
    pthread_t reader_thread;
    int reader_started;
} PnixDev;

static PnixDev *g_devs[PNIX_MAX_DEVS];
static volatile int g_devs_lock = 0;

static inline void spin_lock(volatile int *lock) {
    while (__atomic_test_and_set(lock, __ATOMIC_ACQUIRE)) {
    }
}

static inline void spin_unlock(volatile int *lock) {
    __atomic_clear(lock, __ATOMIC_RELEASE);
}

static inline unsigned int read_u32(const unsigned char *p) {
    return (unsigned int)p[0] | ((unsigned int)p[1] << 8) |
           ((unsigned int)p[2] << 16) | ((unsigned int)p[3] << 24);
}

static inline void write_u32(unsigned char *p, unsigned int v) {
    p[0] = (unsigned char)(v & 0xff);
    p[1] = (unsigned char)((v >> 8) & 0xff);
    p[2] = (unsigned char)((v >> 16) & 0xff);
    p[3] = (unsigned char)((v >> 24) & 0xff);
}

static void pnix_log(const char *message) {
    int fd = (int)syscall(
        PNIX_SYS_openat, PNIX_AT_FDCWD, "/tmp/pnix-v4l2.log",
        PNIX_O_WRONLY | PNIX_O_CREAT | PNIX_O_APPEND | PNIX_O_CLOEXEC, 0644);
    if (fd < 0) return;
    pnix_size_t length = 0;
    while (message[length] != '\0' && length < 480) length++;
    syscall(PNIX_SYS_write, fd, message, length);
    syscall(PNIX_SYS_write, fd, "\n", 1);
    syscall(PNIX_SYS_close, fd);
}

static void pnix_log_num(const char *prefix, int value) {
    char buffer[128];
    int index = 0;
    while (prefix[index] != '\0' && index < 80) {
        buffer[index] = prefix[index];
        index++;
    }
    char digits[24];
    int count = 0;
    unsigned int magnitude;
    if (value < 0) {
        buffer[index++] = '-';
        magnitude = (unsigned int)(-value);
    } else {
        magnitude = (unsigned int)value;
    }
    if (magnitude == 0) {
        digits[count++] = '0';
    } else {
        while (magnitude > 0 && count < 20) {
            digits[count++] = (char)('0' + magnitude % 10);
            magnitude /= 10;
        }
    }
    while (count > 0 && index < 120) {
        buffer[index++] = digits[--count];
    }
    buffer[index] = '\0';
    pnix_log(buffer);
}

static inline unsigned short htons16(unsigned short value) {
    return (unsigned short)((value << 8) | (value >> 8));
}

static int raw_result(long result) {
    if (result < 0 && result >= -4095) {
        pnix_errno = (int)(-result);
        return -1;
    }
    return (int)result;
}

static pnix_ssize_t raw_read(int fd, void *buffer, pnix_size_t size) {
    long result;
    do {
        result = syscall(PNIX_SYS_read, fd, buffer, size);
    } while (result == -EINTR);
    if (result < 0) {
        pnix_errno = (int)(-result);
        return -1;
    }
    return (pnix_ssize_t)result;
}

static pnix_ssize_t raw_write(int fd, const void *buffer, pnix_size_t size) {
    long result;
    do {
        result = syscall(PNIX_SYS_write, fd, buffer, size);
    } while (result == -EINTR);
    if (result < 0) {
        pnix_errno = (int)(-result);
        return -1;
    }
    return (pnix_ssize_t)result;
}

static int send_all(int fd, const void *buffer, pnix_size_t size) {
    const unsigned char *cursor = (const unsigned char *)buffer;
    pnix_size_t remaining = size;
    while (remaining > 0) {
        long result = syscall(
            PNIX_SYS_sendto, fd, cursor, remaining, PNIX_MSG_NOSIGNAL, PNIX_NULL, 0);
        if (result == -EINTR) continue;
        if (result <= 0) return -1;
        cursor += result;
        remaining -= (pnix_size_t)result;
    }
    return 0;
}

static int recv_all(int fd, void *buffer, pnix_size_t size) {
    unsigned char *cursor = (unsigned char *)buffer;
    pnix_size_t remaining = size;
    while (remaining > 0) {
        long result = syscall(PNIX_SYS_recvfrom, fd, cursor, remaining, 0, PNIX_NULL, PNIX_NULL);
        if (result == -EINTR) continue;
        if (result <= 0) return -1;
        cursor += result;
        remaining -= (pnix_size_t)result;
    }
    return 0;
}

static PnixDev *lookup_dev(int fd) {
    if (fd < 0 || fd >= PNIX_MAX_DEVS) return PNIX_NULL;
    spin_lock(&g_devs_lock);
    PnixDev *dev = g_devs[fd];
    spin_unlock(&g_devs_lock);
    return dev;
}

static int read_guest_token(char *out, int max_length) {
    int fd = (int)syscall(
        PNIX_SYS_openat, PNIX_AT_FDCWD, "/etc/pnix/bridge.token",
        PNIX_O_RDONLY | PNIX_O_CLOEXEC, 0);
    if (fd < 0) return -1;
    char buffer[256];
    long count = syscall(PNIX_SYS_read, fd, buffer, sizeof(buffer));
    syscall(PNIX_SYS_close, fd);
    if (count <= 0) return -1;
    int length = 0;
    while (length < count && length < max_length - 1) {
        char c = buffer[length];
        if (c == '\n' || c == '\r' || c == ' ' || c == '\t') break;
        out[length] = c;
        length++;
    }
    out[length] = '\0';
    return length > 0 ? length : -1;
}

static int connect_host(char *error, int error_size) {
    (void)error;
    (void)error_size;
    char token[160];
    if (read_guest_token(token, sizeof(token)) < 0) return -1;

    long sock_result = syscall(PNIX_SYS_socket, PNIX_AF_INET, PNIX_SOCK_STREAM | PNIX_SOCK_CLOEXEC, 0);
    if (sock_result < 0) return -1;
    int sock = (int)sock_result;

    struct pnix_sockaddr_in address;
    memset(&address, 0, sizeof(address));
    address.sin_family = PNIX_AF_INET;
    address.sin_port = htons16(PNIX_VIDEO_PORT);
    address.sin_addr = 0x0100007fU; /* 127.0.0.1 in little-endian network order */
    long connected = syscall(PNIX_SYS_connect, sock, &address, (long)sizeof(address));
    if (connected < 0) {
        syscall(PNIX_SYS_close, sock);
        return -1;
    }

    char handshake[256];
    int position = 0;
    const char *magic = "PNIXVID1 ";
    while (magic[position] != '\0') {
        handshake[position] = magic[position];
        position++;
    }
    int token_length = 0;
    while (token[token_length] != '\0' && position < 240) {
        handshake[position++] = token[token_length++];
    }
    handshake[position++] = '\n';
    if (send_all(sock, handshake, (pnix_size_t)position) < 0) {
        syscall(PNIX_SYS_close, sock);
        return -1;
    }
    char response[64];
    int response_length = 0;
    while (response_length < (int)sizeof(response) - 1) {
        char c;
        if (recv_all(sock, &c, 1) < 0) break;
        if (c == '\n') break;
        response[response_length++] = c;
    }
    response[response_length] = '\0';
    if (response_length < 2 || response[0] != 'O' || response[1] != 'K') {
        syscall(PNIX_SYS_close, sock);
        return -1;
    }
    return sock;
}

static void signal_wake(PnixDev *dev) {
    if (dev->closing) return;
    unsigned long long one = 1;
    syscall(PNIX_SYS_write, dev->fd, &one, sizeof(one));
}

static unsigned long long monotonic_us(void) {
    struct pnix_timespec ts;
    long result = syscall(PNIX_SYS_clock_gettime, 1 /* CLOCK_MONOTONIC */, &ts);
    if (result == 0) {
        return (unsigned long long)ts.tv_sec * 1000000ULL + (unsigned long long)ts.tv_nsec / 1000ULL;
    }
    return 0;
}

static void free_pending_locked(PnixDev *dev) {
    PnixPending *node = dev->pending_head;
    while (node != PNIX_NULL) {
        PnixPending *next = node->next;
        free(node->data);
        free(node);
        node = next;
    }
    dev->pending_head = PNIX_NULL;
    dev->pending_tail = PNIX_NULL;
    dev->pending_count = 0;
}

static void deliver_capture(PnixDev *dev, unsigned char *data, unsigned int size) {
    spin_lock(&dev->lock);
    if (dev->closing) {
        spin_unlock(&dev->lock);
        free(data);
        return;
    }
    PnixBuf *target = PNIX_NULL;
    if (dev->cap_count > 0 && dev->cap_slot_size >= size) {
        for (int i = 0; i < dev->cap_count; i++) {
            if (dev->cap_bufs[i].state == PNIX_BUF_QUEUED) {
                target = &dev->cap_bufs[i];
                break;
            }
        }
    }
    if (target != PNIX_NULL && dev->pool != PNIX_NULL) {
        memcpy(dev->pool + target->offset, data, size);
        target->bytesused = size;
        target->timestamp_us = (long long)monotonic_us();
        target->sequence = (unsigned int)dev->capture_sequence++;
        target->flags = 0;
        target->state = PNIX_BUF_DONE;
        signal_wake(dev);
        spin_unlock(&dev->lock);
        free(data);
        return;
    }
    if (dev->pool == PNIX_NULL || dev->cap_slot_size < size ||
        dev->pending_count >= PNIX_PENDING_MAX) {
        spin_unlock(&dev->lock);
        free(data);
        return;
    }
    PnixPending *node = (PnixPending *)malloc(sizeof(PnixPending));
    if (node == PNIX_NULL) {
        spin_unlock(&dev->lock);
        free(data);
        return;
    }
    node->next = PNIX_NULL;
    node->data = data;
    node->size = size;
    if (dev->pending_tail == PNIX_NULL) {
        dev->pending_head = node;
        dev->pending_tail = node;
    } else {
        dev->pending_tail->next = node;
        dev->pending_tail = node;
    }
    dev->pending_count++;
    spin_unlock(&dev->lock);
}

static void *reader_main(void *argument) {
    PnixDev *dev = (PnixDev *)argument;
    unsigned char header[24];
    while (!dev->closing) {
        if (recv_all(dev->sock, header, sizeof(header)) < 0) break;
        unsigned int type = read_u32(header + 0);
        unsigned int width = read_u32(header + 8);
        unsigned int height = read_u32(header + 12);
        unsigned int size = read_u32(header + 16);
        if (size > PNIX_MAX_RESPONSE_BYTES) break;
        if (type == PNIX_RESPONSE_FRAME) {
            unsigned char *data = (unsigned char *)malloc(size > 0 ? size : 1);
            if (data == PNIX_NULL) break;
            if (size > 0 && recv_all(dev->sock, data, size) < 0) {
                free(data);
                break;
            }
            if (width > 0 && height > 0 && size == 0) {
                free(data);
                continue;
            }
            deliver_capture(dev, data, size);
        } else {
            if (size > 0) {
                if (size <= 4096) {
                    char text[4097];
                    if (recv_all(dev->sock, text, size) < 0) break;
                    text[size] = '\0';
                    pnix_log("host video decode error:");
                    pnix_log(text);
                } else {
                    unsigned char scratch[1024];
                    unsigned int remaining = size;
                    while (remaining > 0) {
                        unsigned int chunk = remaining > sizeof(scratch) ? (unsigned int)sizeof(scratch) : remaining;
                        if (recv_all(dev->sock, scratch, chunk) < 0) break;
                        remaining -= chunk;
                    }
                }
            }
            if (type == PNIX_RESPONSE_ERROR) {
                dev->error = 1;
                signal_wake(dev);
            }
        }
    }
    dev->disconnected = 1;
    if (!dev->closing) signal_wake(dev);
    return PNIX_NULL;
}

static int ensure_pool(PnixDev *dev) {
    unsigned int cap_width = dev->cap_width > 0 ? dev->cap_width : (dev->out_width > 0 ? dev->out_width : 1920);
    unsigned int cap_height = dev->cap_height > 0 ? dev->cap_height : (dev->out_height > 0 ? dev->out_height : 1080);
    unsigned int frame_size = cap_width * cap_height * 3 / 2;
    unsigned int cap_slot = (frame_size + 4095U) & ~4095U;
    if (cap_slot < 4096U) cap_slot = 4096U;
    if (dev->memfd >= 0 && dev->cap_slot_size == cap_slot) {
        for (int i = 0; i < PNIX_MAX_BUFS; i++) dev->cap_bufs[i].length = frame_size;
        return 0;
    }
    if (dev->memfd >= 0) {
        /* Pool layout changes only before buffers are mapped in normal V4L2 usage. */
        syscall(PNIX_SYS_close, dev->memfd);
        dev->memfd = -1;
        if (dev->pool != PNIX_NULL) {
            syscall(PNIX_SYS_munmap, dev->pool, dev->pool_size);
            dev->pool = PNIX_NULL;
        }
    }
    unsigned long total = (unsigned long)PNIX_MAX_BUFS * PNIX_OUT_SLOT +
                          (unsigned long)PNIX_MAX_BUFS * cap_slot;
    long fd_result = syscall(PNIX_SYS_memfd_create, "pnix-v4l2", 0);
    if (fd_result < 0) return -1;
    int memfd = (int)fd_result;
    if (syscall(PNIX_SYS_ftruncate, memfd, (long)total) < 0) {
        syscall(PNIX_SYS_close, memfd);
        return -1;
    }
    long map = syscall(
        PNIX_SYS_mmap, PNIX_NULL, total, PNIX_PROT_READ | PNIX_PROT_WRITE,
        PNIX_MAP_SHARED, memfd, 0);
    if (map < 0 && map >= -4095) {
        syscall(PNIX_SYS_close, memfd);
        return -1;
    }
    dev->memfd = memfd;
    dev->pool = (unsigned char *)map;
    dev->pool_size = total;
    dev->cap_slot_size = cap_slot;
    for (int i = 0; i < PNIX_MAX_BUFS; i++) {
        dev->out_bufs[i].offset = (unsigned int)((unsigned long)i * PNIX_OUT_SLOT);
        dev->out_bufs[i].length = (unsigned int)PNIX_OUT_SLOT;
        dev->cap_bufs[i].offset = (unsigned int)((unsigned long)PNIX_MAX_BUFS * PNIX_OUT_SLOT +
                                                 (unsigned long)i * cap_slot);
        dev->cap_bufs[i].length = frame_size;
    }
    return 0;
}

static int is_video_path(const char *path) {
    if (path == PNIX_NULL) return 0;
    const char *prefix_video = "/dev/video";
    int index = 0;
    while (prefix_video[index] != '\0') {
        if (path[index] != prefix_video[index]) {
            /* Also accept an explicit friendly node name used by manual launches. */
            const char *alias = "/dev/pnix-video";
            int alias_index = 0;
            while (alias[alias_index] != '\0') {
                if (path[alias_index] != alias[alias_index]) return 0;
                alias_index++;
            }
            return path[alias_index] != '\0';
        }
        index++;
    }
    return path[index] != '\0';
}

static int open_virtual_device(void) {
    int sock = connect_host(PNIX_NULL, 0);
    if (sock < 0) {
        pnix_log("video bridge connect failed");
        pnix_errno = ENODEV;
        return -1;
    }
    long wake_result = syscall(PNIX_SYS_eventfd2, 0, PNIX_EFD_NONBLOCK | PNIX_EFD_CLOEXEC);
    if (wake_result < 0 || wake_result >= PNIX_MAX_DEVS) {
        if (wake_result >= 0) syscall(PNIX_SYS_close, wake_result);
        syscall(PNIX_SYS_close, sock);
        pnix_errno = ENOMEM;
        return -1;
    }
    int wake_fd = (int)wake_result;
    PnixDev *dev = (PnixDev *)malloc(sizeof(PnixDev));
    if (dev == PNIX_NULL) {
        syscall(PNIX_SYS_close, wake_fd);
        syscall(PNIX_SYS_close, sock);
        pnix_errno = ENOMEM;
        return -1;
    }
    memset(dev, 0, sizeof(PnixDev));
    dev->fd = wake_fd;
    dev->sock = sock;
    dev->memfd = -1;
    dev->out_fourcc = v4l2_fourcc('H', '2', '6', '4');
    dev->out_width = 1920;
    dev->out_height = 1080;
    dev->cap_width = 1920;
    dev->cap_height = 1080;
    dev->cap_fourcc = V4L2_PIX_FMT_NV12;
    if (pthread_create(&dev->reader_thread, PNIX_NULL, reader_main, dev) != 0) {
        syscall(PNIX_SYS_close, wake_fd);
        syscall(PNIX_SYS_close, sock);
        free(dev);
        pnix_errno = ENOMEM;
        return -1;
    }
    dev->reader_started = 1;
    pthread_detach(dev->reader_thread);

    spin_lock(&g_devs_lock);
    if (g_devs[wake_fd] != PNIX_NULL) {
        spin_unlock(&g_devs_lock);
        dev->closing = 1;
        syscall(PNIX_SYS_shutdown, sock, PNIX_SHUT_RDWR);
        syscall(PNIX_SYS_close, wake_fd);
        syscall(PNIX_SYS_close, sock);
        pnix_errno = EBUSY;
        return -1;
    }
    g_devs[wake_fd] = dev;
    spin_unlock(&g_devs_lock);
    pnix_log("virtual V4L2 decoder opened");
    return wake_fd;
}

static int open_common(int dirfd, const char *path, int flags, int mode, int is_at) {
    if (path == PNIX_NULL) {
        pnix_errno = EINVAL;
        return -1;
    }
    if (is_video_path(path)) return open_virtual_device();
    long result;
    if (is_at) {
        result = syscall(PNIX_SYS_openat, dirfd, path, flags, mode);
    } else {
        result = syscall(PNIX_SYS_openat, PNIX_AT_FDCWD, path, flags, mode);
    }
    if (result < 0 && result >= -4095) {
        pnix_errno = (int)(-result);
        return -1;
    }
    return (int)result;
}

int open(const char *path, int flags, ...) {
    int mode = 0;
    if (flags & PNIX_O_CREAT) {
        va_list ap;
        __builtin_va_start(ap, flags);
        mode = __builtin_va_arg(ap, int);
        __builtin_va_end(ap);
    }
    return open_common(PNIX_AT_FDCWD, path, flags, mode, 0);
}

int open64(const char *path, int flags, ...) {
    int mode = 0;
    if (flags & PNIX_O_CREAT) {
        va_list ap;
        __builtin_va_start(ap, flags);
        mode = __builtin_va_arg(ap, int);
        __builtin_va_end(ap);
    }
    return open_common(PNIX_AT_FDCWD, path, flags, mode, 0);
}

int openat(int dirfd, const char *path, int flags, ...) {
    int mode = 0;
    if (flags & PNIX_O_CREAT) {
        va_list ap;
        __builtin_va_start(ap, flags);
        mode = __builtin_va_arg(ap, int);
        __builtin_va_end(ap);
    }
    return open_common(dirfd, path, flags, mode, 1);
}

int openat64(int dirfd, const char *path, int flags, ...) {
    int mode = 0;
    if (flags & PNIX_O_CREAT) {
        va_list ap;
        __builtin_va_start(ap, flags);
        mode = __builtin_va_arg(ap, int);
        __builtin_va_end(ap);
    }
    return open_common(dirfd, path, flags, mode, 1);
}

int __open_2(const char *path, int flags) {
    return open_common(PNIX_AT_FDCWD, path, flags, 0, 0);
}

int __open64_2(const char *path, int flags) {
    return open_common(PNIX_AT_FDCWD, path, flags, 0, 0);
}

int __openat_2(int dirfd, const char *path, int flags) {
    return open_common(dirfd, path, flags, 0, 1);
}

int close(int fd) {
    PnixDev *dev = PNIX_NULL;
    if (fd >= 0 && fd < PNIX_MAX_DEVS) {
        spin_lock(&g_devs_lock);
        dev = g_devs[fd];
        if (dev != PNIX_NULL) g_devs[fd] = PNIX_NULL;
        spin_unlock(&g_devs_lock);
    }
    if (dev != PNIX_NULL) {
        dev->closing = 1;
        spin_lock(&dev->lock);
        free_pending_locked(dev);
        spin_unlock(&dev->lock);
        syscall(PNIX_SYS_shutdown, dev->sock, PNIX_SHUT_RDWR);
        if (dev->memfd >= 0) {
            syscall(PNIX_SYS_close, dev->memfd);
            dev->memfd = -1;
        }
    }
    long result = syscall(PNIX_SYS_close, fd);
    if (result < 0 && result >= -4095) {
        pnix_errno = (int)(-result);
        return -1;
    }
    return 0;
}

static int queue_available(PnixDev *dev) {
    for (int i = 0; i < dev->out_count; i++) {
        if (dev->out_bufs[i].state == PNIX_BUF_DONE) return 1;
    }
    for (int i = 0; i < dev->cap_count; i++) {
        if (dev->cap_bufs[i].state == PNIX_BUF_DONE) return 1;
    }
    return 0;
}

struct pnix_pollfd_copy {
    struct pnix_pollfd *entries;
    int *virtual_index;
};

int poll(struct pnix_pollfd *fds, unsigned long nfds, int timeout) {
    if (nfds == 0) {
        struct pnix_timespec ts;
        ts.tv_sec = timeout / 1000;
        ts.tv_nsec = (long)(timeout % 1000) * 1000000L;
        long result = syscall(
            PNIX_SYS_ppoll, PNIX_NULL, 0, timeout < 0 ? PNIX_NULL : &ts, PNIX_NULL, 8);
        return raw_result(result);
    }
    struct pnix_pollfd *copy = (struct pnix_pollfd *)malloc(sizeof(struct pnix_pollfd) * nfds);
    int *virtual_idx = (int *)malloc(sizeof(int) * nfds);
    if (copy == PNIX_NULL || virtual_idx == PNIX_NULL) {
        free(copy);
        free(virtual_idx);
        pnix_errno = ENOMEM;
        return -1;
    }
    int has_virtual = 0;
    for (unsigned long i = 0; i < nfds; i++) {
        virtual_idx[i] = -1;
        PnixDev *dev = lookup_dev(fds[i].fd);
        if (dev != PNIX_NULL) {
            virtual_idx[i] = i;
            has_virtual = 1;
            /* Drain stale wake notifications, then check real queue state. */
            unsigned long long value;
            syscall(PNIX_SYS_read, dev->fd, &value, sizeof(value));
            spin_lock(&dev->lock);
            int ready = queue_available(dev);
            spin_unlock(&dev->lock);
            if (ready) {
                for (unsigned long j = 0; j < nfds; j++) {
                    PnixDev *other = lookup_dev(fds[j].fd);
                    if (other != PNIX_NULL) {
                        spin_lock(&other->lock);
                        int other_ready = queue_available(other);
                        spin_unlock(&other->lock);
                        fds[j].revents = other_ready ? (short)(fds[j].events & PNIX_POLLIN) : 0;
                    } else {
                        struct pnix_pollfd probe = {fds[j].fd, fds[j].events, 0};
                        struct pnix_timespec zero = {0, 0};
                        syscall(PNIX_SYS_ppoll, &probe, 1, &zero, PNIX_NULL, 8);
                        fds[j].revents = probe.revents;
                    }
                    if (fds[j].revents != 0) has_virtual |= 2;
                }
                free(copy);
                free(virtual_idx);
                return has_virtual & 2 ? 1 : 0;
            }
            copy[i].fd = dev->fd;
            copy[i].events = PNIX_POLLIN;
            copy[i].revents = 0;
        } else {
            copy[i].fd = fds[i].fd;
            copy[i].events = fds[i].events;
            copy[i].revents = 0;
        }
    }
    struct pnix_timespec ts;
    struct pnix_timespec *ts_ptr = PNIX_NULL;
    if (timeout >= 0) {
        ts.tv_sec = timeout / 1000;
        ts.tv_nsec = (long)(timeout % 1000) * 1000000L;
        ts_ptr = &ts;
    }
    long result = syscall(PNIX_SYS_ppoll, copy, nfds, ts_ptr, PNIX_NULL, 8);
    if (result < 0 && result >= -4095) {
        pnix_errno = (int)(-result);
        free(copy);
        free(virtual_idx);
        return -1;
    }
    int ready_count = 0;
    for (unsigned long i = 0; i < nfds; i++) {
        if (virtual_idx[i] >= 0) {
            PnixDev *dev = lookup_dev(fds[i].fd);
            if (dev == PNIX_NULL) {
                fds[i].revents = PNIX_POLLNVAL;
            } else {
                unsigned long long value;
                syscall(PNIX_SYS_read, dev->fd, &value, sizeof(value));
                spin_lock(&dev->lock);
                int ready = queue_available(dev);
                spin_unlock(&dev->lock);
                fds[i].revents = (short)(ready ? (fds[i].events & PNIX_POLLIN) : 0);
                if (dev->closing || dev->disconnected) fds[i].revents |= PNIX_POLLHUP;
            }
        } else {
            fds[i].revents = copy[i].revents;
        }
        if (fds[i].revents != 0) ready_count++;
    }
    free(copy);
    free(virtual_idx);
    return ready_count;
}

void *mmap(void *address, pnix_size_t length, int prot, int flags, int fd, pnix_off_t offset) {
    PnixDev *dev = lookup_dev(fd);
    int map_fd = fd;
    if (dev != PNIX_NULL) {
        if (dev->memfd < 0 || offset < 0 || (unsigned long)offset + length > dev->pool_size) {
            pnix_errno = EINVAL;
            return PNIX_MAP_FAILED;
        }
        map_fd = dev->memfd;
    }
    long result = syscall(PNIX_SYS_mmap, address, length, prot, flags, map_fd, offset);
    if (result < 0 && result >= -4095) {
        pnix_errno = (int)(-result);
        return PNIX_MAP_FAILED;
    }
    return (void *)result;
}

void *mmap64(void *address, pnix_size_t length, int prot, int flags, int fd, pnix_off_t offset) {
    return mmap(address, length, prot, flags, fd, offset);
}

static int buffer_for(PnixDev *dev, unsigned int type, unsigned int index, PnixBuf **out, int *is_output) {
    if (type == V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE) {
        if ((int)index < 0 || (int)index >= dev->out_count) return -1;
        *out = &dev->out_bufs[index];
        *is_output = 1;
        return 0;
    }
    if (type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE) {
        if ((int)index < 0 || (int)index >= dev->cap_count) return -1;
        *out = &dev->cap_bufs[index];
        *is_output = 0;
        return 0;
    }
    return -1;
}

static unsigned int codec_id_for_fourcc(unsigned int fourcc) {
    if (fourcc == v4l2_fourcc('H', '2', '6', '4')) return 1;
    if (fourcc == v4l2_fourcc('H', 'E', 'V', 'C')) return 2;
    if (fourcc == v4l2_fourcc('V', 'P', '9', '0')) return 3;
    if (fourcc == v4l2_fourcc('A', 'V', '1', '0')) return 4;
    return 0;
}

static int fill_output_format(PnixDev *dev, struct v4l2_format *format) {
    struct v4l2_pix_format_mplane *pix = &format->fmt.pix_mp;
    pix->width = dev->out_width > 0 ? dev->out_width : 1920;
    pix->height = dev->out_height > 0 ? dev->out_height : 1080;
    pix->pixelformat = dev->out_fourcc > 0 ? dev->out_fourcc : v4l2_fourcc('H', '2', '6', '4');
    pix->field = V4L2_FIELD_NONE;
    pix->colorspace = V4L2_COLORSPACE_REC709;
    pix->num_planes = 1;
    pix->plane_fmt[0].sizeimage = PNIX_MAX_FRAME_BYTES;
    pix->plane_fmt[0].bytesperline = 0;
    return 0;
}

static int fill_capture_format(PnixDev *dev, struct v4l2_format *format) {
    struct v4l2_pix_format_mplane *pix = &format->fmt.pix_mp;
    unsigned int width = dev->cap_width > 0 ? dev->cap_width : (dev->out_width > 0 ? dev->out_width : 1920);
    unsigned int height = dev->cap_height > 0 ? dev->cap_height : (dev->out_height > 0 ? dev->out_height : 1080);
    width = (width + 1U) & ~1U;
    height = (height + 1U) & ~1U;
    pix->width = width;
    pix->height = height;
    pix->pixelformat = V4L2_PIX_FMT_NV12;
    pix->field = V4L2_FIELD_NONE;
    pix->colorspace = V4L2_COLORSPACE_REC709;
    pix->num_planes = 1;
    pix->plane_fmt[0].sizeimage = width * height * 3 / 2;
    pix->plane_fmt[0].bytesperline = width;
    return 0;
}

static void copy_description(char *destination, const char *source) {
    int index = 0;
    while (source[index] != '\0' && index < 31) {
        destination[index] = source[index];
        index++;
    }
    destination[index] = '\0';
}

static int handle_ioctl(PnixDev *dev, unsigned long request, void *argument) {
    if (request == VIDIOC_QUERYCAP) {
        struct v4l2_capability *capability = (struct v4l2_capability *)argument;
        if (capability == PNIX_NULL) return -EINVAL;
        memset(capability, 0, sizeof(*capability));
        copy_description((char *)capability->driver, "pnix_v4l2");
        copy_description((char *)capability->card, "Pnixgene MediaCodec Decoder");
        copy_description((char *)capability->bus_info, "loopback:47619");
        capability->version = 1;
        capability->capabilities =
            V4L2_CAP_VIDEO_M2M_MPLANE | V4L2_CAP_STREAMING | V4L2_CAP_DEVICE_CAPS;
        capability->device_caps = V4L2_CAP_VIDEO_M2M_MPLANE | V4L2_CAP_STREAMING;
        return 0;
    }
    if (request == VIDIOC_ENUM_FMT) {
        struct v4l2_fmtdesc *description = (struct v4l2_fmtdesc *)argument;
        if (description == PNIX_NULL) return -EINVAL;
        if (description->type == V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE) {
            static const struct {
                unsigned int fourcc;
                const char *name;
            } output_formats[] = {
                {v4l2_fourcc('H', '2', '6', '4'), "H.264"},
                {v4l2_fourcc('H', 'E', 'V', 'C'), "HEVC"},
                {v4l2_fourcc('V', 'P', '9', '0'), "VP9"},
                {v4l2_fourcc('A', 'V', '1', '0'), "AV1"},
            };
            if (description->index >= 4) return -EINVAL;
            description->pixelformat = output_formats[description->index].fourcc;
            description->flags = V4L2_FMT_FLAG_COMPRESSED;
            copy_description((char *)description->description, output_formats[description->index].name);
            return 0;
        }
        if (description->type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE) {
            if (description->index > 0) return -EINVAL;
            description->pixelformat = V4L2_PIX_FMT_NV12;
            description->flags = 0;
            copy_description((char *)description->description, "NV12");
            return 0;
        }
        return -EINVAL;
    }
    if (request == VIDIOC_G_FMT) {
        struct v4l2_format *format = (struct v4l2_format *)argument;
        if (format == PNIX_NULL) return -EINVAL;
        if (format->type == V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE) return fill_output_format(dev, format);
        if (format->type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE) return fill_capture_format(dev, format);
        return -EINVAL;
    }
    if (request == VIDIOC_S_FMT || request == VIDIOC_TRY_FMT) {
        struct v4l2_format *format = (struct v4l2_format *)argument;
        if (format == PNIX_NULL) return -EINVAL;
        int apply = request == VIDIOC_S_FMT;
        if (format->type == V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE) {
            struct v4l2_pix_format_mplane *pix = &format->fmt.pix_mp;
            unsigned int fourcc = pix->pixelformat;
            if (codec_id_for_fourcc(fourcc) == 0) {
                fourcc = dev->out_fourcc > 0 ? dev->out_fourcc : v4l2_fourcc('H', '2', '6', '4');
            }
            unsigned int width = pix->width > 0 ? (pix->width & ~1U) : (dev->out_width > 0 ? dev->out_width : 1920);
            unsigned int height = pix->height > 0 ? (pix->height & ~1U) : (dev->out_height > 0 ? dev->out_height : 1080);
            if (width < 16) width = 16;
            if (height < 16) height = 16;
            if (width > 8192) width = 8192;
            if (height > 8192) height = 8192;
            if (apply) {
                dev->out_fourcc = fourcc;
                dev->out_width = width;
                dev->out_height = height;
                if (dev->cap_width == 0 || dev->cap_height == 0) {
                    dev->cap_width = width;
                    dev->cap_height = height;
                }
            }
            pix->pixelformat = fourcc;
            pix->width = width;
            pix->height = height;
            pix->field = V4L2_FIELD_NONE;
            pix->num_planes = 1;
            pix->plane_fmt[0].sizeimage = PNIX_MAX_FRAME_BYTES;
            pix->plane_fmt[0].bytesperline = 0;
            return 0;
        }
        if (format->type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE) {
            struct v4l2_pix_format_mplane *pix = &format->fmt.pix_mp;
            unsigned int width = pix->width > 0 ? (pix->width + 1U) & ~1U : (dev->out_width > 0 ? dev->out_width : 1920);
            unsigned int height = pix->height > 0 ? (pix->height + 1U) & ~1U : (dev->out_height > 0 ? dev->out_height : 1080);
            if (width < 16) width = 16;
            if (height < 16) height = 16;
            if (width > 8192) width = 8192;
            if (height > 8192) height = 8192;
            if (apply) {
                dev->cap_width = width;
                dev->cap_height = height;
                dev->cap_fourcc = V4L2_PIX_FMT_NV12;
                if (ensure_pool(dev) < 0) return -ENOMEM;
            }
            pix->pixelformat = V4L2_PIX_FMT_NV12;
            pix->width = width;
            pix->height = height;
            pix->field = V4L2_FIELD_NONE;
            pix->num_planes = 1;
            pix->plane_fmt[0].sizeimage = width * height * 3 / 2;
            pix->plane_fmt[0].bytesperline = width;
            return 0;
        }
        return -EINVAL;
    }
    if (request == VIDIOC_ENUM_FRAMESIZES) {
        struct v4l2_frmsizeenum *sizes = (struct v4l2_frmsizeenum *)argument;
        if (sizes == PNIX_NULL) return -EINVAL;
        if (sizes->index > 0) return -EINVAL;
        if (sizes->pixel_format != V4L2_PIX_FMT_NV12 &&
            codec_id_for_fourcc(sizes->pixel_format) == 0) {
            return -EINVAL;
        }
        sizes->type = V4L2_FRMSIZE_TYPE_STEPWISE;
        sizes->stepwise.min_width = 16;
        sizes->stepwise.max_width = 4096;
        sizes->stepwise.step_width = 2;
        sizes->stepwise.min_height = 16;
        sizes->stepwise.max_height = 4096;
        sizes->stepwise.step_height = 2;
        return 0;
    }
    if (request == VIDIOC_ENUM_FRAMEINTERVALS) {
        struct v4l2_frmivalenum *intervals = (struct v4l2_frmivalenum *)argument;
        if (intervals == PNIX_NULL) return -EINVAL;
        if (intervals->index > 1) return -EINVAL;
        intervals->type = V4L2_FRMIVAL_TYPE_DISCRETE;
        intervals->discrete.numerator = 1;
        intervals->discrete.denominator = intervals->index == 0 ? 30 : 60;
        return 0;
    }
    if (request == VIDIOC_G_PARM || request == VIDIOC_S_PARM) {
        struct v4l2_streamparm *parameters = (struct v4l2_streamparm *)argument;
        if (parameters == PNIX_NULL) return -EINVAL;
        if (parameters->type != V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE &&
            parameters->type != V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE) {
            return -EINVAL;
        }
        if (request == VIDIOC_S_PARM && parameters->parm.capture.timeperframe.denominator == 0) {
            parameters->parm.capture.timeperframe.numerator = 1;
            parameters->parm.capture.timeperframe.denominator = 30;
        }
        if (request == VIDIOC_G_PARM) {
            parameters->parm.capture.timeperframe.numerator = 1;
            parameters->parm.capture.timeperframe.denominator = 30;
        }
        parameters->parm.capture.capability = V4L2_CAP_TIMEPERFRAME;
        return 0;
    }
    if (request == VIDIOC_REQBUFS) {
        struct v4l2_requestbuffers *request_buffers = (struct v4l2_requestbuffers *)argument;
        if (request_buffers == PNIX_NULL) return -EINVAL;
        if (request_buffers->memory != V4L2_MEMORY_MMAP) return -EINVAL;
        unsigned int count = request_buffers->count;
        if (count > PNIX_MAX_BUFS) count = PNIX_MAX_BUFS;
        if (ensure_pool(dev) < 0) return -ENOMEM;
        if (request_buffers->type == V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE) {
            dev->out_count = (int)count;
            for (int i = 0; i < PNIX_MAX_BUFS; i++) dev->out_bufs[i].state = PNIX_BUF_IDLE;
        } else if (request_buffers->type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE) {
            dev->cap_count = (int)count;
            for (int i = 0; i < PNIX_MAX_BUFS; i++) dev->cap_bufs[i].state = PNIX_BUF_IDLE;
        } else {
            return -EINVAL;
        }
        request_buffers->count = count;
        return 0;
    }
    if (request == VIDIOC_QUERYBUF) {
        struct v4l2_buffer *buffer = (struct v4l2_buffer *)argument;
        if (buffer == PNIX_NULL) return -EINVAL;
        PnixBuf *slot = PNIX_NULL;
        int is_output = 0;
        if (buffer_for(dev, buffer->type, buffer->index, &slot, &is_output) < 0) return -EINVAL;
        if (ensure_pool(dev) < 0) return -ENOMEM;
        if (buffer->m.planes == PNIX_NULL) return -EINVAL;
        buffer->memory = V4L2_MEMORY_MMAP;
        buffer->length = 1;
        buffer->m.planes[0].length = is_output ? PNIX_MAX_FRAME_BYTES : dev->cap_bufs[buffer->index].length;
        buffer->m.planes[0].bytesused = 0;
        buffer->m.planes[0].data_offset = 0;
        buffer->m.planes[0].m.mem_offset = slot->offset;
        buffer->flags = 0;
        buffer->field = V4L2_FIELD_NONE;
        return 0;
    }
    if (request == VIDIOC_QBUF) {
        struct v4l2_buffer *buffer = (struct v4l2_buffer *)argument;
        if (buffer == PNIX_NULL) return -EINVAL;
        PnixBuf *slot = PNIX_NULL;
        int is_output = 0;
        if (buffer_for(dev, buffer->type, buffer->index, &slot, &is_output) < 0) return -EINVAL;
        if (slot->state != PNIX_BUF_IDLE) return -EINVAL;
        if (is_output) {
            if (buffer->m.planes == PNIX_NULL) return -EINVAL;
            unsigned int used = buffer->m.planes[0].bytesused;
            if (used > PNIX_MAX_FRAME_BYTES) return -EINVAL;
            if (used == 0) {
                slot->bytesused = 0;
                slot->state = PNIX_BUF_DONE;
                slot->flags = V4L2_BUF_FLAG_ERROR;
                signal_wake(dev);
                return 0;
            }
            unsigned char *copy = (unsigned char *)malloc(used);
            if (copy == PNIX_NULL) return -ENOMEM;
            if (dev->pool == PNIX_NULL) {
                free(copy);
                return -EIO;
            }
            memcpy(copy, dev->pool + slot->offset, used);
            if (dev->cap_width == 0) dev->cap_width = dev->out_width;
            if (dev->cap_height == 0) dev->cap_height = dev->out_height;
            slot->bytesused = used;
            unsigned char header[24];
            for (int i = 0; i < 24; i++) header[i] = 0;
            write_u32(header + 0, PNIX_REQUEST_FRAME);
            write_u32(header + 4, codec_id_for_fourcc(dev->out_fourcc));
            write_u32(header + 8, dev->out_width);
            write_u32(header + 12, dev->out_height);
            write_u32(header + 16, used);
            write_u32(header + 20, 0);
            /* The state lock is held while sending so the app cannot DQBUF and
             * overwrite the mapped output buffer before the bytes leave the socket. */
            int failed = send_all(dev->sock, header, sizeof(header)) < 0 ||
                         send_all(dev->sock, copy, used) < 0;
            free(copy);
            slot->timestamp_us = (long long)monotonic_us();
            slot->flags = failed ? V4L2_BUF_FLAG_ERROR : 0;
            slot->state = PNIX_BUF_DONE;
            if (failed) {
                dev->error = 1;
                dev->disconnected = 1;
            }
            signal_wake(dev);
            return 0;
        }
        /* Capture buffer queued: deliver an already-decoded frame when available. */
        slot->bytesused = 0;
        slot->timestamp_us = (long long)monotonic_us();
        slot->sequence = 0;
        slot->flags = 0;
        slot->state = PNIX_BUF_QUEUED;
        PnixPending *pending = dev->pending_head;
        if (pending != PNIX_NULL && dev->pool != PNIX_NULL && pending->size <= slot->length) {
            memcpy(dev->pool + slot->offset, pending->data, pending->size);
            slot->bytesused = pending->size;
            slot->timestamp_us = (long long)monotonic_us();
            slot->sequence = (unsigned int)dev->capture_sequence++;
            slot->state = PNIX_BUF_DONE;
            dev->pending_head = pending->next;
            if (dev->pending_head == PNIX_NULL) dev->pending_tail = PNIX_NULL;
            dev->pending_count--;
            free(pending->data);
            free(pending);
            signal_wake(dev);
        }
        return 0;
    }
    if (request == VIDIOC_DQBUF) {
        struct v4l2_buffer *buffer = (struct v4l2_buffer *)argument;
        if (buffer == PNIX_NULL) return -EINVAL;
        if (buffer->type != V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE &&
            buffer->type != V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE) {
            return -EINVAL;
        }
        int is_output = buffer->type == V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE;
        int count = is_output ? dev->out_count : dev->cap_count;
        PnixBuf *array = is_output ? dev->out_bufs : dev->cap_bufs;
        PnixBuf *slot = PNIX_NULL;
        for (int i = 0; i < count; i++) {
            if (array[i].state == PNIX_BUF_DONE) {
                slot = &array[i];
                buffer->index = (unsigned int)i;
                break;
            }
        }
        if (slot == PNIX_NULL) {
            return -EAGAIN;
        }
        buffer->memory = V4L2_MEMORY_MMAP;
        buffer->length = 1;
        buffer->bytesused = slot->bytesused;
        if (buffer->m.planes != PNIX_NULL) {
            buffer->m.planes[0].bytesused = slot->bytesused;
            buffer->m.planes[0].length = is_output ? PNIX_MAX_FRAME_BYTES : slot->length;
            buffer->m.planes[0].data_offset = 0;
        }
        buffer->flags = slot->flags;
        buffer->sequence = slot->sequence;
        buffer->field = V4L2_FIELD_NONE;
        buffer->timestamp.tv_sec = (long)(slot->timestamp_us / 1000000LL);
        buffer->timestamp.tv_usec = (long)(slot->timestamp_us % 1000000LL);
        slot->state = PNIX_BUF_IDLE;
        return 0;
    }
    if (request == VIDIOC_STREAMON || request == VIDIOC_STREAMOFF) {
        int *type = (int *)argument;
        if (type == PNIX_NULL) return -EINVAL;
        int on = request == VIDIOC_STREAMON;
        if (*type == V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE) {
            dev->streaming_out = on;
        } else if (*type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE) {
            dev->streaming_cap = on;
            if (!on) {
                free_pending_locked(dev);
                for (int i = 0; i < dev->cap_count; i++) {
                    if (dev->cap_bufs[i].state == PNIX_BUF_QUEUED) dev->cap_bufs[i].state = PNIX_BUF_IDLE;
                }
            }
        } else {
            return -EINVAL;
        }
        if (!on) {
            spin_lock(&dev->send_lock);
            unsigned char header[24];
            for (int i = 0; i < 24; i++) header[i] = 0;
            write_u32(header + 0, PNIX_REQUEST_FLUSH);
            send_all(dev->sock, header, sizeof(header));
            spin_unlock(&dev->send_lock);
        }
        return 0;
    }
    if (request == VIDIOC_G_CTRL || request == VIDIOC_S_CTRL ||
        request == VIDIOC_G_EXT_CTRLS || request == VIDIOC_S_EXT_CTRLS ||
        request == VIDIOC_TRY_EXT_CTRLS) {
        if (request == VIDIOC_G_CTRL) {
            struct v4l2_control *control = (struct v4l2_control *)argument;
            if (control != PNIX_NULL) control->value = 0;
        } else if (request == VIDIOC_G_EXT_CTRLS) {
            struct v4l2_ext_controls *controls = (struct v4l2_ext_controls *)argument;
            if (controls != PNIX_NULL && controls->controls != PNIX_NULL) {
                for (unsigned int i = 0; i < controls->count; i++) controls->controls[i].value = 0;
            }
        }
        return 0;
    }
    if (request == VIDIOC_QUERYCTRL || request == VIDIOC_QUERY_EXT_CTRLS) return -EINVAL;
    if (request == VIDIOC_SUBSCRIBE_EVENT || request == VIDIOC_UNSUBSCRIBE_EVENT) return 0;
    if (request == VIDIOC_DQEVENT) return -EAGAIN;
    if (request == VIDIOC_G_SELECTION || request == VIDIOC_S_SELECTION ||
        request == VIDIOC_G_CROP || request == VIDIOC_S_CROP) {
        return -ENOTTY;
    }
    return -ENOTTY;
}

int ioctl(int fd, unsigned long request, ...) {
    PnixDev *dev = lookup_dev(fd);
    if (dev == PNIX_NULL) {
        void *argument = PNIX_NULL;
        va_list ap;
        __builtin_va_start(ap, request);
        argument = __builtin_va_arg(ap, void *);
        __builtin_va_end(ap);
        long result = syscall(PNIX_SYS_ioctl, fd, request, argument);
        if (result < 0 && result >= -4095) {
            pnix_errno = (int)(-result);
            return -1;
        }
        return (int)result;
    }
    void *argument = PNIX_NULL;
    va_list ap;
    __builtin_va_start(ap, request);
    argument = __builtin_va_arg(ap, void *);
    __builtin_va_end(ap);
    spin_lock(&dev->lock);
    if (dev->closing) {
        spin_unlock(&dev->lock);
        pnix_errno = EBADF;
        return -1;
    }
    int result = handle_ioctl(dev, request, argument);
    spin_unlock(&dev->lock);
    if (result < 0 && result > -4096) {
        pnix_errno = -result;
        return -1;
    }
    return result;
}
