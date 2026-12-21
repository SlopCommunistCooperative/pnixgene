/*
 * android_output.c — wlroots output implementation for Android
 *
 * Commit path:
 *   1. If the buffer came from our AHB allocator **and** ASurfaceControl is
 *      available, present it zero-copy via ASurfaceTransaction_setBuffer.
 *   2. Otherwise, fall back to CPU copy: wlr_buffer_begin_data_ptr_access →
 *      ANativeWindow_lock → memcpy row-by-row → ANativeWindow_unlockAndPost.
 *
 * Frame pacing uses a wl_event_loop timer that fires every ~16 ms (60 Hz).
 */
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <math.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <time.h>
#include <unistd.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android/surface_control.h>
#include <android/hardware_buffer.h>
#include <wayland-server-core.h>
#include <wlr/backend.h>
#include <wlr/interfaces/wlr_output.h>
#include <wlr/render/gles2.h>
#include <wlr/types/wlr_output.h>
#include <wlr/types/wlr_buffer.h>
#include <wlr/util/log.h>
#include <render/egl.h>

#include "android_backend.h"
#include "android_output.h"
#include "ahb_allocator.h"
#include <drm_fourcc.h>

#define LOG_TAG "AndroidOutput"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

/* ------------------------------------------------------------------ */
/* Forward declarations                                                */
/* ------------------------------------------------------------------ */
static bool output_test(struct wlr_output *wlr_output,
                        const struct wlr_output_state *state);
static bool output_commit(struct wlr_output *wlr_output,
                          const struct wlr_output_state *state);
static void output_destroy(struct wlr_output *wlr_output);

static const struct wlr_output_impl output_impl = {
    .set_cursor = NULL,
    .move_cursor = NULL,
    .destroy = output_destroy,
    .test = output_test,
    .commit = output_commit,
    .get_gamma_size = NULL,
    .get_cursor_formats = NULL,
    .get_cursor_sizes = NULL,
    .get_primary_formats = NULL,
};

/* ------------------------------------------------------------------ */
/* Helpers                                                             */
/* ------------------------------------------------------------------ */

/**
 * Bytes per pixel for the ANativeWindow_Buffer format returned by
 * ANativeWindow_lock.  We only support 32-bpp and 16-bpp for now.
 */
static int format_bpp(int32_t format) {
    switch (format) {
    case 1: /* WINDOW_FORMAT_RGBA_8888 */
    case 2: /* WINDOW_FORMAT_RGBX_8888 */
        return 4;
    case 4: /* WINDOW_FORMAT_RGB_565 */
        return 2;
    default:
        return 4;
    }
}

/*
 * A presented AHB buffer is kept locked until SurfaceFlinger says it may be
 * reused.  Our own GL commands rendering into the buffer are also completed
 * before submission because the transaction currently carries no explicit
 * acquire fence.
 */
struct android_present_ref {
    struct android_output *output;
    struct wlr_buffer *buffer;
};

struct android_pending_release {
    struct wlr_buffer *buffer;
    int fence_fd;
    struct android_pending_release *next;
};

struct android_fence_wait {
    struct wl_list link;
    struct wl_event_source *source;
    struct wlr_buffer *buffer;
    int fd;
};

typedef void (*set_buffer_with_release_fn)(ASurfaceTransaction *,
                                            ASurfaceControl *,
                                            AHardwareBuffer *,
                                            int,
                                            void *,
                                            ASurfaceTransaction_OnBufferRelease);

static set_buffer_with_release_fn resolve_set_buffer_with_release(void) {
    static set_buffer_with_release_fn fn;
    static bool resolved;
    if (!resolved) {
        resolved = true;
        void *sym = dlsym(RTLD_DEFAULT, "ASurfaceTransaction_setBufferWithRelease");
        if (sym)
            fn = (set_buffer_with_release_fn)sym;
        LOGI("AHB release API: %s", fn ? "setBufferWithRelease" : "onComplete fallback");
    }
    return fn;
}

/*
 * Returns an EGL sync fence that signals once all GL commands issued so far
 * into the current context have completed, or -1 when native fences are
 * unavailable. The returned fd is owned by the caller (and then SurfaceFlinger).
 */
