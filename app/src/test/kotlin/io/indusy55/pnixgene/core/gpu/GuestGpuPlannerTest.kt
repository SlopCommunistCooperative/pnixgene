package io.indusy55.pnixgene.core.gpu

import nu.shel.wldroid.virgl.GpuMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestGpuPlannerTest {
  private val virglAndAdreno =
    GpuCapabilities(kgslAccessible = true, adrenoGpu = true, vulkanSupported = true, virglServerAvailable = true)

  @Test
  fun autoPrefersVirglThenTurnipThenSoftware() {
    assertEquals(GpuMode.VIRGL_GLES, GuestGpuPlanner.resolve(GpuMode.AUTO, virglAndAdreno))
    assertEquals(
      GpuMode.TURNIP_DIRECT,
      GuestGpuPlanner.resolve(
        GpuMode.AUTO,
        GpuCapabilities(kgslAccessible = true, adrenoGpu = true, vulkanSupported = true),
      ),
    )
    assertEquals(GpuMode.SOFTWARE, GuestGpuPlanner.resolve(GpuMode.AUTO, GpuCapabilities()))
    // Turnip Direct ships its Vulkan driver; it needs KGSL/Adreno, not Android's Vulkan ICD.
    assertEquals(
      GpuMode.TURNIP_DIRECT,
      GuestGpuPlanner.resolve(GpuMode.AUTO, GpuCapabilities(kgslAccessible = true, adrenoGpu = true)),
    )
    assertEquals(
      GpuMode.SOFTWARE,
      GuestGpuPlanner.resolve(GpuMode.AUTO, GpuCapabilities(kgslAccessible = true, adrenoGpu = false)),
    )
  }

  @Test
  fun explicitVirglModesNeedVirglServer() {
    assertEquals(GpuMode.VIRGL_GLES, GuestGpuPlanner.resolve(GpuMode.VIRGL_GLES, virglAndAdreno))
    assertEquals(GpuMode.VIRGL_ZINK, GuestGpuPlanner.resolve(GpuMode.VIRGL_ZINK, virglAndAdreno))
    assertEquals(
      GpuMode.TURNIP_DIRECT,
      GuestGpuPlanner.resolve(GpuMode.VIRGL_ZINK, virglAndAdreno.copy(virglServerAvailable = false)),
    )
    assertEquals(
      GpuMode.SOFTWARE,
      GuestGpuPlanner.resolve(GpuMode.VIRGL_GLES, GpuCapabilities(virglServerAvailable = false)),
    )
  }

  @Test
  fun turnipDirectNeedsBothKgslAndAdreno() {
    assertEquals(GpuMode.TURNIP_DIRECT, GuestGpuPlanner.resolve(GpuMode.TURNIP_DIRECT, virglAndAdreno))
    assertEquals(
      GpuMode.VIRGL_GLES,
      GuestGpuPlanner.resolve(
        GpuMode.TURNIP_DIRECT,
        GpuCapabilities(kgslAccessible = false, adrenoGpu = true, virglServerAvailable = true),
      ),
    )
    assertEquals(
      GpuMode.SOFTWARE,
      GuestGpuPlanner.resolve(
        GpuMode.TURNIP_DIRECT,
        GpuCapabilities(kgslAccessible = true, adrenoGpu = false),
      ),
    )
  }

  @Test
  fun softwareAndVenusFallbacks() {
    assertEquals(GpuMode.SOFTWARE, GuestGpuPlanner.resolve(GpuMode.SOFTWARE, virglAndAdreno))
    assertEquals(GpuMode.VIRGL_GLES, GuestGpuPlanner.resolve(GpuMode.VENUS, virglAndAdreno))
    assertEquals(GpuMode.SOFTWARE, GuestGpuPlanner.resolve(GpuMode.VENUS, GpuCapabilities()))
  }

  @Test
  fun selectableModesExcludeUnsupportedVenus() {
    assertFalse(GpuMode.VENUS in GuestGpuPlanner.selectableModes)
    assertTrue(GpuMode.AUTO in GuestGpuPlanner.selectableModes)
    assertTrue(GpuMode.VIRGL_GLES in GuestGpuPlanner.selectableModes)
    assertTrue(GpuMode.TURNIP_DIRECT in GuestGpuPlanner.selectableModes)
    assertEquals(GuestGpuPlanner.selectableModes.size, GuestGpuPlanner.selectableModes.distinct().size)
  }

  @Test
  fun environmentMatchesResolvedMode() {
    val software = GuestGpuPlanner.buildEnvironment(GpuMode.SOFTWARE)
    assertEquals("SOFTWARE", software["WLDROID_GPU_MODE"])
    assertEquals("1", software["LIBGL_ALWAYS_SOFTWARE"])
    assertFalse("VTEST_SOCK" in software)

    val gles = GuestGpuPlanner.buildEnvironment(GpuMode.VIRGL_GLES)
    assertEquals("VIRGL_GLES", gles["WLDROID_GPU_MODE"])
    assertEquals("virpipe", gles["GALLIUM_DRIVER"])
    assertEquals("1", gles["LIBGL_ALWAYS_SOFTWARE"])
    assertEquals("/tmp/.virgl_test", gles["VTEST_SOCK"])
    assertEquals("/tmp/.virgl_test", gles["VTEST_SOCKET_NAME"])
    assertEquals("ngl", gles["GSK_RENDERER"])
    assertEquals("3.3", gles["MESA_GL_VERSION_OVERRIDE"])

    val zink = GuestGpuPlanner.buildEnvironment(GpuMode.VIRGL_ZINK)
    assertTrue(zink.getValue("VK_DRIVER_FILES").endsWith("lvp_icd.json"))
    assertEquals("4.0", zink["MESA_GL_VERSION_OVERRIDE"])

    val turnip = GuestGpuPlanner.buildEnvironment(GpuMode.TURNIP_DIRECT)
    assertEquals("kgsl", turnip["MESA_LOADER_DRIVER_OVERRIDE"])
    assertTrue(turnip.getValue("VK_DRIVER_FILES").endsWith("freedreno_icd.aarch64.json"))
    assertFalse("VTEST_SOCK" in turnip)
    assertFalse("GALLIUM_DRIVER" in turnip)
  }

  @Test(expected = IllegalStateException::class)
  fun autoCannotBuildEnvironment() {
    GuestGpuPlanner.buildEnvironment(GpuMode.AUTO)
  }

  @Test
  fun requiredShimFilesFollowModeContract() {
    val virgl = GuestGpuPlanner.requiredShimFiles("/rootfs", GpuMode.VIRGL_GLES)
    assertTrue("/rootfs/opt/wldroid/lib/libdrm.so.2" in virgl)
    assertTrue("/rootfs/opt/wldroid/lib/libEGL.so.1" in virgl)

    val turnip = GuestGpuPlanner.requiredShimFiles("/rootfs", GpuMode.TURNIP_DIRECT)
    assertTrue("/rootfs/usr/lib/aarch64-linux-gnu/libdrm-shim.so" in turnip)
    assertFalse("/rootfs/opt/wldroid/lib/libEGL.so.1" in turnip)

    assertTrue(GuestGpuPlanner.SETUP_REVISION >= 1)
  }
}
