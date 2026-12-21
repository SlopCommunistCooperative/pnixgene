/*
 * Pnixgene PTY bridge.
 *
 * Creates a real Unix PTY and forks the PnixRoot/PRoot executable attached to the slave side as
 * its controlling terminal. The Android app keeps the master fd and gets raw interactive
 * terminal semantics: line discipline, signals (Ctrl-C), window size changes (TIOCSWINSZ) and
 * terminal emulation sequences (colors, cursor movement, fullscreen TUI apps).
 */
#include <jni.h>

#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/syscall.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

static void free_string_array(char **items, jsize count) {
  if (items == NULL) return;
  for (jsize i = 0; i < count; i++) {
    free(items[i]);
  }
  free(items);
}

static char **to_string_array(JNIEnv *env, jobjectArray array, jsize *count_out) {
  if (array == NULL) return NULL;
  jsize count = (*env)->GetArrayLength(env, array);
  char **items = calloc((size_t) count + 1, sizeof(char *));
  if (items == NULL) return NULL;
  for (jsize i = 0; i < count; i++) {
    jstring value = (jstring) (*env)->GetObjectArrayElement(env, array, i);
    if (value == NULL) {
      items[i] = strdup("");
    } else {
      const char *utf = (*env)->GetStringUTFChars(env, value, NULL);
      if (utf == NULL) {
        (*env)->DeleteLocalRef(env, value);
        free_string_array(items, count);
        return NULL;
      }
      items[i] = strdup(utf);
      (*env)->ReleaseStringUTFChars(env, value, utf);
      (*env)->DeleteLocalRef(env, value);
    }
    if (items[i] == NULL) {
      free_string_array(items, count);
      return NULL;
    }
  }
  items[count] = NULL;
  if (count_out != NULL) *count_out = count;
  return items;
}

JNIEXPORT jint JNICALL
Java_io_indusy55_pnixgene_terminal_PnixPty_createProcess(
    JNIEnv *env,
    jclass clazz,
    jobjectArray argv_array,
    jobjectArray envp_array,
    jint rows,
    jint cols,
    jintArray out_pid_array) {
  (void) clazz;
  if (argv_array == NULL || envp_array == NULL || out_pid_array == NULL) return -1;
  if ((*env)->GetArrayLength(env, out_pid_array) < 1) return -1;

  jint *out_pid = (*env)->GetIntArrayElements(env, out_pid_array, NULL);
  if (out_pid == NULL) return -1;
  out_pid[0] = -1;

  jsize argc = 0;
  jsize envc = 0;
  char **argv = to_string_array(env, argv_array, &argc);
  char **envp = to_string_array(env, envp_array, &envc);
  int master_fd = -1;
  int slave_fd = -1;
  char slave_name[128];
  pid_t pid = -1;

  if (argv == NULL || envp == NULL || argc < 1) goto fail;

  rows = rows < 1 ? 24 : rows;
  cols = cols < 1 ? 80 : cols;

  master_fd = posix_openpt(O_RDWR | O_NOCTTY | O_CLOEXEC);
  if (master_fd < 0) goto fail;
  if (grantpt(master_fd) != 0 || unlockpt(master_fd) != 0) goto fail;
  if (ptsname_r(master_fd, slave_name, sizeof(slave_name)) != 0) goto fail;

  slave_fd = open(slave_name, O_RDWR | O_NOCTTY | O_CLOEXEC);
  if (slave_fd < 0) goto fail;

  struct winsize ws;
  memset(&ws, 0, sizeof(ws));
  ws.ws_row = (unsigned short) rows;
  ws.ws_col = (unsigned short) cols;
  ws.ws_xpixel = 0;
  ws.ws_ypixel = 0;
  if (ioctl(master_fd, TIOCSWINSZ, &ws) != 0) goto fail;

  pid = fork();
  if (pid < 0) goto fail;

  if (pid == 0) {
    /* Child: stay async-signal-safe until execve(). */
    sigset_t empty;
    sigemptyset(&empty);
    sigprocmask(SIG_SETMASK, &empty, NULL);

    /*
     * Reset only ordinary signals inherited across exec. Leave the ART/libsigchain
     * debugging signals (SIGSEGV, SIGBUS, SIGILL, SIGFPE, SIGABRT, SIGTRAP) alone so
     * this pre-exec path does not trigger ART signal-chain logging.
     */
    static const int reset_signals[] = {
        SIGHUP, SIGINT, SIGQUIT, SIGPIPE, SIGALRM, SIGTERM, SIGCHLD,
        SIGWINCH, SIGTSTP, SIGTTIN, SIGTTOU, SIGUSR1, SIGUSR2,
    };
    struct sigaction default_action;
    memset(&default_action, 0, sizeof(default_action));
    default_action.sa_handler = SIG_DFL;
    sigemptyset(&default_action.sa_mask);
    for (size_t i = 0; i < sizeof(reset_signals) / sizeof(reset_signals[0]); i++) {
      sigaction(reset_signals[i], &default_action, NULL);
    }

    setsid();
    ioctl(slave_fd, TIOCSCTTY, 0);
    ioctl(slave_fd, TIOCSWINSZ, &ws);

    if (dup2(slave_fd, STDIN_FILENO) < 0 || dup2(slave_fd, STDOUT_FILENO) < 0 ||
        dup2(slave_fd, STDERR_FILENO) < 0) {
      _exit(127);
    }
    if (slave_fd > STDERR_FILENO) close(slave_fd);
    close(master_fd);

#ifdef __NR_close_range
    syscall(__NR_close_range, 3, ~0U, 0);
#else
    for (int fd = 3; fd < 4096; fd++) close(fd);
#endif

    execve(argv[0], argv, envp);
    _exit(127);
  }

  /* Parent. */
  close(slave_fd);
  slave_fd = -1;
  out_pid[0] = (jint) pid;
  (*env)->ReleaseIntArrayElements(env, out_pid_array, out_pid, 0);
  out_pid = NULL;

  free_string_array(argv, argc);
  free_string_array(envp, envc);
  return master_fd;

fail:
  if (slave_fd >= 0) close(slave_fd);
  if (master_fd >= 0) close(master_fd);
  if (out_pid != NULL) {
    out_pid[0] = -1;
    (*env)->ReleaseIntArrayElements(env, out_pid_array, out_pid, 0);
  }
  free_string_array(argv, argc);
  free_string_array(envp, envc);
  return -1;
}

