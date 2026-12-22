# AGENTS.md

Engineering and coding-agent guide for Pnixgene. Product overview and end-user flows live in [README.md](README.md) and [README.zh-CN.md](README.zh-CN.md).

## Project contract

- Pnixgene is a **rootless Android app** (`io.indusy55.pnixgene`) that runs a Debian 13 (Trixie) rootfs through **PnixRoot**, an enhanced PRoot 5.5.0 fork, and renders Wayland/XWayland through **WLDroid**, a patched wlroots compositor with an Android backend.
- It must not require root, Termux app/runtime, VNC, or screen capture/encoding. The terminal uses trimmed Termux `terminal-emulator`/`terminal-view` libraries and JNI PTY code only.
- Keep all product source, build scripts, generated native artifacts, and vendored dependencies inside this repository. Do not leave required sources in `/tmp`; preserve upstream license files under `third_party/` and `runtime/proot/`.
- First-party Pnixgene code is licensed under `MITNC-1.0` (`LicenseRef-MITNC-1.0`, root `LICENSE`). Do not strip or relicense third-party components; they retain their own upstream licenses.
- Do not hardcode workarounds for specific guest applications (for example, app-name environment switches). Fix the generic platform layer: PRoot syscalls, DRM/Vulkan/EGL/GLES shims, environment variables tied to GPU modes, audio/IME/XDG bridges, or Android lifecycle.
- Correctness and stability come before benchmark numbers. No stub features, silent fallbacks without diagnostics, or knowingly broken paths.
- User-visible UI follows Material 3, adaptive layouts, and en/zh-CN parity. Every new string needs both `values/strings.xml` and `values-zh-rCN/strings.xml`; keep `I18nResourcesTest` passing.
- Git: commit changes in focused, verifiable batches on `main`; do not leave work uncommitted or mix unrelated areas. Push verified commits to `origin` when network credentials are available. Before finishing, remove temporary probe logging, stale build artifacts, and unused intermediate Maven versions.

## Repository layout

```text
app/src/main/kotlin/io/indusy55/pnixgene/
  app/       AppGraph, MainViewModel, Workbench/AppWindow view models,
             LaunchRouter, ShortcutManager, GuestGpuManager, WaylandBridgeFactory
  bridge/    BridgeService, BridgeRuntime, control/PCM protocol plumbing,
             AndroidPcmAudio, HardwareDecodeServer
  core/
    bridge/        BridgeProtocol, PcmBridgeServer, VideoDecodeProtocol
    desktop/       Desktop Entry parser, catalog, categories
    doctor/        EnvironmentDoctor, EnvironmentRepairer
    environment/   LxcDownloader, RootfsExtractor, RootfsBootstrap, environment store
    gpu/           GuestGpuPlanner (mode resolution and guest environment)
    model/         Shared models
    runtime/       ProotCommandBuilder
    session/       LaunchPlanner, WindowSlots, ShortcutIds, GuestAudioSession
  runtime/   PnixRuntime (locates and invokes native helpers)
  terminal/  Termux-backed terminal session manager and host view client
  shortcut/  Launcher shortcut trampoline
  ui/        Compose Material 3 screens, NavigationSuite/Nav3, adaptive/safe-area
             helpers, WaylandCompositorSurface, DisplayScale/Refresh helpers
  window/    Multi-window slot Activities, secondary window clients, slot brokers
app/src/main/assets/gpu/          launch-app.sh, setup-gpu.sh, guest shim payloads
app/src/main/assets/guest/        libpnix_egl_override.so, libpnix_v4l2.so
app/src/main/jniLibs/<abi>/       libpnix-proot.so, libpnix-loader.so,
                                  libpnix-xwayland.so, libtermux.so,
                                  libpnix-virgl-server.so (arm64)
app/src/test/                     JVM unit tests (no Android device required)
app/src/androidTest/              Compose/instrumented behavior tests
runtime/proot/                    PnixRoot source (PRoot fork)
runtime/xwayland/                 XWayland launcher helper source
native/guest-v4l2-shim/           Guest V4L2 M2M shim and smoke client source
third_party/wldroid-src/          WLDroid + wlroots fork (full source and licenses)
third_party/wldroid-maven/        Local Maven repo for pnix-built compositor/shim/virgl AARs
third_party/virglrenderer-src/    Vendored virglrenderer source used for the server build
third_party/libepoxy-src/         Vendored libepoxy source used for the EGL override
third_party/termux/               Trimmed Termux terminal libraries and JNI
scripts/                          Native/compositor/shim build scripts
```

