# Pnixgene

面向 Android 的无 root Debian 13（Trixie）运行环境，包名 `io.indusy55.pnixgene`。

Pnixgene 在 Android 应用私有目录中，通过增强版 PRoot 分支 **PnixRoot** 运行 Debian 13 的 LXC rootfs，并用 **WLDroid**（带 Android 后端的 wlroots 合成器）把客户机中的 Wayland/XWayland 程序直接合成到 Activity 的 `SurfaceView`。无需 root，不使用 VNC/截屏编码，也不依赖 Termux 应用本身；内置终端使用裁剪后的 Termux 终端库。

[English](README.md) · [开发与代理指南](AGENTS.md)

## 功能

### 无 root Debian 13 环境

- 从 LXC 下载固定版本的 Debian 13 rootfs 快照，支持断点续传、SHA-256 校验、后台解压与首次启动 bootstrap。
- 通过 PnixRoot 运行客户机进程，支持 `--link2symlink`、内置 loader，并适配 Android 17 的系统调用与 `SIGSYS` 行为。
- 内置环境健康检查与一键修复，覆盖 rootfs 结构、DNS、hosts、APT 源、helper 权限、dpkg 状态、桥接配置与存储空间。

### 显示与 GPU

- GLES2 硬件加速合成器，通过 AHB 零拷贝输出到 `SurfaceView`；不可用时回退到 CPU/pixman 渲染。
- 合成器通过 Android Choreographer VSync 跟随屏幕刷新率，并为额外的客户机窗口维护辅助输出。
- 为客户机暴露合成的 DRM sysfs 与设备视图，使 Linux 工具链和程序能够识别宿主 GPU。
- 可选 GPU 模式：
  - **自动（Auto）**：优先 VirGL GLES；不可用时在支持的 Qualcomm 设备上使用 Turnip Direct；否则回退软件渲染。
  - **VirGL GLES**：VirGL server 加宿主 Android GLES 后端。
  - **VirGL Zink**：VirGL server 加 Vulkan/Zink 后端。
  - **Turnip Direct**：通过 KGSL 直接访问 Adreno GPU，使用 Mesa Freedreno/Turnip；仅支持 Qualcomm 设备。
  - **软件（Software）**：完全由 CPU 渲染，不使用 GPU 加速。
- 可选的 V4L2 M2M 视频解码 shim，把支持的客户机解码请求转发给 Android MediaCodec。

### 显示适配与缩放

- **自动分辨率**使用完整物理屏幕；固定桌面/手机分辨率预设会随窗口方向旋转，并按原生输出像素布局后等比缩放居中，不改变客户机逻辑分辨率。
- **显示缩放**支持 0.5x–3x，通过 Wayland `wl_output` 缩放和 `wp_fractional_scale_v1` 驱动客户机重新排版，而不是简单做位图缩放。
- 宿主界面采用沉浸式全面屏：隐藏 Android 状态栏与导航栏，不叠加会遮挡客户机内容的常驻悬浮控件；宿主抽屉、提示和面板避开圆角/挖孔，客户机画面保持全屏。
- 触摸、指针、滚轮与硬件按键坐标会经过当前输出缩放和 Android 视图变换映射，保证显示与触摸一致。

### 单应用与多窗口桌面

- **单应用模式**：启动 Linux 应用会打开独立的 `WorkbenchActivity` 任务，主程序仍保留在最近任务中。客户机窗口在工作台内以浮动窗口合成，可拖动标题栏移动、拖动右下角调整大小。
- **多窗口模式**：最多四个独立窗口槽位，各自拥有独立 Android 任务与进程，可自由缩放、分屏或作为自由窗口管理。客户机程序内部新建窗口时，会通过辅助输出与 broker 打开独立 Android 任务。
- 两种模式都支持最近任务恢复、后台音频，以及在任务被移除时清理合成器与关联窗口。
- Android 返回键会转发给当前客户机窗口（映射为 `Escape`），不会立即把 Pnixgene 切到后台；从左缘滑动可打开应用抽屉和窗口控制面板，屏幕边缘触控留给客户机。

### 输入法、输入桥与终端

- Wayland `text-input-v3` 与 XWayland 输入转发，支持文本、按键、剪贴板和编辑操作。
- 只有当客户机主动请求文本输入，或用户明确点击键盘控制时才会弹出软键盘；点击客户机画面不会自动拉起输入法。
- 内置终端基于真实 PTY 与裁剪的 Termux terminal-emulator/view，支持 ANSI/256 色、回滚缓冲、窗口尺寸同步、IME 和扩展按键栏。

### 音频

