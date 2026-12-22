# Pnixgene

Rootless Debian 13 (Trixie) for Android. Package: `io.indusy55.pnixgene`.

Pnixgene runs a Debian 13 LXC root filesystem inside the Android app's private storage using **PnixRoot**, an enhanced PRoot fork. Guest Wayland and XWayland applications are rendered directly into an Android `SurfaceView` by **WLDroid**, a wlroots-based compositor with an Android backend. No root access, no VNC/screen encoding, and no Termux app dependency are required; the built-in terminal uses trimmed Termux terminal libraries.

[简体中文](README.zh-CN.md) · [Development and agent guide](AGENTS.md)

## Features

### Rootless Debian 13 environment

- Installs a pinned Debian 13 rootfs snapshot from LXC with resumable download, SHA-256 verification, background extraction, and first-run bootstrap.
- Runs guest processes through PnixRoot with `--link2symlink`, a bundled loader, and Android 17 syscall/`SIGSYS` compatibility.
- Includes environment health checks and one-click repairs for rootfs layout, DNS, hosts, APT sources, helper permissions, dpkg state, bridge configuration, and storage.

### Display and GPU

- Hardware-accelerated GLES2 compositor with AHB zero-copy output to `SurfaceView`; CPU/pixman rendering remains available as a fallback.
- Output refresh rate follows the Android display through Choreographer VSync, including auxiliary outputs for additional guest windows.
- Synthetic DRM sysfs and device views expose the host GPU to Linux toolkits and applications running under PRoot.
- Selectable GPU modes:
  - **Auto** — uses VirGL GLES when available, otherwise Turnip Direct on supported Qualcomm devices, otherwise software rendering.
  - **VirGL GLES** — VirGL server with the host Android GLES backend.
  - **VirGL Zink** — VirGL server with a Vulkan/Zink backend.
  - **Turnip Direct** — direct Adreno/KGSL access with Mesa Freedreno/Turnip; Qualcomm devices only.
  - **Software** — CPU rendering without GPU acceleration.
- Optional V4L2 M2M video decoder shim forwarding supported guest decode requests to Android MediaCodec.

### Adaptive display and scaling

- **Auto resolution** uses the full physical display; fixed desktop and phone presets rotate with the window orientation and are letterboxed without changing the guest's logical resolution.
- **Display scale** from 0.5x to 3x uses Wayland output scale and `wp_fractional_scale_v1` so clients reflow instead of being bitmap-scaled.
- Immersive edge-to-edge host UI: Android status and navigation bars are hidden, with no persistent floating control covering guest content. Host overlays respect cutouts and rounded corners while the guest surface remains full-bleed.
- Touch, pointer, scroll, and hardware-key coordinates are mapped through the active output scale and Android view transform.

### Single-app and multi-window desktops

- **Single-app mode**: launching a Linux application opens an independent `WorkbenchActivity` task while the main Pnixgene Activity stays in Recents. Guest windows float inside the workbench and can be moved and resized.
- **Multi-window mode**: up to four independent window slots, each with its own Android task and process, can be resized, split-screen, or managed as freeform windows. Additional windows opened by a guest application create separate Android tasks through an auxiliary output and broker.
- Both modes support Recents restoration, background audio, and lifecycle cleanup when tasks are removed.
- Android Back is forwarded to the focused guest window as `Escape` instead of immediately backgrounding Pnixgene. An in-app drawer and window controls open from a left-edge gesture, and screen-edge touches are reserved for the guest.

### Input, IME, and terminal

- Wayland `text-input-v3` plus XWayland input forwarding for text, keys, clipboard, and editor actions.
- The soft keyboard opens only when a guest requests text input or when the user explicitly presses the keyboard control; tapping the guest surface does not pop it up.
- Built-in terminal backed by a real PTY, Termux terminal emulator/view components, ANSI/256-color support, scrollback, resize handling, IME, and an extended key bar.

### Audio

- Per-launch guest PulseAudio session on a private loopback TCP port, bridged to Android `AudioTrack` playback and `AudioRecord` microphone capture.
- A foreground `BridgeService` keeps playback alive when the Activity is in the background.
- Loopback bridge services use a random per-install token stored in app-private storage.