static int create_acquire_fence_fd(struct wlr_renderer *renderer) {
    if (!renderer || !wlr_renderer_is_gles2(renderer)) {
        /* CPU renderers finish writing synchronously before commit. */
        return -1;
    }
    struct wlr_egl *egl = wlr_gles2_renderer_get_egl(renderer);
    if (!egl) {
        LOGI("Renderer has no EGL for AHB acquire fence");
        return -1;
    }
    struct wlr_egl_context prev_ctx;
    if (!wlr_egl_make_current(egl, &prev_ctx)) {
        LOGI("Could not make renderer EGL current for AHB fence");
        return -1;
    }
    /* The scene render pass flushed its GLES commands and restored the previous
     * context. Re-enter the renderer's shared context and insert a native fence
     * after those commands so SurfaceFlinger cannot sample the AHB early. */
    glFlush();
    EGLSyncKHR sync = wlr_egl_create_sync(egl, -1);
    int fd = -1;
    if (sync != EGL_NO_SYNC_KHR) {
        glFlush();
        fd = wlr_egl_dup_fence_fd(egl, sync);
        wlr_egl_destroy_sync(egl, sync);
    } else {
        LOGI("wlr_egl_create_sync failed for AHB acquire fence");
    }
    wlr_egl_restore_context(&prev_ctx);
    return fd;
}

/* Fallback when native fence export is unavailable: block until the GPU
 * finishes commands submitted by the scene render pass. */
static void finish_renderer_commands(struct wlr_renderer *renderer) {
    if (!renderer || !wlr_renderer_is_gles2(renderer))
        return;
    struct wlr_egl *egl = wlr_gles2_renderer_get_egl(renderer);
    if (!egl)
        return;
    struct wlr_egl_context prev_ctx;
    if (!wlr_egl_make_current(egl, &prev_ctx))
        return;
    glFinish();
    wlr_egl_restore_context(&prev_ctx);
}

static int g_release_callbacks;
static int g_release_fences;
static int g_release_processed;
static int g_fence_done_count;
static int g_acquire_fences;
static int g_acquire_fence_fallbacks;

static void ahb_release_enqueue(struct android_output *output,
                                struct wlr_buffer *buffer, int fence_fd) {
    struct android_pending_release *node = calloc(1, sizeof(*node));
    if (!node) {
        if (fence_fd >= 0) close(fence_fd);
        wlr_buffer_unlock(buffer);
        return;
    }
    node->buffer = buffer;
    node->fence_fd = fence_fd;

    pthread_mutex_lock(&output->release_lock);
    node->next = output->pending_releases;
    output->pending_releases = node;
    pthread_mutex_unlock(&output->release_lock);

    uint64_t one = 1;
    if (output->release_event_fd >= 0) {
        ssize_t r = write(output->release_event_fd, &one, sizeof(one));
        (void)r;
    }
}

static void on_ahb_buffer_release(void *context, int release_fence_fd) {
    struct android_present_ref *ref = context;
    int n = __atomic_add_fetch(&g_release_callbacks, 1, __ATOMIC_RELAXED);
    if (release_fence_fd >= 0)
        __atomic_add_fetch(&g_release_fences, 1, __ATOMIC_RELAXED);
    if (n <= 5 || n % 60 == 0) {
        LOGI("AHB release callback #%d: fence_fd=%d", n, release_fence_fd);
    }
    if (!ref) {
        if (release_fence_fd >= 0) close(release_fence_fd);
        return;
    }
    ahb_release_enqueue(ref->output, ref->buffer, release_fence_fd);
    free(ref);
}

static void on_ahb_prev_complete(void *context, ASurfaceTransactionStats *stats) {
    (void)stats;
    struct android_present_ref *ref = context;
    if (!ref)
        return;
    ahb_release_enqueue(ref->output, ref->buffer, -1);
    free(ref);
}

static int on_ahb_fence_ready(int fd, uint32_t mask, void *data) {
    (void)mask;
    (void)fd;
    struct android_fence_wait *waiter = data;
    int n = __atomic_add_fetch(&g_fence_done_count, 1, __ATOMIC_RELAXED);
    if (n <= 5 || n % 60 == 0) {
        LOGI("AHB release fence signaled #%d", n);
    }
    wl_event_source_remove(waiter->source);
    wl_list_remove(&waiter->link);
    close(waiter->fd);
    wlr_buffer_unlock(waiter->buffer);
    free(waiter);
    return 0;
}