- 每次桌面应用启动都会使用独立回环 TCP 端口的客户机 PulseAudio 会话，桥接到 Android `AudioTrack` 播放与 `AudioRecord` 录音。
- 前台 `BridgeService` 在 Activity 进入后台后保持音频桥运行。
- 回环桥接服务使用安装时随机生成并保存在应用私有目录中的认证令牌。

### 桌面集成

- 扫描 rootfs 内的 `.desktop` 文件构建应用目录，支持搜索、分类、详情、启动以及固定 Android 桌面快捷方式。

### 界面与本地化

- Material 3 界面，支持动态取色、亮/暗主题，以及基于 `NavigationSuiteScaffold` + Navigation 3 的自适应导航。
- 默认英文并提供简体中文（`values-zh-rCN`），字符串资源保持一一对齐，支持应用级语言设置。

## GPU 模式说明

| 模式 | 渲染路径 | 说明 |
| --- | --- | --- |
| 自动 | VirGL GLES → Turnip Direct → Software | 根据设备能力选择可用模式 |
| VirGL GLES | VirGL server + Android GLES | 兼容多代 Adreno |
| VirGL Zink | VirGL server + Vulkan/Zink | 通过 VirGL server 使用宿主 Vulkan |
| Turnip Direct | Mesa Freedreno/Turnip + KGSL | 仅 Qualcomm Adreno，绕过虚拟 VirGL 桥 |
| 软件 | Pixman / llvmpipe | 仅作回退，不使用 GPU |

## 环境要求

| 项目 | 要求 |
| --- | --- |
| Android | Android 10+（API 29+），`targetSdk 36` |
| ABI | Wayland GUI 合成器当前提供 `arm64-v8a`；仓库同时包含 `x86_64` 的 PnixRoot 原生库用于开发 |
| Root | 不需要；可在 SELinux enforcing 下运行 |
| 网络 | 首次下载 LXC rootfs 与安装客户机软件包时需要联网 |
| 存储 | Debian 13 压缩 rootfs 约 86–89 MB，另加客户机软件与用户数据 |

## 使用流程

1. 构建并安装 Debug APK，或安装已有的构建产物。
2. 打开 Pnixgene，在总览或环境中点击“安装 Debian 13”。
3. 进入环境详情运行健康检查，按需执行修复。
4. 如需 XWayland、终端工具、X11 demo、PulseAudio helper、字体和桌面应用，安装应用提供的桌面 starter 包。
5. 进入“应用”扫描 Desktop Entry 并启动应用；可在应用详情页固定桌面快捷方式。
6. 在“设置”中选择单应用/多窗口、显示分辨率、显示缩放、GPU 模式、音频桥与权限。
7. 在“终端”中打开 rootfs 内的 PTY Bash 会话。

## 从源码构建

```bash
export JAVA_HOME=/path/to/jdk17
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

重建 native 库和内置合成器还需要 Android NDK 及额外工具；完整工具链、重建命令、测试方式、架构与工程约束见 [AGENTS.md](AGENTS.md)。

## 已知边界

- 仓库内的 WLDroid 合成器 AAR 目前只包含 `arm64-v8a`；`x86_64` 可以构建并运行应用外壳，但不能运行 Wayland GUI 合成器。
- GPU 能力取决于设备和所选模式。Turnip Direct 需要可通过 KGSL 访问的 Qualcomm Adreno GPU；VirGL 模式依赖内置 VirGL server。
- 若客户机程序通过合成的 `/sys/class/drm` 之外的其他 sysfs 路径探测 GPU，可能仍识别不到 GPU 而回退到软件渲染。
- 硬件视频解码需要客户机程序走提供的 V4L2 M2M shim；只使用私有解码路径的程序仍可能在 CPU 上解码。
- 多窗口模式最多支持四个独立窗口槽位；同一客户机程序打开的额外窗口会通过辅助输出以独立 Android 任务打开。
- 自动分辨率会铺满整个物理屏幕，因此客户机界面可能延伸到圆角或挖孔区域；只有 Pnixgene 自己的抽屉、对话框和控制面板会避开非安全区域。
- 分数缩放能力取决于客户机客户端；旧式 X11 客户端仍可能只按整数或原生缩放绘制。
- 从 LXC 镜像站下载 rootfs 与安装 Debian 软件包都需要网络连接。

## 许可证

Pnixgene 自有源码采用 [MIT + NO CLAUDE License（MITNC-1.0）](https://github.com/the-shop/mitnc)（`LicenseRef-MITNC-1.0`）授权，完整条款见 [LICENSE](LICENSE)。

第三方组件（包括 `third_party/` 与 `runtime/proot/` 下的组件）继续遵循各自的上游许可证，并保留其原有许可证文件。贡献者与代理约定见 [AGENTS.md](AGENTS.md)。
