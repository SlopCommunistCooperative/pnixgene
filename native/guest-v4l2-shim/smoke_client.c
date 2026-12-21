/*
 * Smoke-test guest payload for libpnix_v4l2.so. Built as a freestanding shared object
 * (no libc DT_NEEDED) and preloaded after the shim; its constructor drives a real V4L2
 * M2M decode of /tmp/pnix-smoke.h264 and prints observable frame results.
 */
#include <linux/videodev2.h>

typedef __builtin_va_list va_list;
typedef unsigned long u64;
typedef long i64;

extern int open(const char *path, int flags, ...);
extern int close(int fd);
extern long read(int fd, void *buffer, unsigned long count);
extern long write(int fd, const void *buffer, unsigned long count);
extern int ioctl(int fd, unsigned long request, ...);
extern void *mmap(void *address, unsigned long length, int prot, int flags, int fd, long offset);
extern int poll(void *fds, unsigned long nfds, int timeout);
extern int *__errno_location(void);
#define errno (*__errno_location())
extern void *malloc(u64 size);

#define PNIX_O_RDONLY 0
#define PNIX_O_RDWR 2
#define PNIX_PROT_READ 1
#define PNIX_PROT_WRITE 2
#define PNIX_MAP_SHARED 1
#define PNIX_POLLIN 1
#define PNIX_EAGAIN 11

struct smoke_pollfd {
    int fd;
    short events;
    short revents;
};

static void put(const char *text) {
    u64 length = 0;
    while (text[length] != '\0') length++;
    write(1, text, length);
}

static void put_i64(i64 value) {
    char buffer[32];
    int cursor = 0;
    if (value < 0) {
        write(1, "-", 1);
        value = -value;
    }
    if (value == 0) {
        write(1, "0", 1);
        return;
    }
    while (value > 0 && cursor < 31) {
        buffer[cursor++] = (char)('0' + (value % 10));
        value /= 10;
    }
    while (cursor > 0) write(1, &buffer[--cursor], 1);
}

static void put_hex(u64 value) {
    static const char digits[] = "0123456789abcdef";
    char buffer[18];
    buffer[0] = '0';
    buffer[1] = 'x';
    for (int i = 0; i < 16; i++) buffer[2 + i] = digits[(value >> (60 - i * 4)) & 0xf];
    write(1, buffer, 18);
}

static void init_buffer(struct v4l2_buffer *buffer, struct v4l2_plane *plane,
                        unsigned int type, unsigned int index) {
    unsigned char *raw = (unsigned char *)buffer;
    for (unsigned long i = 0; i < sizeof(*buffer); i++) raw[i] = 0;
    buffer->type = type;
    buffer->memory = V4L2_MEMORY_MMAP;
    buffer->index = index;
    buffer->length = 1;
    buffer->m.planes = plane;
}

static int find_start_code(const unsigned char *data, u64 size, u64 from, u64 *position, int *prefix) {
    for (u64 index = from; index + 3 <= size; index++) {
        if (data[index] == 0 && data[index + 1] == 0) {
            if (data[index + 2] == 1) {
                *position = index;
                *prefix = 3;
                return 1;
            }
            if (index + 4 <= size && data[index + 2] == 0 && data[index + 3] == 1) {
                *position = index;
                *prefix = 4;
                return 1;
            }
        }
    }
    return 0;
}

static int parse_access_units(const unsigned char *data, u64 size, u64 *starts, u64 *ends, int max) {
    int count = 0;
    u64 cursor = 0;
    u64 au_start = 0;
    int have_au = 0;
    while (cursor + 3 < size) {
        u64 start = 0;
        int prefix = 0;
        if (!find_start_code(data, size, cursor, &start, &prefix)) break;
        u64 nal_start = start + (u64)prefix;
        if (nal_start >= size) break;
        u64 next_start = 0;
        int next_prefix = 0;
        u64 nal_end = size;
        if (find_start_code(data, size, nal_start + 1, &next_start, &next_prefix)) nal_end = next_start;
        int nal_type = data[nal_start] & 0x1f;
        if (!have_au) {
            au_start = start;
            have_au = 1;
        }
        if (nal_type == 1 || nal_type == 5) {
            if (count < max) {
                starts[count] = au_start;
                ends[count] = nal_end;
                count++;
            }
            have_au = 0;
        }
        cursor = nal_end;
    }
    return count;
}