static int on_ahb_release_event(int fd, uint32_t mask, void *data) {
    (void)mask;
    struct android_output *output = data;

    uint64_t value;
    while (read(fd, &value, sizeof(value)) > 0) {
        /* drain */
    }

    struct android_pending_release *list;
    pthread_mutex_lock(&output->release_lock);
    list = output->pending_releases;
    output->pending_releases = NULL;
    pthread_mutex_unlock(&output->release_lock);

    while (list) {
        struct android_pending_release *node = list;
        list = node->next;
        if (node->fence_fd >= 0) {
            struct android_fence_wait *waiter = calloc(1, sizeof(*waiter));
            if (waiter) {
                waiter->buffer = node->buffer;
                waiter->fd = node->fence_fd;
                waiter->source = wl_event_loop_add_fd(output->wlr_output.event_loop,
                                                      waiter->fd, WL_EVENT_READABLE,
                                                      on_ahb_fence_ready, waiter);
                if (waiter->source) {
                    wl_list_insert(&output->fence_waits, &waiter->link);
                    free(node);
                    continue;
                }
                close(waiter->fd);
                free(waiter);
            } else {
                close(node->fence_fd);
            }
        }
        int n = __atomic_add_fetch(&g_release_processed, 1, __ATOMIC_RELAXED);
        if (n <= 5 || n % 60 == 0) {
            LOGI("AHB release processed #%d", n);
        }
        wlr_buffer_unlock(node->buffer);
        free(node);
    }
    return 0;
}

static void ahb_release_last_locked(struct android_output *output) {
    struct android_present_ref *ref = output->last_ahb_ref;
    output->last_ahb_ref = NULL;
    if (!ref)
        return;
    ahb_release_enqueue(output, ref->buffer, -1);
    free(ref);
}

static void ahb_destroy_release_state(struct android_output *output) {
    if (output->release_event_source) {
        wl_event_source_remove(output->release_event_source);
        output->release_event_source = NULL;
    }
    if (output->release_event_fd >= 0) {
        close(output->release_event_fd);
        output->release_event_fd = -1;
    }

    ahb_release_last_locked(output);

    struct android_pending_release *node = output->pending_releases;
    output->pending_releases = NULL;
    while (node) {
        struct android_pending_release *next = node->next;
        if (node->fence_fd >= 0) close(node->fence_fd);
        wlr_buffer_unlock(node->buffer);
        free(node);
        node = next;
    }

    struct android_fence_wait *waiter, *tmp;
    wl_list_for_each_safe(waiter, tmp, &output->fence_waits, link) {
        wl_event_source_remove(waiter->source);
        wl_list_remove(&waiter->link);
        close(waiter->fd);
        wlr_buffer_unlock(waiter->buffer);
        free(waiter);
    }
    pthread_mutex_destroy(&output->release_lock);
}

/**
 * Present a buffer from our AHB allocator via ASurfaceTransaction (zero-copy).
 * Returns true on success, false if the path is unavailable.
 */