JNIEXPORT jint JNICALL
Java_io_indusy55_pnixgene_terminal_PnixPty_readFd(
    JNIEnv *env,
    jclass clazz,
    jint fd,
    jbyteArray buffer,
    jint offset,
    jint length) {
  (void) clazz;
  if (fd < 0 || buffer == NULL || offset < 0 || length <= 0) return -1;
  jsize size = (*env)->GetArrayLength(env, buffer);
  if (offset > size || length > size - offset) return -1;
  jbyte *bytes = (*env)->GetByteArrayElements(env, buffer, NULL);
  if (bytes == NULL) return -1;
  jint result;
  do {
    result = (jint) read((int) fd, bytes + offset, (size_t) length);
  } while (result < 0 && errno == EINTR);
  (*env)->ReleaseByteArrayElements(env, buffer, bytes, 0);
  return result;
}

JNIEXPORT jint JNICALL
Java_io_indusy55_pnixgene_terminal_PnixPty_writeFd(
    JNIEnv *env,
    jclass clazz,
    jint fd,
    jbyteArray buffer,
    jint offset,
    jint length) {
  (void) clazz;
  if (fd < 0 || buffer == NULL || offset < 0 || length <= 0) return -1;
  jsize size = (*env)->GetArrayLength(env, buffer);
  if (offset > size || length > size - offset) return -1;
  jbyte *bytes = (*env)->GetByteArrayElements(env, buffer, NULL);
  if (bytes == NULL) return -1;
  jint written = 0;
  while (written < length) {
    ssize_t chunk = write((int) fd, bytes + offset + written, (size_t) (length - written));
    if (chunk < 0) {
      if (errno == EINTR) continue;
      written = -1;
      break;
    }
    if (chunk == 0) break;
    written += (jint) chunk;
  }
  (*env)->ReleaseByteArrayElements(env, buffer, bytes, 0);
  return written;
}

JNIEXPORT jint JNICALL
Java_io_indusy55_pnixgene_terminal_PnixPty_resize(
    JNIEnv *env,
    jclass clazz,
    jint fd,
    jint rows,
    jint cols) {
  (void) env;
  (void) clazz;
  if (fd < 0 || rows < 1 || cols < 1) return -1;
  struct winsize ws;
  memset(&ws, 0, sizeof(ws));
  ws.ws_row = (unsigned short) rows;
  ws.ws_col = (unsigned short) cols;
  return ioctl((int) fd, TIOCSWINSZ, &ws);
}

JNIEXPORT jint JNICALL
Java_io_indusy55_pnixgene_terminal_PnixPty_waitForPid(
    JNIEnv *env,
    jclass clazz,
    jint pid) {
  (void) env;
  (void) clazz;
  if (pid <= 0) return -1;
  int status = 0;
  pid_t result;
  do {
    result = waitpid((pid_t) pid, &status, 0);
  } while (result < 0 && errno == EINTR);
  if (result < 0) return -1;
  if (WIFEXITED(status)) return WEXITSTATUS(status);
  if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
  return -1;
}

JNIEXPORT jint JNICALL
Java_io_indusy55_pnixgene_terminal_PnixPty_signalPid(
    JNIEnv *env,
    jclass clazz,
    jint pid,
    jint signal_number) {
  (void) env;
  (void) clazz;
  if (pid <= 0 || signal_number < 0) return -1;
  if (kill(-(pid_t) pid, signal_number) == 0) return 0;
  return kill((pid_t) pid, signal_number);
}

JNIEXPORT jint JNICALL
Java_io_indusy55_pnixgene_terminal_PnixPty_closeFd(
    JNIEnv *env,
    jclass clazz,
    jint fd) {
  (void) env;
  (void) clazz;
  if (fd < 0) return 0;
  return close((int) fd);
}