## Architecture and behavioral contracts

### Environment lifecycle

- `LxcDebian13` pins the official LXC snapshot URL, size, and SHA-256. `LxcDownloader` supports Range resume; `RootfsExtractor` validates and extracts in the background; `RootfsBootstrap` writes DNS, hosts, APT sources, bridge helpers, profile snippets, and the desktop starter installer.
- `EnvironmentDoctor` runs health checks (rootfs identity, critical files, usr-merge links, DNS, hosts, APT sources, bridge helpers, token, executable bits, link2symlink support, dpkg state, XWayland, audio packages, runtime paths, storage). Repairs reuse `RootfsBootstrap` writers; `dpkg --configure -a` is supported.
- Bridge helpers are re-synced per launch so rootfs updates cannot leave stale scripts. Do not move helper generation into one-time install code.

### PnixRoot / PRoot

- `runtime/proot` is a PRoot 5.5.0 fork with Android-specific syscall and loader compatibility. The traced guest is started through `libpnix-loader.so` and `--link2symlink`.
- **Seccomp acceleration must stay enabled.** `ProotCommandBuilder` deliberately does **not** set `PROOT_NO_SECCOMP=1`. PnixRoot emulates Android app-policy `SECCOMP_RET_TRAP` syscalls in its `SIGSYS` handler and replaces skipped syscalls with an allowed `getpid` no-op on arm64.
- There is a critical error-path rule in `runtime/proot/src/syscall/syscall.c`: under seccomp mode 2, entry-only filtered syscalls normally resume with `PTRACE_CONT`, so no syscall-exit stop occurs. If path translation fails, PRoot substitutes `PR_void` and writes the negative errno into `SYSARG_RESULT`, but the kernel overwrites that register when the substitute syscall runs. `translate_syscall()` must set `tracee->restart_how = PTRACE_SYSCALL` and `tracee->sysexit_pending = true` so `translate_syscall_exit()` delivers the saved error. Regression acceptance: opening a nonexistent nested path under PRoot (for example `cat /root/a/b/c.txt`) must return `ENOENT`/`No such file or directory`, never a bogus success followed by `read: bad file descriptor`. MyGo plugin installation previously exposed this as `read ...: bad file descriptor`.
- After changing any C source under `runtime/proot`, rebuild both `app/src/main/jniLibs/arm64-v8a/libpnix-proot.so` and `x86_64/libpnix-proot.so` with `scripts/build-native.sh`; do not patch only the committed binaries.

### Display pipeline (WLDroid)

- `third_party/wldroid-src` is the tracked compositor source; the Gradle dependency resolves from the local Maven repository `third_party/wldroid-maven`. Current compositor AAR version is `0.0.5-pnix13` (`gradle/libs.versions.toml`), built by `scripts/build-wldroid-aar.sh`.
- Never mutate an existing `0.0.5-pnixN` AAR in place after it has been committed. Rebuild with a new `pnixN` tag, update `gradle/libs.versions.toml`, refresh metadata/checksums, and remove the superseded AAR directory when appropriate.
- `WaylandCompositorSurface` hosts a `SurfaceView`. The compositor prefers an Android GLES2 renderer and AHB zero-copy output with EGL acquire fences and SurfaceFlinger release fences; pixman/CPU is the fallback. Keep the AHB release path and fence handling intact when editing `android_output.c`.
- `WaylandCompositorSurface` drives guest frame pacing from Android Choreographer VSync (`WaylandNative.notifyVsync`) and follows the active display refresh rate. Auxiliary outputs for secondary windows keep their own output timers so background guest windows can continue rendering.
- Renderer/scene teardown order matters: clients → backend/outputs → allocator/renderer → display, with output listeners and GLES swapchain resources released. `configChanges` in the manifests prevents Activity recreation on rotation/resize/split-screen.
- Display modes:
  - Auto uses the full physical display pixels; it does not subtract safe-area insets for the guest.
  - Fixed desktop/phone presets rotate with window orientation; the compositor output is created at the fixed logical resolution, the Android view lays out at native output pixels, then a view transform scales/translates and centers the letterboxed output. Do not snap the guest back to physical pixel dimensions.
  - Display scale 0.5x–3x is sent to the compositor as output scale (1/120 precision) and advertised through fractional-scale protocols so clients reflow. Touch/pointer coordinates are mapped in output pixels, divided by active output scale, and transformed by the Android view.