static bool commit_ahb_surface_control(struct android_output *output,
                                       struct ahb_buffer *abuf,
                                       struct wlr_buffer *buffer) {
    ASurfaceControl *sc = (ASurfaceControl *)output->surface_control;
    if (!sc) {
        return false;
    }

    struct android_present_ref *ref = calloc(1, sizeof(*ref));
    if (!ref)
        return false;
    ref->output = output;
    ref->buffer = wlr_buffer_lock(buffer);
    if (!ref->buffer) {
        free(ref);
        return false;
    }

    ASurfaceTransaction *txn = ASurfaceTransaction_create();
    if (!txn) {
        wlr_buffer_unlock(ref->buffer);
        free(ref);
        return false;
    }

    /* Hand SurfaceFlinger a fence for our GLES rendering into the AHB so it
     * never samples a half-rendered frame. If native fences are unavailable,
     * fall back to blocking until the GPU completes the frame. */
    int acquire_fd = -1;
    if (output->wlr_output.renderer &&
            wlr_renderer_is_gles2(output->wlr_output.renderer)) {
        acquire_fd = create_acquire_fence_fd(output->wlr_output.renderer);
        if (acquire_fd >= 0) {
            __atomic_add_fetch(&g_acquire_fences, 1, __ATOMIC_RELAXED);
        } else {
            __atomic_add_fetch(&g_acquire_fence_fallbacks, 1, __ATOMIC_RELAXED);
            finish_renderer_commands(output->wlr_output.renderer);
        }
    }

    ASurfaceTransaction_setVisibility(txn, sc,
                                      1 /* ASURFACE_TRANSACTION_VISIBILITY_SHOW */);
    set_buffer_with_release_fn set_with_release = resolve_set_buffer_with_release();
    if (set_with_release) {
        set_with_release(txn, sc, abuf->ahb, acquire_fd, ref, on_ahb_buffer_release);
    } else {
        /* API < 36 fallback: a buffer may be reused once the transaction that
         * replaces it has completed.  Hold the previous buffer until then. */
        struct android_present_ref *previous = output->last_ahb_ref;
        if (previous)
            ASurfaceTransaction_setOnComplete(txn, previous, on_ahb_prev_complete);
        output->last_ahb_ref = ref;
        ASurfaceTransaction_setBuffer(txn, sc, abuf->ahb, acquire_fd);
    }
    /* SurfaceFlinger owns acquire_fd now. */
    acquire_fd = -1;
    ASurfaceTransaction_apply(txn);
    ASurfaceTransaction_delete(txn);
    static int ahb_commit_count = 0;
    int n = ++ahb_commit_count;
    if (n <= 5 || n % 120 == 0) {
        LOGI("AHB commit #%d fences=%d fallbacks=%d releases(cb=%d fence=%d done=%d)",
             n, __atomic_load_n(&g_acquire_fences, __ATOMIC_RELAXED),
             __atomic_load_n(&g_acquire_fence_fallbacks, __ATOMIC_RELAXED),
             __atomic_load_n(&g_release_callbacks, __ATOMIC_RELAXED),
             __atomic_load_n(&g_release_fences, __ATOMIC_RELAXED),
             __atomic_load_n(&g_fence_done_count, __ATOMIC_RELAXED));
    }
    return true;
}

/**
 * Present a buffer via CPU copy (ANativeWindow_lock / memcpy / unlockAndPost).
 */
static bool commit_cpu_copy(struct android_output *output,
                            struct wlr_buffer *buffer) {
    void *src_data = NULL;
    uint32_t src_fmt = 0;
    size_t src_stride = 0;

    if (!wlr_buffer_begin_data_ptr_access(buffer,
            WLR_BUFFER_DATA_PTR_ACCESS_READ, &src_data, &src_fmt, &src_stride)) {
        wlr_log(WLR_ERROR, "begin_data_ptr_access failed");
        return false;
    }

    ANativeWindow_Buffer win_buf;
    if (ANativeWindow_lock(output->native_window, &win_buf, NULL) != 0) {
        wlr_log(WLR_ERROR, "ANativeWindow_lock failed");
        wlr_buffer_end_data_ptr_access(buffer);
        return false;
    }

    int bpp = format_bpp(win_buf.format);
    if (win_buf.format != 1 /* WINDOW_FORMAT_RGBA_8888 */) {
        wlr_log(WLR_DEBUG, "CPU blit: unexpected window format %d (bpp=%d)",
                win_buf.format, bpp);
    }
    int copy_width = buffer->width < win_buf.width
                         ? buffer->width : win_buf.width;
    int copy_height = buffer->height < win_buf.height
                          ? buffer->height : win_buf.height;
    size_t row_bytes = (size_t)copy_width * bpp;

    const uint8_t *src = (const uint8_t *)src_data;
    uint8_t *dst = (uint8_t *)win_buf.bits;
    size_t dst_stride = (size_t)win_buf.stride * bpp;

    for (int y = 0; y < copy_height; y++) {
        memcpy(dst + y * dst_stride, src + y * src_stride, row_bytes);
    }

    ANativeWindow_unlockAndPost(output->native_window);
    wlr_buffer_end_data_ptr_access(buffer);
    return true;
}

