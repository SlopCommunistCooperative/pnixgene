# Pnixgene

Rootless Debian 13 (Trixie) for Android，包名 `io.indusy55.pnixgene`。

Pnixgene 不依赖 root，也不使用 VNC 或 Termux。它在 Android 应用私有目录内通过增强版 PRoot fork（**PnixRoot**）运行官方 LXC Debian 13 rootfs，并用 **WLDroid**（wlroots 的 Android 后端）把 Wayland/XWayland 客户端直接合成到 Compose Activity 的 `Surface` 上。

## 功能

- **Debian 13 rootfs**：固定 LXC 快照，支持断点续传、SHA-256 校验、后台解压与初始化。
- **PnixRoot**：PRoot 5.5.0 增强 fork，适配 Android 内核/信号语义，支持 `--link2symlink` 与静态 loader。
- **Wayland 显示桥**：WLDroid wlroots 合成器 + `libpnix-xwayland.so` 启动器，把 XWayland 和 Wayland 客户端连接到 `ANativeWindow`，无截屏/VNC 编码。
- **单应用模式（Single-app）**：所有窗口在同一个 Workbench Activity 内合成。
- **多窗口模式（Multi-window）**：每个应用使用独立的 `:win1`–`:win4` 槽位进程与 Activity，可被 Android 窗口管理器独立缩放/分屏/自由窗口管理。
- **输入法与输入桥**：Wayland text-input-v3 + XWayland 输入转发；Android 侧桥接服务处理 XDG `open`、`notify`、剪贴板。
- **音频桥**：控制通道 + AAudio PCM 播放/麦克风桥（端口 `47615`/`47616`/`47617`），令牌认证。
- **Desktop Entry**：扫描 rootfs 内的 `.desktop` 文件，构建应用目录，支持分类过滤、搜索、详情、启动与固定桌面快捷方式。
- **环境修复**：15 项健康检查（rootfs 身份、关键文件、usr-merge 符号链接、DNS、hosts、APT 源、桥接 helper、令牌、可执行权限、link2symlink、dpkg 状态、XWayland、音频包、runtime、存储空间），可自动修复的项一键修复，并可执行 `dpkg --configure -a`。
- **Material 3**：动态取色 + 亮/暗色方案、MD3 组件、Phone/Tablet/TV 自适应 `NavigationSuiteScaffold` + Navigation 3。
- **i18n**：英文默认、简体中文（`values-zh-rCN`），并声明 `localeConfig`。

## 架构

```text
┌────────────────────────── Android App (io.indusy55.pnixgene) ──────────────────────────┐
│ Compose UI (NavigationSuiteScaffold + Nav3)                                            │
│  Overview · Environments · Apps · Terminal · Settings · Workbench · AppWindow          │
│                                                                                        │
│ MainViewModel / WorkbenchViewModel / AppWindowViewModel                                │
│  ├─ EnvironmentInstaller ── LxcDownloader ── RootfsExtractor ── RootfsBootstrap        │
│  ├─ EnvironmentDoctor / EnvironmentRepairer                                            │
│  ├─ DesktopEntryCatalog / LaunchRouter / DesktopShortcutManager                        │
│  ├─ PnixRuntime / ProotCommandBuilder                                                  │
│  ├─ WaylandBridgeFactory ── WLDroid compositor (wlroots) + libpnix-xwayland.so         │
│  └─ BridgeService ── loopback control socket + AAudio PCM server                       │
└────────────────────────────────────────────────────────────────────────────────────────┘
              │ PRoot ptrace + binds                          │ sockets / tokens
              ▼                                               ▼
┌──────────────────────────── Debian 13 rootfs (app-private) ────────────────────────────┐
│ /usr/bin/...  →  XTerm / Firefox / Mousepad / X11 demos (Wayland or XWayland clients)  │
│ /usr/local/bin/{pnix-ctl,xdg-open,pnix-notify,pnix-clipboard,pnix-audio-*}             │
└────────────────────────────────────────────────────────────────────────────────────────┘
```

### 关键设计

- **为什么不直接用 PRoot 上游？** Android 的 SELinux、ptrace、缺少 `/proc/self/exe` 语义和符号链接限制需要针对性修补；`runtime/proot` 是基于 PRoot 5.5.0 的 fork，`runtime/xwayland/pnix_xwayland.c` 在 `fork/exec Xwayland` 时把 guest 侧 XWayland 包进 PnixRoot 并保留 Wayland/X11 socket FD。
- **为什么不用 VNC？** WLDroid 直接实现 Wayland 协议并把客户端 buffer 合成到 `ANativeWindow`，避免像素抓取与编码延迟。当前配置 `gpuMode = SOFTWARE`，兼容无 GPU 加速的设备和模拟器。
- **单应用 / 多窗口**：`WorkbenchViewModel` 在一个 Activity 内维护一个 compositor session；`LaunchRouter` 以轮转方式分配 `WindowSlot1Activity`…`WindowSlot4Activity`（各自独立进程与 taskAffinity），从而让 Chromebook/平板/桌面模式的窗口管理器把每个 Linux 应用当作独立 Android 窗口。
- **桥接安全**：guest helper 通过 loopback TCP 和 `/etc/pnix/bridge.token` 与宿主通信；令牌随机生成 32 位十六进制并仅保存在应用私有存储；协议采用行分隔 + Base64 参数。
- **rootfs 适配**：`RootfsBootstrap` 写入 DNS/hosts/APT 源、bridge helper、profile 与桌面 starter 安装脚本；`EnvironmentRepairer` 复用同一套文件写入逻辑修复缺失项。
- **固定镜像**：`LxcDebian13` 将 arm64/amd64 快照 `20261218_05:24` 的 URL、大小与 SHA-256 硬编码，避免远端目录漂移。