- Host UI must never add persistent Android status/navigation bars or floating buttons that cover guest content. Host drawers/dialogs/control sheets use `DisplaySafeOverlay` to avoid cutouts while the guest stays full-bleed.
- Keep production logs quiet: no per-frame/per-second callback, commit, VSync, dmabuf-read, or AHB counters. Temporary probes must be removed before commit.

### GPU modes and synthetic DRM views

- Resolution logic lives in `core/gpu/GpuPlanning.kt` (`GuestGpuPlanner`) and is shared by host launch code and JVM tests. Selectable modes are Auto, VirGL GLES, VirGL Zink, Turnip Direct, and Software; Auto prefers VirGL GLES when the bundled VirGL server is present, otherwise Turnip Direct on KGSL/Adreno, otherwise Software. Venus is not shipped and resolves through Auto.
- Guest environment setup is cached by `GuestGpuManager` under `/opt/wldroid` and `/usr/lib/aarch64-linux-gnu` with a setup revision guard. `GuestGpuManager` installs:
  - `libdrm-shim.so` and the WLDroid `libdrm.so.2` wrapper for VirGL modes.
  - A fixed `libEGL.so.1` override for VirGL modes (the old WLDroid prebuilt EGL wrapper lacked core EGL exports).
  - The bundled `virgl_test_server` for VirGL modes.
  - The optional V4L2 video shim when hardware decode is enabled.
- **Turnip Direct** talks directly to Adreno/KGSL:
  - Do not preload `libdrm-shim.so`.
  - Do not put `/opt/wldroid/lib` before `/usr/lib/aarch64-linux-gnu` on `LD_LIBRARY_PATH` (the WLDroid `libdrm.so.2` wrapper depends on `libdrm-shim.so`).
  - Bind an empty app-private `/dev/dri` so libdrm does not probe unreadable host nodes.
  - Bind an app-private synthetic `/sys/class/drm` containing `renderD128`/`card0` with a readable `device/driver` symlink to `msm_drm`. Android restricts readdir of the real `/sys/class/drm` for app UIDs; toolkits that glob this path otherwise decide there is no GPU. Do not add app-specific detection hacks.
  - Guest environment sets `GSK_RENDERER=vulkan`, `VK_DRIVER_FILES=...freedreno_icd.aarch64.json`, `MESA_LOADER_DRIVER_OVERRIDE=kgsl`, and FIFO present mode.
- **VirGL modes** bind fake DRM nodes (`renderD128`, `card0`) under `/dev/dri`; `libdrm-shim.so` intercepts libdrm and speaks vtest to the per-session VirGL server. The synthetic `/sys/class/drm` view is still bound for GPU probing.
- The V4L2 shim (`native/guest-v4l2-shim`, payload `app/src/main/assets/guest/libpnix_v4l2.so`) is loaded via `LD_PRELOAD` when installed and forwards supported decode ioctls over the authenticated bridge to `HardwareDecodeServer`/Android MediaCodec. Do not claim all guest apps use hardware decode; it depends on the app opening `/dev/video*` through the shim.

### Windows, recents, and input