### Desktop integration

- Scans `.desktop` entries from the installed rootfs into an application catalog with search, categories, details, launch actions, and pinned home-screen shortcuts.

### UI and localization

- Material 3 UI with dynamic color, light/dark themes, and adaptive navigation (`NavigationSuiteScaffold` with Navigation 3).
- English by default and Simplified Chinese (`values-zh-rCN`) with aligned resources and per-app locale support.

## GPU mode selection

| Mode | Rendering path | Notes |
| --- | --- | --- |
| Auto | VirGL GLES → Turnip Direct → Software | Picks the best available mode from device capabilities |
| VirGL GLES | VirGL server + Android GLES | Works across Adreno generations |
| VirGL Zink | VirGL server + Vulkan/Zink | Uses host Vulkan through the VirGL server |
| Turnip Direct | Mesa Freedreno/Turnip + KGSL | Qualcomm Adreno only; bypasses the virtual VirGL bridge |
| Software | Pixman / llvmpipe | Fallback only; no GPU acceleration |

## Requirements

| Item | Requirement |
| --- | --- |
| Android | Android 10+ (API 29+), `targetSdk 36` |
| ABI | `arm64-v8a` for the Wayland GUI compositor; `x86_64` PnixRoot binaries are included for development |
| Root | Not required; works with SELinux enforcing |
| Network | Required for initial LXC rootfs download and guest package installation |
| Disk | About 86–89 MB for the compressed Debian 13 rootfs, plus guest packages and user data |

## Getting started

1. Build and install the Debug APK, or install a build provided to you.
2. Open Pnixgene and choose **Install Debian 13** on Overview or Environments.
3. Open the environment details and run health checks; apply repairs if needed.
4. Install the desktop starter packages offered by the app if you want XWayland, terminal utilities, X11 demos, PulseAudio helpers, fonts, and desktop applications.
5. Open **Apps**, scan Desktop Entries, and launch an application. Use the app detail screen to pin a desktop shortcut.
6. In **Settings**, choose single-app or multi-window mode, display resolution, display scale, GPU mode, audio bridge behavior, and permissions.
7. Use **Terminal** for a PTY Bash shell inside the rootfs.

## Build from source

```bash
export JAVA_HOME=/path/to/jdk17
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Rebuilding native libraries and the bundled compositor requires the Android NDK and additional tools; see [AGENTS.md](AGENTS.md) for the full toolchain, native build commands, test commands, architecture, and engineering invariants.

## Limitations

- The bundled WLDroid compositor AAR currently ships `arm64-v8a` only; `x86_64` devices can build and run the app shell but not the Wayland GUI compositor.
- GPU availability depends on the device and mode. Turnip Direct requires a Qualcomm Adreno GPU accessible through KGSL; VirGL modes require the bundled VirGL server.
- Guest applications that probe DRM through other sysfs paths beyond the synthetic `/sys/class/drm` view may not detect the GPU and fall back to software rendering.
- Video hardware decoding requires the guest application to use the provided V4L2 M2M shim; applications that only implement proprietary decode paths may still decode on the CPU.
- Multi-window mode supports up to four independent window slots. Additional windows from the same guest are opened as separate Android tasks through auxiliary outputs.
- Auto resolution fills the full physical display, so guest UIs may extend into rounded corners or cutouts. Only Pnixgene's own drawers, dialogs, and control panels avoid unsafe areas.
- Fractional scaling depends on guest client support; legacy X11 clients may still render at integer or native scale.
- Installing from the LXC image server and installing Debian packages require internet access.

## License

Pnixgene's own source code is licensed under the [MIT + NO CLAUDE License (MITNC-1.0)](https://github.com/the-shop/mitnc) (`LicenseRef-MITNC-1.0`). See [LICENSE](LICENSE) for the full terms.

Third-party components, including those under `third_party/` and `runtime/proot/`, retain their own upstream licenses and license files. See [AGENTS.md](AGENTS.md) for contributor and agent instructions.