/* ------------------------------------------------------------------ */
/* Frame timer                                                         */
/* ------------------------------------------------------------------ */

static int frame_timer_handler(void *data) {
    struct android_output *output = data;
    if (output->vsync_driven) {
        /* Choreographer owns frame pacing; never re-arm the fallback timer. */
        return 0;
    }
    static int timer_count = 0;
    if (++timer_count <= 5 || timer_count % 60 == 0) {
        LOGD("frame_timer_handler #%d: enabled=%d, frame_pending=%d",
             timer_count, output->wlr_output.enabled,
             output->wlr_output.frame_pending);
    }
    wlr_output_send_frame(&output->wlr_output);
    /* Always re-arm the timer regardless of whether the frame signal was
     * handled. The timer must keep firing to drive the rendering loop.
     * Previously the timer was only re-armed inside output_commit(), but
     * if on_output_frame never runs (e.g. the initial output commit failed
     * and wlr_output_send_frame skipped the signal), the timer would stop
     * forever after one fire. */
    wl_event_source_timer_update(output->frame_timer, output->frame_delay_ms);
    return 0;
}

/* ------------------------------------------------------------------ */
/* wlr_output_impl                                                     */
/* ------------------------------------------------------------------ */

static bool output_test(struct wlr_output *wlr_output,
                        const struct wlr_output_state *state) {
    (void)wlr_output;
    (void)state;
    /* Accept all state changes. The Android backend handles BUFFER, MODE,
     * and ENABLED in output_commit; other fields (RENDER_FORMAT, DAMAGE,
     * GAMMA_LUT, etc.) are managed by wlroots internally and don't need
     * backend validation. Rejecting unknown bits caused swapchain test
     * failures — wlr_scene_output_build_state sets bits beyond the three
     * we originally accepted. */
    return true;
}

static bool output_commit(struct wlr_output *wlr_output,
                          const struct wlr_output_state *state) {
    struct android_output *output =
        wl_container_of(wlr_output, output, wlr_output);

    if (!output_test(wlr_output, state)) {
        return false;
    }

    /* When the native window is detached (paused), skip buffer presentation
     * but still accept the commit so wlroots state tracking stays consistent. */
    if (!output->native_window) {
        return true;
    }

    static int commit_count = 0;
    if (++commit_count <= 10) {
        LOGI("output_commit #%d: committed=0x%x (enabled=%d, mode=%d, buffer=%d)",
             commit_count,
             state->committed,
             !!(state->committed & WLR_OUTPUT_STATE_ENABLED),
             !!(state->committed & WLR_OUTPUT_STATE_MODE),
             !!(state->committed & WLR_OUTPUT_STATE_BUFFER));
    }

    /* If the output mode changed, update the ANativeWindow buffer geometry. */
    if (state->committed & WLR_OUTPUT_STATE_MODE) {
        ANativeWindow_setBuffersGeometry(output->native_window,
            state->custom_mode.width, state->custom_mode.height,
            AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM);
    }

    if (state->committed & WLR_OUTPUT_STATE_BUFFER) {
        struct wlr_buffer *buffer = state->buffer;
        bool presented = false;
        bool zero_copy = false;

        /* Try zero-copy AHB path first. */
        struct ahb_buffer *abuf = ahb_buffer_try_from_wlr(buffer);
        if (abuf) {
            presented = commit_ahb_surface_control(output, abuf, buffer);
            zero_copy = presented;
        }

        /* Fallback: CPU copy via ANativeWindow_lock. */
        if (!presented) {
            presented = commit_cpu_copy(output, buffer);
        }

        if (presented) {
            static int present_count = 0;
            if (++present_count <= 5 || present_count % 60 == 0) {
                LOGI("Buffer presented #%d: %dx%d (%s)", present_count,
                     buffer->width, buffer->height,
                     zero_copy ? "ahb_zero_copy" : "cpu_copy");
            }
        }

        struct wlr_output_event_present event = {
            .output = wlr_output,
            .commit_seq = wlr_output->commit_seq + 1,
            .presented = presented,
        };
        wlr_output_send_present(wlr_output, &event);
    }

    /* Re-arm the fallback timer only when VSync pacing is not active. */
    if (!output->vsync_driven) {
        wl_event_source_timer_update(output->frame_timer, output->frame_delay_ms);
    }

    return true;
}