- Single-app mode: launching a guest opens an independent task/host (`WorkbenchActivity`) while `MainActivity` remains in Recents. The workbench hosts one compositor session; guest windows are managed inside it (floating move/resize, title-bar click vs drag distinction).
- Multi-window mode: `WindowSlot1Activity`…`WindowSlot4Activity` live in separate `:win1`…`:win4` processes, with task affinity and lifecycle tied to Android tasks. `LaunchRouter` assigns free slots from Recents/task state; never reuse/overwrite an existing occupied slot. A guest creating a new toplevel gets an `ANDROID-AUX` output and a separate task via `WindowSlot*ChildActivity` in `:winNclient`, talking to the slot's broker service.
- `SecondaryGuestWindow` and app-window screens keep Recents restoration and background audio in mind. Do not call `finish()` on backgrounding. Remove synthetic/dangling windows only when the task/session really ends.
- **Back behavior**: in guest-host screens, Android Back is forwarded to the focused guest as `Escape` (`WaylandKeyboardController.sendBack()` → `WaylandSurfaceView.sendBackKey()`). Only when there is no guest surface should the Activity fall back to backgrounding. Do not revert to immediately calling `moveTaskToBack()` on Back.
- **Gestures**: `WaylandSurfaceView` calls `setSystemGestureExclusionRects` for its bounds so system back-gesture strips do not steal touch from guest UI. The Workbench/AppWindow hosts provide a left-edge drag gesture to open the app drawer/control panel. Keep single taps on guest content working; do not add persistent overlay buttons.
- **IME**: text-input-v3 state decides IME visibility. Show the soft keyboard only when the guest requests text input after user interaction or when the user explicitly taps a keyboard control. Merely tapping the guest surface must not open the IME. `WaylandCompositorSurface` bridges IME text, deletes, and Enter/editor actions through both text-input-v3 and synthetic key fallbacks.
- Input bridges cover pointer, touch, scroll, hardware keys, and XWayland/X11. Touch coordinates must use guest logical coordinates and apply inverse display transform as above.

### Audio and bridge protocols

- `BridgeProtocol` assigns loopback control ports `47615` (control), `47616` (playback), `47617` (microphone). All control/PCM traffic uses line-delimited Base64 arguments with a random 32-hex-char token stored in `/etc/pnix/bridge.token`.
- Each desktop launch is wrapped by `GuestAudioSession` / `pnix-audio-session`: a private guest PulseAudio server listens on a random loopback TCP port (avoids Unix socket peer-cred issues under fake-root), creates null sinks, pages audio through `parec`/`pacat` and `socat` to the host PCM bridge. Default latency is intentionally raised (`PULSE_LATENCY_MSEC=300`, `--latency-msec=200`) to absorb PRoot scheduling jitter; do not lower back to the old 25/30 ms values.
- `BridgeService` runs as a media/foreground service so audio playback continues while the UI is backgrounded. Only one audio bridge owns a playback session; each guest has its own PulseAudio server/port.

## Build and artifact procedures

### Prerequisites

- JDK 17 (`JAVA_HOME=/path/to/jdk17`)
- Android SDK Platform 36; Build-Tools 36+
- Android NDK `30.0.16248370` only when rebuilding native code
- `curl`, `tar`, `rsync` for native proot build
- `meson`, `ninja`, `wayland-scanner` >= 1.24, `zip`, `unzip`, `jq` for WLDroid rebuilds; scripts check and report missing tools instead of installing packages. Ask before changing system packages.

### Commands

```bash
# JVM unit tests
export JAVA_HOME=/path/to/jdk17
./gradlew :app:testDebugUnitTest

# Debug APK
./gradlew :app:assembleDebug

# Instrumented tests on a connected device/emulator
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=io.indusy55.pnixgene.ui.PnixUiBehaviorTest

# Rebuild PnixRoot (arm64 + x86_64), loader, XWayland launcher, libtermux
ANDROID_NDK_HOME="$ANDROID_SDK/ndk/30.0.16248370" scripts/build-native.sh

# Rebuild the WLDroid compositor shared library and local Maven AAR
ANDROID_NDK_HOME="$ANDROID_SDK/ndk/30.0.16248370" \
  third_party/wldroid-src/compositor/native/scripts/build.sh
ANDROID_NDK_HOME="$ANDROID_SDK/ndk/30.0.16248370" \
  scripts/build-wldroid-aar.sh pnixN

# Rebuild guest shims / VirGL server
scripts/build-egl-override.sh
scripts/build-guest-v4l2-shim.sh
scripts/build-virgl-server.sh
```

Prebuilt tracked artifacts include `libpnix-proot.so`, `libpnix-loader.so`, `libpnix-xwayland.so`, and `libtermux.so` for `arm64-v8a` and `x86_64`. The WLDroid compositor AAR currently contains only `arm64-v8a`. If you rebuild any native artifact, commit the updated binary together with its source change and verify the APK still builds and runs.

