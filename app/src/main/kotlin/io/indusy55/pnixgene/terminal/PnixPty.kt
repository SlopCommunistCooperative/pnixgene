package io.indusy55.pnixgene.terminal

/**
 * JNI binding for libpnix-pty.so. The native library creates a Unix PTY, forks the PnixRoot/PRoot
 * executable on the slave side as a session leader with a controlling terminal, and exposes raw
 * master-fd I/O plus window-size updates to Kotlin.
 */
object PnixPty {
  val available: Boolean by lazy {
    runCatching { System.loadLibrary("pnix-pty") }.isSuccess
  }

  @JvmStatic
  external fun createProcess(
    argv: Array<String>,
    envp: Array<String>,
    rows: Int,
    columns: Int,
    outPid: IntArray,
  ): Int

  @JvmStatic
  external fun readFd(fd: Int, buffer: ByteArray, offset: Int, length: Int): Int

  @JvmStatic
  external fun writeFd(fd: Int, buffer: ByteArray, offset: Int, length: Int): Int

  @JvmStatic
  external fun resize(fd: Int, rows: Int, columns: Int): Int

  @JvmStatic
  external fun waitForPid(pid: Int): Int

  @JvmStatic
  external fun signalPid(pid: Int, signal: Int): Int

  @JvmStatic
  external fun closeFd(fd: Int): Int
}
