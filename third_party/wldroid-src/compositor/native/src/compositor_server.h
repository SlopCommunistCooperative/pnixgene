/*
 * compositor_server.h — Main Wayland compositor server
 *
 * Ties together the Android backend, AHB allocator, wlroots scene graph,
 * XDG shell, and seat into a complete compositor that can be driven from
 * JNI on a background thread.
 */
#ifndef COMPOSITOR_SERVER_H
#define COMPOSITOR_SERVER_H

#include <stdbool.h>
#include <stdint.h>

#include <android/native_window.h>
#include <wayland-server-core.h>
#include <wlr/config.h>
#include <wlr/types/wlr_scene.h>
#include <wlr/types/wlr_output_layout.h>
#include <wlr/types/wlr_keyboard.h>
#include <wlr/types/wlr_xdg_shell.h>

#define PNIX_WINDOW_MODE_LEGACY 0
#define PNIX_WINDOW_MODE_FLOATING 1
#define PNIX_WINDOW_MODE_MULTI 2

#if WLR_HAS_XWAYLAND
struct wlr_xwayland;
#endif

struct compositor_display;

struct compositor_window_event_record {
    int type;       /* 1 = OPEN, 2 = CLOSE */
    int window_id;
};

struct compositor_server {
    struct wl_display *wl_display;
    struct wlr_backend *backend;
    struct wlr_renderer *renderer;
    struct wlr_allocator *allocator;

    struct wlr_scene *scene;
    struct wlr_scene_output_layout *scene_output_layout;
    struct wlr_output_layout *output_layout;
    struct wlr_scene_output *scene_output;

    struct wlr_xdg_shell *xdg_shell;
    struct wlr_compositor *compositor;
    struct wlr_seat *seat;

    /* Output */
    struct wlr_output *output;
    ANativeWindow *native_window;

    /* Multi-window toplevel tracking (MRU order — head = focused) */
    struct wl_list toplevels;        /* compositor_toplevel.link */

    /* Window management mode: single-app floating workspace vs multi-window. */
    int window_mode;
    int floating_cascade_index;
    int next_toplevel_id;
    int next_display_id;
    struct compositor_toplevel *primary_toplevel;
    struct wl_list aux_displays;     /* compositor_display.link */

    /* Secondary Android-window commands (UI thread → compositor thread) */
    int window_cmd_pipe[2];
    struct wl_event_source *window_cmd_event_source;
    struct compositor_display *pending_aux_display;

    /* New-toplevel events polled by the Android host. */
    struct compositor_window_event_record window_events[32];
    unsigned int window_event_head;
    unsigned int window_event_tail;

    /* Native single-app window drag / resize gesture (touch). */
    struct compositor_toplevel *gesture_toplevel;
    int gesture_kind;                /* 0=none, 1=pending move, 2=moving, 3=resize */
    int32_t gesture_touch_id;
    double gesture_start_x;
    double gesture_start_y;
    double gesture_win_x;
    double gesture_win_y;
    int gesture_win_w;
    int gesture_win_h;
    struct wlr_surface *gesture_surface;
    double gesture_surface_sx;
    double gesture_surface_sy;

    /* Resize signaling (UI thread → compositor thread via pipe) */
    struct wl_event_source *resize_event_source;
    int resize_pipe[2];              /* [0]=read, [1]=write */
    int pending_width;
    int pending_height;
    int pending_scale_120;
    int pending_refresh_mhz;

    /* Android Choreographer VSync signal (UI thread → compositor thread) */
    int vsync_pipe[2];               /* [0]=read, [1]=write */
    struct wl_event_source *vsync_event_source;

    /* Input (created/destroyed by input_handler) */
    struct wlr_keyboard *keyboard;
    int input_pipe[2];               /* [0]=read, [1]=write */
    struct wl_event_source *input_event_source;

    /* Text input / IME (created/destroyed by text_input_handler) */
    struct wl_global *text_input_manager;
    int ime_request_pipe[2];         /* [0]=read (Kotlin side), [1]=write (compositor) */
    int text_input_pipe[2];          /* [0]=read, [1]=write; JNI thread → compositor thread */
    struct wl_event_source *text_input_event_source;

    /* Pause/resume signaling (UI thread → compositor thread via pipe) */
    bool paused;
    /* True after a real touch/click since the current keyboard focus entered.
     * Prevents text-input-v3 enable commits during app startup from auto-opening IME. */
    bool ime_user_interacted;
    ANativeWindow *pending_resume_window;
    int pause_resume_pipe[2];            /* [0]=read, [1]=write */
    struct wl_event_source *pause_resume_event_source;

    /* Listeners */
    struct wl_listener new_output;
    struct wl_listener new_xdg_toplevel;
    struct wl_listener new_xdg_popup;
    struct wl_listener output_frame;
    struct wl_listener output_request_state;

    const char *socket_path; /* Wayland socket name (e.g. "wayland-0") */

    /* Client tracking (for lifecycle management) */
    int client_count;
    struct wl_listener client_created;

#if WLR_HAS_XWAYLAND
    /* XWayland integration (X11 app support) */
    struct wlr_xwayland *xwayland;
    struct wl_listener new_xwayland_surface;
#endif
};

/**
 * Per-toplevel tracking state.  Stored in compositor_server.toplevels.
 */
struct compositor_toplevel {
    struct wl_list link;                /* compositor_server.toplevels */
    struct compositor_server *server;
    struct wlr_xdg_toplevel *toplevel;
    struct wlr_scene_tree *scene_tree;
    struct wlr_scene *scene;             /* owning scene (primary or aux) */
    struct compositor_display *aux_display;
    bool aux_pending;
    bool aux_configured;
    int window_id;