static int wait_ready(int fd, int timeout_ms) {
    struct smoke_pollfd pfd;
    pfd.fd = fd;
    pfd.events = PNIX_POLLIN;
    pfd.revents = 0;
    int result = poll(&pfd, 1, timeout_ms);
    return result > 0 && (pfd.revents & PNIX_POLLIN);
}

static unsigned char file_buffer[131072];
static u64 au_starts[8];
static u64 au_ends[8];

__attribute__((constructor)) static void pnix_smoke_run(void) {
    put("\n[pnix-smoke] start\n");
    int device = open("/dev/video0", PNIX_O_RDWR | 04000 /* O_CLOEXEC dotless uses default */);
    if (device < 0) {
        put("[pnix-smoke] open failed errno=");
        put_i64(errno);
        put("\n");
        return;
    }
    put("[pnix-smoke] opened virtual decoder fd=");
    put_i64(device);
    put("\n");

    struct v4l2_capability capability;
    unsigned char *cap_raw = (unsigned char *)&capability;
    for (unsigned long i = 0; i < sizeof(capability); i++) cap_raw[i] = 0;
    if (ioctl(device, VIDIOC_QUERYCAP, &capability) < 0) {
        put("[pnix-smoke] QUERYCAP failed errno=");
        put_i64(errno);
        put("\n");
        close(device);
        return;
    }
    put("[pnix-smoke] driver=");
    put((const char *)capability.driver);
    put(" card=");
    put((const char *)capability.card);
    put(" caps=");
    put_hex(capability.capabilities);
    put("\n");
    if ((capability.device_caps & V4L2_CAP_VIDEO_M2M_MPLANE) == 0 ||
        (capability.device_caps & V4L2_CAP_STREAMING) == 0) {
        put("[pnix-smoke] missing M2M_MPLANE/STREAMING caps\n");
        close(device);
        return;
    }

    struct v4l2_fmtdesc format_desc;
    unsigned long long_raw = 0;
    for (unsigned long i = 0; i < sizeof(format_desc); i++) ((unsigned char *)&format_desc)[i] = 0;
    format_desc.index = 0;
    format_desc.type = V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE;
    if (ioctl(device, VIDIOC_ENUM_FMT, &format_desc) == 0) {
        put("[pnix-smoke] fmt[0]=");
        put((const char *)format_desc.description);
        put("\n");
    } else {
        put("[pnix-smoke] ENUM_FMT failed exit\n");
        close(device);
        return;
    }
    (void)long_raw;

    struct v4l2_format output_format;
    for (unsigned long i = 0; i < sizeof(output_format); i++) ((unsigned char *)&output_format)[i] = 0;
    output_format.type = V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE;
    output_format.fmt.pix_mp.width = 128;
    output_format.fmt.pix_mp.height = 96;
    output_format.fmt.pix_mp.pixelformat = v4l2_fourcc('H', '2', '6', '4');
    output_format.fmt.pix_mp.num_planes = 1;
    if (ioctl(device, VIDIOC_S_FMT, &output_format) < 0) {
        put("[pnix-smoke] S_FMT output failed errno=");
        put_i64(errno);
        put("\n");
        close(device);
        return;
    }
    unsigned int width = output_format.fmt.pix_mp.width;
    unsigned int height = output_format.fmt.pix_mp.height;
    put("[pnix-smoke] output fmt ");
    put_i64(width);
    put("x");
    put_i64(height);
    put("\n");

    struct v4l2_format capture_format;
    for (unsigned long i = 0; i < sizeof(capture_format); i++) ((unsigned char *)&capture_format)[i] = 0;
    capture_format.type = V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
    capture_format.fmt.pix_mp.width = width;
    capture_format.fmt.pix_mp.height = height;
    capture_format.fmt.pix_mp.pixelformat = V4L2_PIX_FMT_NV12;
    capture_format.fmt.pix_mp.num_planes = 1;
    if (ioctl(device, VIDIOC_S_FMT, &capture_format) < 0) {
        put("[pnix-smoke] S_FMT capture failed errno=");
        put_i64(errno);
        put("\n");
        close(device);
        return;
    }
    width = capture_format.fmt.pix_mp.width;
    height = capture_format.fmt.pix_mp.height;
    unsigned long frame_size = (unsigned long)width * (unsigned long)height * 3UL / 2UL;
    put("[pnix-smoke] capture fmt ");
    put_i64(width);
    put("x");
    put_i64(height);
    put(" nv12_size=");
    put_i64((i64)frame_size);
    put("\n");

    struct v4l2_requestbuffers request;
    for (unsigned long i = 0; i < sizeof(request); i++) ((unsigned char *)&request)[i] = 0;
    request.count = 4;
    request.type = V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE;
    request.memory = V4L2_MEMORY_MMAP;
    if (ioctl(device, VIDIOC_REQBUFS, &request) < 0) {
        put("[pnix-smoke] REQBUFS output failed errno=");
        put_i64(errno);
        put("\n");
        close(device);
        return;
    }
    unsigned int out_count = request.count;
    for (unsigned long i = 0; i < sizeof(request); i++) ((unsigned char *)&request)[i] = 0;
    request.count = 4;
    request.type = V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
    request.memory = V4L2_MEMORY_MMAP;
    if (ioctl(device, VIDIOC_REQBUFS, &request) < 0) {
        put("[pnix-smoke] REQBUFS capture failed errno=");
        put_i64(errno);
        put("\n");
        close(device);
        return;
    }
    unsigned int cap_count = request.count;
    put("[pnix-smoke] buffers out=");
    put_i64(out_count);
    put(" cap=");
    put_i64(cap_count);
    put("\n");

    struct v4l2_buffer buffer;
    struct v4l2_plane plane;
    unsigned char *out_map = (unsigned char *)-1;
    unsigned char *cap_maps[8];
    for (int i = 0; i < 8; i++) cap_maps[i] = (unsigned char *)-1;

    for (unsigned int i = 0; i < out_count; i++) {
        init_buffer(&buffer, &plane, V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE, i);
        if (ioctl(device, VIDIOC_QUERYBUF, &buffer) < 0) {
            put("[pnix-smoke] QUERYBUF output failed errno=");
            put_i64(errno);
            put("\n");
            close(device);
            return;
        }
        if (i == 0) {
            out_map = (unsigned char *)mmap((void *)0, plane.length, PNIX_PROT_READ | PNIX_PROT_WRITE,
                                            PNIX_MAP_SHARED, device, (long)plane.m.mem_offset);
            put("[pnix-smoke] output plane len=");
            put_i64((i64)plane.length);
            put(" off=");
            put_i64((i64)plane.m.mem_offset);
            put("\n");
        }
    }
    if (out_map == (unsigned char *)-1) {
        put("[pnix-smoke] mmap output failed errno=");
        put_i64(errno);
        put("\n");
        close(device);
        return;
    }
    for (unsigned int i = 0; i < cap_count; i++) {
        init_buffer(&buffer, &plane, V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE, i);
        if (ioctl(device, VIDIOC_QUERYBUF, &buffer) < 0) {
            put("[pnix-smoke] QUERYBUF capture failed errno=");
            put_i64(errno);
            put("\n");
            close(device);
            return;
        }
        cap_maps[i] = (unsigned char *)mmap((void *)0, plane.length, PNIX_PROT_READ | PNIX_PROT_WRITE,
                                             PNIX_MAP_SHARED, device, (long)plane.m.mem_offset);
        if (cap_maps[i] == (unsigned char *)-1) {
            put("[pnix-smoke] mmap capture failed errno=");
            put_i64(errno);
            put("\n");
            close(device);
            return;
        }
    }

    for (unsigned int i = 0; i < cap_count; i++) {
        init_buffer(&buffer, &plane, V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE, i);
        plane.bytesused = 0;
        if (ioctl(device, VIDIOC_QBUF, &buffer) < 0) {
            put("[pnix-smoke] initial QBUF capture failed errno=");
            put_i64(errno);
            put("\n");
            close(device);
            return;
        }
    }
    int out_type = V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE;
    int cap_type = V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
    if (ioctl(device, VIDIOC_STREAMON, &out_type) < 0 ||
        ioctl(device, VIDIOC_STREAMON, &cap_type) < 0) {
        put("[pnix-smoke] STREAMON failed errno=");
        put_i64(errno);
        put("\n");
        close(device);
        return;
    }

    int file = open("/tmp/pnix-smoke.h264", PNIX_O_RDONLY);
    if (file < 0) {
        put("[pnix-smoke] open h264 failed errno=");
        put_i64(errno);
        put("\n");
        return;
    }
    u64 file_size = 0;
    while (file_size < sizeof(file_buffer)) {
        long got = read(file, file_buffer + file_size, sizeof(file_buffer) - file_size);
        if (got <= 0) break;
        file_size += (u64)got;
    }
    close(file);
    put("[pnix-smoke] h264 bytes=");
    put_i64((i64)file_size);
    put("\n");
    int au_count = parse_access_units(file_buffer, file_size, au_starts, au_ends, 8);
    put("[pnix-smoke] access units=");
    put_i64(au_count);
    put("\n");
    if (au_count <= 0) return;

    int decoded = 0;
    for (int au = 0; au < au_count && au < 4; au++) {
        u64 au_size = au_ends[au] - au_starts[au];
        for (u64 i = 0; i < au_size; i++) out_map[i] = file_buffer[au_starts[au] + i];
        init_buffer(&buffer, &plane, V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE, 0);
        plane.length = 0;
        plane.bytesused = (unsigned int)au_size;
        if (ioctl(device, VIDIOC_QBUF, &buffer) < 0) {
            put("[pnix-smoke] QBUF output failed errno=");
            put_i64(errno);
            put("\n");
            break;
        }
        /* Mark input buffer error visibility. */
        init_buffer(&buffer, &plane, V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE, 0);
        if (ioctl(device, VIDIOC_DQBUF, &buffer) < 0) {
            put("[pnix-smoke] DQBUF output failed errno=");
            put_i64(errno);
            put("\n");
            break;
        }
        if ((buffer.flags & V4L2_BUF_FLAG_ERROR) != 0) {
            put("[pnix-smoke] output buffer error flags=");
            put_hex(buffer.flags);
            put("\n");
        }
        int got_frame = 0;
        for (int attempt = 0; attempt < 80; attempt++) {
            init_buffer(&buffer, &plane, V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE, 0);
            if (ioctl(device, VIDIOC_DQBUF, &buffer) == 0) {
                unsigned int index = buffer.index < 8 ? buffer.index : 0;
                unsigned char *mapped = cap_maps[index];
                if (mapped != (unsigned char *)-1 && mapped != (unsigned char *)0) {
                    unsigned int min_y = 255, max_y = 0;
                    unsigned long sum_y = 0;
                    for (unsigned long i = 0; i < (unsigned long)width * height; i++) {
                        unsigned int value = mapped[i];
                        if (value < min_y) min_y = value;
                        if (value > max_y) max_y = value;
                        sum_y += value;
                    }
                    unsigned int uv_nonzero = 0;
                    for (unsigned long i = (unsigned long)width * height; i < frame_size; i++) {
                        if (mapped[i] != 0) uv_nonzero++;
                    }
                    put("[pnix-smoke] frame ");
                    put_i64(decoded);
                    put(" idx=");
                    put_i64((i64)index);
                    put(" bytes=");
                    put_i64((i64)plane.bytesused);
                    put(" seq=");
                    put_i64((i64)buffer.sequence);
                    put(" y_min=");
                    put_i64(min_y);
                    put(" y_max=");
                    put_i64(max_y);
                    put(" y_avg_x100=");
                    put_i64((i64)(sum_y * 100UL / ((unsigned long)width * height)));
                    put(" uv_nonzero=");
                    put_i64(uv_nonzero);
                    put("\n");
                    got_frame = 1;
                    decoded++;
                }
                init_buffer(&buffer, &plane, V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE, index);
                plane.bytesused = 0;
                ioctl(device, VIDIOC_QBUF, &buffer);
                break;
            }
            if (errno != PNIX_EAGAIN) {
                put("[pnix-smoke] DQBUF capture failed errno=");
                put_i64(errno);
                put("\n");
                break;
            }
            if (!wait_ready(device, 100)) {
                if (attempt > 10) continue;
            }
        }
        if (!got_frame) put("[pnix-smoke] no capture frame for AU\n");
    }
    put("[pnix-smoke] done decoded=");
    put_i64(decoded);
    put("\n");
}
