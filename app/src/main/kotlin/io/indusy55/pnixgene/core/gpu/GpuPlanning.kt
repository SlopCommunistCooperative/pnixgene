package io.indusy55.pnixgene.core.gpu

import nu.shel.wldroid.virgl.GpuMode

/** Hardware facts used to resolve the guest GPU rendering mode. */
data class GpuCapabilities(
  /** `/dev/kgsl-3d0` can be opened by the app process. */
  val kgslAccessible: Boolean = false,
  /** A Qualcomm Adreno GPU is exposed through KGSL. */
  val adrenoGpu: Boolean = false,
  /** Android advertises Vulkan hardware support. */
  val vulkanSupported: Boolean = false,
  /** The bundled `virgl_test_server` binary exists for this ABI. */
  val virglServerAvailable: Boolean = false,
)

/**
 * Pure GPU mode resolution and guest environment planning. Shared by the host launcher and
 * JVM unit tests so mode selection never depends on executing PRoot.
 */
object GuestGpuPlanner {
  /** Bump when the bundled guest shim/setup contract changes; invalidates rootfs setup caches. */
  const val SETUP_REVISION = 2

  val selectableModes: List<GpuMode> =
    listOf(
      GpuMode.AUTO,
      GpuMode.VIRGL_GLES,
      GpuMode.VIRGL_ZINK,
      GpuMode.TURNIP_DIRECT,
      GpuMode.SOFTWARE,
    )

  /**
   * Resolve [requested] against [capabilities].
   *
   * Auto prefers VirGL GLES because it translates through the host's EGL/GLES driver and works
   * across Adreno generations without requiring a guest Turnip ICD matching the exact SoC.
   * Turnip Direct remains an explicit choice (and an auto fallback only when VirGL is absent).
   * Venus is not shipped in the current VirGL server build and falls back to auto.
   */
  fun resolve(requested: GpuMode, capabilities: GpuCapabilities): GpuMode {
    val auto =
      when {
        capabilities.virglServerAvailable -> GpuMode.VIRGL_GLES
        capabilities.kgslAccessible && capabilities.adrenoGpu -> GpuMode.TURNIP_DIRECT
        else -> GpuMode.SOFTWARE
      }
    return when (requested) {
      GpuMode.AUTO,
      GpuMode.VENUS -> auto
      GpuMode.VIRGL_GLES,
      GpuMode.VIRGL_ZINK -> if (capabilities.virglServerAvailable) requested else auto
      GpuMode.TURNIP_DIRECT ->
        if (capabilities.kgslAccessible && capabilities.adrenoGpu) requested else auto
      GpuMode.SOFTWARE -> GpuMode.SOFTWARE
      else -> auto
    }
  }

  /** Guest environment variables for a resolved mode (never [GpuMode.AUTO]). */
  fun buildEnvironment(mode: GpuMode): Map<String, String> {
    val env = linkedMapOf<String, String>()
    env["WLDROID_GPU_MODE"] = mode.name
    when (mode) {
      GpuMode.SOFTWARE -> env["LIBGL_ALWAYS_SOFTWARE"] = "1"
      GpuMode.VIRGL_GLES -> {
        // GTK4 wayland-EGL asks Mesa's swrast loader for a GL driver. Without forcing virpipe
        // it picks llvmpipe and burns CPU in software rendering.
        // The vtest/virpipe Gallium driver speaks to virgl_test_server over the vtest socket.
        env["LIBGL_ALWAYS_SOFTWARE"] = "1"
        env["GALLIUM_DRIVER"] = "virpipe"
        env["MESA_GL_VERSION_OVERRIDE"] = "3.3"
        env["MESA_GLES_VERSION_OVERRIDE"] = "3.2"
        env["VTEST_SOCK"] = "/tmp/.virgl_test"
        env["VTEST_SOCKET_NAME"] = "/tmp/.virgl_test"
        // GTK4.18 removed the old "gl" renderer name; "ngl" is the supported OpenGL renderer.
        env["GSK_RENDERER"] = "ngl"
      }
      GpuMode.VIRGL_ZINK -> {
        env["MESA_GL_VERSION_OVERRIDE"] = "4.0"
        env["MESA_GLES_VERSION_OVERRIDE"] = "3.2"
        env["VTEST_SOCK"] = "/tmp/.virgl_test"
        env["VK_DRIVER_FILES"] = "/usr/share/vulkan/icd.d/lvp_icd.json"
        env["GSK_RENDERER"] = "ngl"
      }
      GpuMode.TURNIP_DIRECT -> {
        // Mesa's Freedreno Gallium and Turnip drivers talk to /dev/kgsl-3d0 directly.
        // No Zink translation is needed on Adreno 8xx with the KGSL-enabled Mesa build.
        env["MESA_LOADER_DRIVER_OVERRIDE"] = "kgsl"
        // Prefer the Vulkan GSK renderer on Turnip over the experimental Mesa KGSL
        // GLES path so GTK apps share the Freedreno Vulkan backend.
        env["MESA_VK_WSI_PRESENT_MODE"] = "fifo"
        env["vblank_mode"] = "2"
        env["VK_DRIVER_FILES"] = "/usr/share/vulkan/icd.d/freedreno_icd.aarch64.json"
        env["GSK_RENDERER"] = "vulkan"
      }
      GpuMode.VENUS -> {
        env["GALLIUM_DRIVER"] = "zink"
        env["MESA_GL_VERSION_OVERRIDE"] = "4.0"
        env["MESA_GLES_VERSION_OVERRIDE"] = "3.2"
        env["VK_DRIVER_FILES"] = "/usr/share/vulkan/icd.d/virtio_icd.json"
        env["VTEST_SOCK"] = "/tmp/.virgl_test"
      }
      GpuMode.AUTO -> error("GPU mode must be resolved before building the guest environment")
    }
    return env
  }

  /** Expected files under the rootfs after setup completes successfully. */
  fun requiredShimFiles(rootfsPath: String, mode: GpuMode): List<String> {
    val files =
      mutableListOf(
        "usr/lib/aarch64-linux-gnu/libdrm-shim.so",
        "opt/wldroid/lib/libdrm.so.2",
      )
    if (mode == GpuMode.VIRGL_GLES || mode == GpuMode.VIRGL_ZINK || mode == GpuMode.VENUS) {
      files += "opt/wldroid/lib/libEGL.so.1"
    }
    return files.map { "$rootfsPath/$it" }
  }
}