### Tests and verification expectations

- Core JVM test suites cover pipeline/rootfs, PRoot command construction, Desktop Entry parsing, Doctor/Repair, bridge protocols, PCM, display resolution/scale/viewport geometry/safe insets, i18n key parity, terminal behavior, GPU mode planning, video decode protocol, and V4L2 shim packaging. Run `./gradlew :app:testDebugUnitTest` after changes; fix tests rather than weakening assertions (for example, distinguish `PULSE_LATENCY_MSEC:-30}` from the valid `...:-300}`).
- Instrumented Compose tests (`PnixUiBehaviorTest`, `DisplayResolutionInstrumentedTest`, and related device tests) verify Settings, Apps, App details, Terminal, adaptive navigation, and persistence.
- For user-facing behavior, verify on a connected device through the actual UI using simulated input (`adb shell input tap/swipe/keyevent`). Do not bypass the Activity/compositor to call low-level launch helpers as acceptance proof.
- Useful manual smoke checks:
  - Launch an app from the Apps catalog or a pinned Desktop Entry shortcut; confirm process launch in Logcat, Wayland frame updates, and audio through the host bridge.
  - Confirm Turnip Direct reports GPU activity (`/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage`, frequency) and no `drm-shim` preload; confirm VirGL modes do use the VirGL server.
  - Confirm nonexistent guest paths return `No such file or directory`, not `bad file descriptor`, when seccomp acceleration is enabled.
  - Open/close/background/restore windows in single-app and multi-window modes; resize via freeform; verify no crash and audio continues in the background.
  - Start a new guest window (for example Chromium) and confirm it opens a new Android task, not a replacement/crash of the old one.
  - Press Back inside a guest window and confirm guest Escape handling while Pnixgene stays foreground; swipe from the left edge to open the app drawer/controls.
  - Verify IME appears only after guest text-input request/explicit keyboard action, and that Enter/Backspace/IME actions reach the guest.
  - Run environment health check and repair on a fresh rootfs.
- When a request names edge cases, run tiny focused tests for each named input/ordering/limit; keep unit tests deterministic and Android-free where possible.
- Do not leave temporary probe logs in native code or app logs. Debug logging that is needed for diagnostics must be one-shot/rate-limited and documented; remove ad-hoc per-frame counters before committing.

## Known boundaries

- WLDroid compositor AAR is arm64-only today; x86_64 emulator builds can render the app shell/settings but cannot start the Wayland compositor.
- Rootfs download and apt installs need internet access. Fixed LXC snapshot metadata lives in `LxcDebian13`; update tests together with any snapshot change.
- Auto display resolution fills physical pixels and may place guest UI under rounded corners/cutouts; host overlays handle safe areas.
- Fractional scale depends on guest toolkit support; legacy X11 clients may only honor integer/native scale.
- Synthetic DRM sysfs/dev views cover the common `/dev/dri` and `/sys/class/drm` probing paths (`msm_drm`); apps that probe unrelated sysfs/vendor paths may still miss the GPU.
- Hardware decode support is limited to apps that use the V4L2 M2M shim; other codec paths can remain CPU-decoded or unsupported.
- Multi-window mode provides four independent slots; additional top-levels are separate tasks backed by auxiliary outputs. New launches do not evict occupied slots.
- Terminal PTY/ANSI emulation is for interactive shell use; display resolution/scale do not change terminal grid metrics.
- PRoot seccomp/Android app-policy interactions are sensitive to Android release differences. Keep `PROOT_NO_SECCOMP` unset unless explicitly testing a regression, and preserve the PnixRoot translation-error sysexit fix. The `SIGSYS` emulation path must remain compatible with Android 17 app seccomp traps.

## Documentation maintenance

- `README.md` is the English product overview and quick start.
- `README.zh-CN.md` is the Simplified Chinese product overview; keep the structure and feature claims aligned.
- `AGENTS.md` (this file) holds internal architecture, build, test, maintenance rules, and engineering invariants.
- When user-visible features, supported platforms, build prerequisites, or known limitations change, update all three documents and commit them with the related code.