static void output_destroy(struct wlr_output *wlr_output) {
    struct android_output *output =
        wl_container_of(wlr_output, output, wlr_output);

    wl_list_remove(&output->link);

    if (output->frame_timer) {
        wl_event_source_remove(output->frame_timer);
    }

    if (output->surface_control) {
        ASurfaceControl_release((ASurfaceControl *)output->surface_control);
    }

    ahb_destroy_release_state(output);

    if (output->native_window) {
        ANativeWindow_release(output->native_window);
    }

    free(output);
}

/* ------------------------------------------------------------------ */
/* Public API                                                          */
/* ------------------------------------------------------------------ */

void android_output_detach_window(struct android_output *output) {
    if (!output) return;
    /* Disarm frame timer so no more frames fire while detached. */
    if (output->frame_timer) {
        wl_event_source_timer_update(output->frame_timer, 0);
    }

    /* Disable the wlr_output. */
    struct wlr_output_state state;
    wlr_output_state_init(&state);
    wlr_output_state_set_enabled(&state, false);
    wlr_output_commit_state(&output->wlr_output, &state);
    wlr_output_state_finish(&state);

    /* Release ASurfaceControl if present. */
    if (output->surface_control) {
        ASurfaceControl_release((ASurfaceControl *)output->surface_control);
        output->surface_control = NULL;
    }
    if (output->release_event_fd >= 0)
        ahb_release_last_locked(output);

    /* Release ANativeWindow. */
    if (output->native_window) {
        ANativeWindow_release(output->native_window);
        output->native_window = NULL;
    }

    LOGI("Output detached (window released, frame timer disarmed)");
}

void android_output_attach_window(struct android_output *output,
                                  ANativeWindow *window) {
    if (!output || !window) return;
    /* A previous Surface may still be referenced (e.g. retargeting after a
     * SurfaceView recreation without an explicit detach); release it first. */
    if (output->native_window) {
        android_output_detach_window(output);
    }
    /* Acquire new window reference. */
    ANativeWindow_acquire(window);
    output->native_window = window;

    /* Recreate ASurfaceControl for zero-copy presentation. */
    output->surface_control =
        ASurfaceControl_createFromWindow(window, "coder-compositor");

    /* Update buffer geometry to current output dimensions. */
    ANativeWindow_setBuffersGeometry(output->native_window,
        output->wlr_output.width, output->wlr_output.height,
        AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM);

    /* Re-enable the wlr_output. */
    struct wlr_output_state state;
    wlr_output_state_init(&state);
    wlr_output_state_set_enabled(&state, true);
    wlr_output_commit_state(&output->wlr_output, &state);
    wlr_output_state_finish(&state);

    /* Enabling the output records full-surface scene damage, but wlroots does not send a
     * frame on its own. Android's Choreographer can stay suspended while the app was in
     * the background, leaving the reattached Surface black until something else happens
     * to damage the scene. Push one frame right now so the enabled output paints content. */
    if (output->wlr_output.enabled) {
        android_output_force_frame(output);
    }

    /* Re-arm fallback timer only if Choreographer does not drive frames. */
    if (!output->vsync_driven) {
        wl_event_source_timer_update(output->frame_timer,
                                     output->frame_delay_ms);
    }

    LOGI("Output attached: %dx%d, frame_delay=%dms, vsync_driven=%d",
         output->wlr_output.width, output->wlr_output.height,
         output->frame_delay_ms, output->vsync_driven);
}

void android_output_force_frame(struct android_output *output) {
    if (!output || !output->wlr_output.enabled) {
        return;
    }
    output->wlr_output.frame_pending = false;
    wl_signal_emit_mutable(&output->wlr_output.events.frame,
                           &output->wlr_output);
}

void android_output_on_vsync(struct android_output *output,
                             int64_t frame_time_nanos) {
    if (!output || !output->native_window || !output->wlr_output.enabled) {
        return;
    }
    if (!output->vsync_driven) {
        output->vsync_driven = true;
        if (output->frame_timer) {
            wl_event_source_timer_update(output->frame_timer, 0);
        }
        LOGI("Frame clock switched to Android Choreographer VSync");
    }
    output->last_vsync_ns = frame_time_nanos;
    wlr_output_send_frame(&output->wlr_output);
}