## 工程结构

```text
app/src/main/kotlin/io/indusy55/pnixgene/
  app/            AppGraph、MainViewModel、LaunchRouter、ShortcutManager、WaylandBridgeFactory
  bridge/         BridgeService、控制 socket、AAudio PCM、Android bridge actions
  core/
    bridge/       行协议与 PCM bridge server
    desktop/      Desktop Entry 解析、分类与目录扫描
    doctor/       健康检查与修复
    environment/  LXC 下载、解压、bootstrap、环境存储
    model/        数据模型、安装/健康/错误类型
    runtime/      PnixRoot 命令构建
    session/      LaunchPlanner、WindowSlots、ShortcutIds
  runtime/        Native 库定位与 PnixRuntime
  shortcut/       桌面快捷方式 trampoline Activity
  ui/             Compose Material 3 界面、NavigationSuite/Nav3 壳、预览与本地化文本
  window/         多窗口槽位 Activity
runtime/
  proot/          增强版 PRoot 源码 fork
  xwayland/       XWayland 启动 helper 源码
scripts/build-native.sh  使用 Android NDK 交叉编译 native 产物
third_party/wldroid-maven/  本地 Maven 仓库（WLDroid 0.0.5 + license/checksums）
app/src/test/     29 个 JVM 单测
app/src/androidTest/  Compose instrumentation UI 行为测试
```

## 构建

前置条件：

- JDK 17（例如 `JAVA_HOME=/path/to/jdk17`）
- Android SDK：Platform 36、Build-Tools 36+
- Android NDK 30.0.16248370（仅在重建 native 库时需要）
- 重新构建 native 库时还需 `curl`、`tar`、`rsync`

```bash
export JAVA_HOME=/path/to/jdk17

# 编译 Debug APK
./gradlew :app:assembleDebug

# 运行 JVM 单测
./gradlew :app:testDebugUnitTest

# 在已连接的模拟器/设备上运行 Compose UI 测试
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=io.indusy55.pnixgene.ui.PnixUiBehaviorTest

# 重新生成 native 桥接库（输出到 app/src/main/jniLibs/<abi>/）
ANDROID_NDK_HOME="$HOME/Android/Sdk/ndk/30.0.16248370" scripts/build-native.sh
```

已提交预编译的 `libpnix-proot.so`、`libpnix-loader.so`、`libpnix-xwayland.so`（`arm64-v8a` 与 `x86_64`），因此普通构建不需要 NDK。

## 运行流程

1. 启动应用，在 **Overview** 或 **Environments** 点击“Install Debian 13”。应用从 `images.linuxcontainers.org` 下载固定快照，完成后台 SHA-256 校验、解压、写 bootstrap 配置并执行环境检查。
2. 进入 **Environment** 详情页查看健康分数，按需修复告警或安装桌面 starter 包（XWayland、XTerm、X11 demos、Mousepad、PulseAudio、socat、Mesa 软件渲染与字体）。
3. 在 **Apps** 扫描 Desktop Entry，搜索/过滤并启动应用；在 **App detail** 固定到桌面。
4. 在 **Settings** 切换 Single-app / Multi-window、音频桥开关与录音/通知权限。
5. **Terminal** 在 rootfs 内通过 PnixRoot 执行命令；**Workbench** 展示 Wayland/XWayland 会话。

## 测试与验证

- **JVM 单测**：`EnvironmentPipelineTest`（固定 LXC 元数据、Range 续传、SHA-256、tar.xz 解压、失败重试、bootstrap）、`RuntimeSessionTest`（ProotCommandBuilder 参数/bind/env、launch plan、窗口槽位、快捷方式 ID）、`DesktopEntryTest`、`DoctorRepairTest`、`BridgeTest`（控制协议、PCM 流）、`I18nResourcesTest`（中英字符串键对齐）。
- **Compose UI 测试**：`PnixUiBehaviorTest` 在设备/模拟器上用 fake 回调验证 Settings、Apps 搜索与启动、App detail、Terminal 命令提交以及 NavigationSuite/Nav3 顶层导航。
- **Compose Preview**：`android preview render :app --fqn=...` 可渲染 Overview 深/浅色、Apps、EnvironmentDetail、Settings、Terminal、AppDetail 等页面；手机/平板宽度由 `@Preview(widthDp=...)` 覆盖。
- **APK**：`app/build/outputs/apk/debug/app-debug.apk`。

## 已知边界

- Wayland 合成使用软件 GPU 路径；需要 guest 内存在 `/usr/bin/Xwayland` 才启用 XWayland，否则应用以纯 Wayland 模式启动。
- 每个多窗口槽位对应独立进程；最多同时 4 个槽位，新启动会复用槽位。
- 从 `images.linuxcontainers.org` 安装需要网络；首次安装大小约 86–89 MB（rootfs 压缩包）。
