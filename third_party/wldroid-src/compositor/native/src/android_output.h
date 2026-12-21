/*
 * android_output.h — wlroots output backed by ANativeWindow
 *
 * Uses ASurfaceTransaction when available (API 29+) for zero-copy buffer
 * presentation via AHardwareBuffer, with an ANativeWindow_lock/memcpy
 * fallback for CPU-rendered buffers.
 */
#ifndef ANDROID_OUTPUT_H
#define ANDROID_OUTPUT_H

#include <android/native_window.h>
#include <pthread.h>
#include <wayland-server-core.h>
#include <wlr/types/wlr_output.h>

struct wlr_buffer;
struct android_pending_release;
struct android_fence_wait;
struct android_present_ref;

/* Forward declaration — full definition in android_backend.h */
struct android_backend;

#define ANDROID_DEFAULT_REFRESH (60 * 1000) /* 60 Hz in mHz */

struct android_output {
    struct wlr_output wlr_output;    /* MUST be first member */
    struct android_backend *backend;
    struct wl_list link;             /* android_backend.outputs */

    ANativeWindow *native_window;
    /* ASurfaceControl handle — NULL when SurfaceControl API is unavailable. */
    void *surface_control;

    struct wl_event_source *frame_timer;
    int frame_delay_ms;              /* fallback timer interval */
    bool vsync_driven;               /* Android Choreographer drives frames */
    int64_t last_vsync_ns;

    /*
     * Zero-copy AHB presentation synchronization.  A presented buffer must
     * stay locked until SurfaceFlinger releases it; otherwise wlroots' output
     * swapchain reuses the AHB while it is still being scanned out, which
     * shows up as tearing at high frame rates.
     */
    int release_event_fd;
    struct wl_event_source *release_event_source;
    pthread_mutex_t release_lock;
    struct android_pending_release *pending_releases;
    struct wl_list fence_waits;
    struct android_present_ref *last_ahb_ref;
};

/**
 * Create an output that presents to @window.
 * The output is added to @backend->outputs but is not signalled until
 * wlr_backend_start().
 */
struct wlr_output *android_output_create(struct android_backend *backend,
                                         ANativeWindow *window);


/**
 * Detach the native window from the output (pause rendering).
 * Disarms the frame timer, disables the wlr_output, and releases
 * the ANativeWindow + ASurfaceControl.  Must be called on the
 * compositor event-loop thread.
 */
void android_output_detach_window(struct android_output *output);

/**
 * Attach a new native window to the output (resume rendering).
 * Acquires @window, recreates ASurfaceControl, re-enables the
 * wlr_output, and re-arms the frame timer.  Must be called on the
 * compositor event-loop thread.
 */
void android_output_attach_window(struct android_output *output,
                                  ANativeWindow *window);

/**
 * Drive one frame from an Android Choreographer VSync. First call switches
 * the output from the internal fallback timer to the display VSync clock.
 * Must be called on the compositor event-loop thread.
 */
void android_output_on_vsync(struct android_output *output,
                             int64_t frame_time_nanos);

/**
 * Force one synchronous compositor frame on this output even if no backend frame
 * event is pending (for example after Choreographer was suspended in background).
 * Must be called on the compositor event-loop thread.
 */
void android_output_force_frame(struct android_output *output);

/** Update fallback timer interval (mHz) so it matches the active display. */
void android_output_set_refresh_rate(struct android_output *output,
                                     int refresh_mhz);

#endif /* ANDROID_OUTPUT_H */