void android_output_set_refresh_rate(struct android_output *output,
                                     int refresh_mhz) {
    if (!output || refresh_mhz < 1000) {
        return;
    }
    if (refresh_mhz > 240000) {
        refresh_mhz = 240000;
    }
    int delay_ms = (int)lround(1000.0 * 1000.0 / (double)refresh_mhz);
    if (delay_ms < 1) {
        delay_ms = 1;
    }
    output->frame_delay_ms = delay_ms;
    LOGI("Refresh rate set: %d mHz (fallback frame_delay=%dms)",
         refresh_mhz, delay_ms);
}

struct wlr_output *android_output_create(struct android_backend *backend,
                                         ANativeWindow *window) {
    struct android_output *output = calloc(1, sizeof(*output));
    if (!output) {
        wlr_log(WLR_ERROR, "Failed to allocate android_output");
        return NULL;
    }

    int width = ANativeWindow_getWidth(window);
    int height = ANativeWindow_getHeight(window);

    /* Build initial output state with the window's native resolution. */
    struct wlr_output_state initial_state;
    wlr_output_state_init(&initial_state);
    wlr_output_state_set_custom_mode(&initial_state, width, height,
                                     ANDROID_DEFAULT_REFRESH);

    struct wl_event_loop *loop =
        wl_display_get_event_loop(backend->wl_display);

    wlr_output_init(&output->wlr_output, &backend->backend, &output_impl,
                     loop, &initial_state);
    wlr_output_state_finish(&initial_state);

    pthread_mutex_init(&output->release_lock, NULL);
    wl_list_init(&output->fence_waits);
    output->release_event_fd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    if (output->release_event_fd >= 0) {
        output->release_event_source =
            wl_event_loop_add_fd(loop, output->release_event_fd,
                                 WL_EVENT_READABLE, on_ahb_release_event, output);
        if (!output->release_event_source) {
            wlr_log(WLR_ERROR, "Failed to register AHB release event source");
            close(output->release_event_fd);
            output->release_event_fd = -1;
        }
    } else {
        wlr_log(WLR_ERROR, "eventfd failed for AHB release tracking: %s",
                strerror(errno));
    }

    /* Override the default render format. wlroots defaults to DRM_FORMAT_XRGB8888
     * but Android's AHardwareBuffer only supports ABGR8888 (R8G8B8A8_UNORM) byte
     * order. Without this, every swapchain allocation fails and no frames render. */
    output->wlr_output.render_format = DRM_FORMAT_ABGR8888;
    LOGI("Render format set to DRM_FORMAT_ABGR8888 (0x%08x)", DRM_FORMAT_ABGR8888);

    wlr_output_set_name(&output->wlr_output, "ANDROID-1");

    output->backend = backend;
    output->native_window = window;
    ANativeWindow_acquire(window);  /* Take our own reference */
    output->frame_delay_ms = 1000 / 60; /* ~16 ms for 60 Hz */

    /* Try to create an ASurfaceControl for zero-copy buffer presentation. */
    output->surface_control =
        ASurfaceControl_createFromWindow(window, "coder-compositor");

    /* Frame timer — fires once per frame interval. */
    output->frame_timer =
        wl_event_loop_add_timer(loop, frame_timer_handler, output);
    /* Arm the timer to kick off the first frame.
     * wl_event_loop_add_timer() creates disarmed timers — without this,
     * the frame loop never starts because output_commit() (which re-arms
     * the timer) is only reached via the frame callback path. */
    wl_event_source_timer_update(output->frame_timer, output->frame_delay_ms);
    LOGI("Frame timer armed: delay=%dms, output=%p",
         output->frame_delay_ms, (void *)output);

    /* Add to backend output list. */
    wl_list_insert(&backend->outputs, &output->link);

    /* If backend is already started, emit the signal immediately. */
    if (backend->started) {
        wl_signal_emit_mutable(&backend->backend.events.new_output,
                               &output->wlr_output);
    }

    LOGI("Android output created: %dx%d @ %d mHz",
         width, height, ANDROID_DEFAULT_REFRESH);
    return &output->wlr_output;
}