    bool rendering_only;  /* true for EGL rendering surface (touch redirected to Ozone) */

    struct wl_listener map;
    struct wl_listener unmap;
    struct wl_listener commit;
    struct wl_listener destroy;
    struct wl_listener request_fullscreen;
    struct wl_listener request_maximize;
    struct wl_listener request_move;
    struct wl_listener request_resize;

    /* Floating workspace state (logical surface coordinates). */
    bool floating;
    bool maximized;
    int float_x;
    int float_y;
    int float_w;
    int float_h;
    int id;
};

/**
 * An Android-window output: a dedicated wlroots scene with a single toplevel.
 * Used by multi-window mode so an application opening a second Wayland window
 * gets a real, independent Android window.
 */
struct compositor_display {
    struct wl_list link;                 /* compositor_server.aux_displays */
    struct compositor_server *server;
    int window_id;
    struct wlr_scene *scene;
    struct wlr_output_layout *output_layout;
    struct wlr_scene_output_layout *scene_output_layout;
    struct wlr_scene_output *scene_output;
    struct wlr_output *output;
    struct compositor_toplevel *toplevel;
    struct wl_listener output_frame;
    struct wl_listener output_request_state;
};

/**
 * Create and initialise the compositor.  Does NOT start the event loop.
 * @window is retained (with ANativeWindow_acquire semantics handled
 * internally) for the lifetime of the server.
 * @xwayland_enabled controls whether XWayland (X11 app support) is
 * initialised.  When false, XWayland is skipped even if compiled in.
 */
struct compositor_server *compositor_server_create(ANativeWindow *window,
                                                   bool xwayland_enabled);

/**
 * Run the Wayland event loop.  Blocks until compositor_server_stop() is
 * called from another thread.
 */
void compositor_server_run(struct compositor_server *server);

/**
 * Ask the event loop to exit.  Thread-safe (wl_display_terminate is safe
 * to call from any thread).
 */
void compositor_server_stop(struct compositor_server *server);

/**
 * Tear down all compositor resources.  Must be called after the event
 * loop has returned.
 */
void compositor_server_destroy(struct compositor_server *server);

/**
 * Return the Wayland socket name so that clients can connect (set as
 * WAYLAND_DISPLAY).
 */
const char *compositor_server_get_socket(struct compositor_server *server);

/**
 * Request the compositor to resize its output.  Thread-safe — can be called
 * from any thread (typically the Android UI thread via JNI).  The actual
 * resize is applied on the compositor event-loop thread.
 */
void compositor_server_resize_output(struct compositor_server *server,
                                     int width, int height);

/** Set fractional Wayland output scale in 1/120ths (120 = 1.0x, 180 = 1.5x). */
void compositor_server_set_output_scale(struct compositor_server *server,
                                        int scale_120);

/** Set output refresh rate in mHz (e.g. 120000 for 120 Hz). Thread-safe. */
void compositor_server_set_refresh_rate(struct compositor_server *server,
                                        int refresh_mhz);

/** Select window management mode (PNIX_WINDOW_MODE_*). Thread-safe. */
void compositor_server_set_window_mode(struct compositor_server *server,
                                       int mode);

/** Focus and activate a toplevel (compositor event-loop thread only). */
void compositor_server_focus_toplevel(struct compositor_toplevel *ct);

/** Return logical output size (window coordinates) for the primary display. */
void compositor_server_output_logical_size(struct compositor_server *server,
                                           int *width, int *height);

/** Return the scene for input hit-testing, or NULL if the window is gone. */
struct wlr_scene *compositor_server_scene_for_window(
        struct compositor_server *server, int window_id);

/** Queue attaching a secondary Android window to a pending toplevel. Thread-safe. */
void compositor_server_attach_secondary_window(struct compositor_server *server,
                                               int window_id,
                                               ANativeWindow *window);

/** Request closing the guest toplevel shown in the given secondary window. Thread-safe. */
void compositor_server_close_secondary_window(struct compositor_server *server,
                                              int window_id);

/** Resize the Android output/toplevel for a secondary window. Thread-safe. */
void compositor_server_resize_secondary_window(struct compositor_server *server,
                                               int window_id,
                                               int width, int height);

/** Detach the Android Surface from a secondary output without closing the guest. */
void compositor_server_detach_secondary_window(struct compositor_server *server,
                                               int window_id);

/** Pop the next new-toplevel event. Returns 1 when an event was available. */
int compositor_server_poll_window_event(struct compositor_server *server,
                                        int *type, int *window_id);

/** Deliver an Android Choreographer VSync timestamp (ns). Thread-safe. */
void compositor_server_notify_vsync(struct compositor_server *server,
                                    int64_t frame_time_nanos);

/**
 * Return the number of currently connected Wayland clients.
 */
int compositor_server_get_client_count(struct compositor_server *server);

/**
 * Return the XWayland DISPLAY name (e.g. ":0") if XWayland is running,
 * or NULL if XWayland is disabled, failed to start, or not compiled in.
 */
const char *compositor_server_get_xwayland_display(struct compositor_server *server);


/**
 * Pause the compositor — detach the native window and stop rendering.
 * Thread-safe (signals via pipe; actual work runs on the compositor thread).
 */
void compositor_server_pause(struct compositor_server *server);

/**
 * Resume the compositor — attach a new native window and restart rendering.
 * Thread-safe (signals via pipe; actual work runs on the compositor thread).
 * Acquires its own reference to @window.
 */
void compositor_server_resume(struct compositor_server *server,
                              ANativeWindow *window);

#endif /* COMPOSITOR_SERVER_H */
