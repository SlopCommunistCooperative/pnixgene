#!/bin/bash
# Usage: pnix-audio-session <guest-executable> [args...]  (PNIX_PULSE_PORT selects TCP port)
set -u

ORIG_ARGS=("$@")
PORT="${PNIX_PULSE_PORT:-}"
if [ -z "$PORT" ]; then
  exec "${ORIG_ARGS[@]}"
fi
case "$PORT" in
  ''|*[!0-9]*) exec "${ORIG_ARGS[@]}" ;;
esac

BASE_RUNTIME="${XDG_RUNTIME_DIR:-/tmp}"
AUDIO_RUNTIME="$BASE_RUNTIME/a$PORT"
PULSE_SERVER_URL="tcp:127.0.0.1:$PORT"
LOG="/tmp/pnix-audio-$PORT.log"

PW_PID=""
WP_PID=""
PULSE_PID=""
PLAY_PID=""
MIC_PID=""
APP_PID=""

cleanup() {
  trap - EXIT INT TERM HUP
  if [ -n "$APP_PID" ]; then
    kill "$APP_PID" 2>/dev/null || true
    APP_PID=""
  fi
  for pid in "$PLAY_PID" "$MIC_PID"; do
    if [ -n "$pid" ]; then
      kill -TERM -- "-$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null || true
    fi
  done
  for pid in "$PULSE_PID" "$WP_PID" "$PW_PID"; do
    if [ -n "$pid" ]; then
      kill "$pid" 2>/dev/null || true
    fi
  done
  for pid in "$PLAY_PID" "$MIC_PID"; do
    if [ -n "$pid" ]; then
      kill -KILL -- "-$pid" 2>/dev/null || true
    fi
  done
  for pid in "$PULSE_PID" "$WP_PID" "$PW_PID"; do
    if [ -n "$pid" ]; then
      kill -KILL "$pid" 2>/dev/null || true
    fi
  done
  wait 2>/dev/null || true
  rm -rf "$AUDIO_RUNTIME" 2>/dev/null || true
}

trap cleanup EXIT INT TERM HUP

need_tools() {
  for tool in "$@"; do
    command -v "$tool" >/dev/null 2>&1 || return 1
  done
  return 0
}

fallback_exec() {
  if [ -s "$LOG" ]; then
    echo "pnix-audio-session: audio stack unavailable; continuing without sound" >&2
    tail -n 8 "$LOG" >&2 || true
  fi
  trap - EXIT INT TERM HUP
  cleanup
  exec "${ORIG_ARGS[@]}"
}

if need_tools pipewire pipewire-pulse wireplumber pactl parec pacat socat setsid; then
  : > "$LOG"
  rm -rf "$AUDIO_RUNTIME"
  mkdir -p \
    "$AUDIO_RUNTIME/config/pipewire/pipewire.conf.d" \
    "$AUDIO_RUNTIME/config/pipewire/pipewire-pulse.conf.d" \
    "$AUDIO_RUNTIME/config/wireplumber/wireplumber.conf.d" \
    "$AUDIO_RUNTIME/state"
  chmod 700 "$AUDIO_RUNTIME" 2>/dev/null || true

  # The app keeps seeing WAYLAND_DISPLAY / DISPLAY unchanged while XDG_RUNTIME_DIR
  # points at this private audio directory. Relative symlinks keep the Wayland socket
  # reachable through the bind mount on the host kernel as well as inside PRoot.
  if [ -n "${WAYLAND_DISPLAY:-}" ]; then
    case "$WAYLAND_DISPLAY" in
      */*) ;;
      *) ln -sfn "../$WAYLAND_DISPLAY" "$AUDIO_RUNTIME/$WAYLAND_DISPLAY" 2>/dev/null || true ;;
    esac
  fi

  cat > "$AUDIO_RUNTIME/config/pipewire/pipewire.conf.d/99-pnix.conf" <<'CONF'
context.properties = {
  module.portal = false
  module.jackdbus-detect = false
  module.x11.bell = false
  module.rt = false
  default.clock.rate = 48000
  default.clock.quantum = 2048
}
module.access.args = {
  access.socket = {
    pipewire-0 = "unrestricted"
    pipewire-0-manager = "unrestricted"
  }
}
CONF

  cat > "$AUDIO_RUNTIME/config/pipewire/pipewire-pulse.conf.d/99-pnix.conf" <<CONF
pulse.properties = {
  server.address = [ "unix:native" "tcp:127.0.0.1:$PORT" ]
  pulse.idle.timeout = 0
}
CONF

  cat > "$AUDIO_RUNTIME/config/wireplumber/wireplumber.conf.d/99-pnix.conf" <<'CONF'
wireplumber.profiles = {
  main = {
    check.no-media-session = disabled
    hardware.audio = disabled
    hardware.bluetooth = disabled
    hardware.video-capture = disabled
    support.session-services = disabled
    support.reserve-device = disabled
    script.client.access-default = disabled
  }
}
CONF

  wp_env() {
    env HOME="${HOME:-/root}" \
      XDG_RUNTIME_DIR="$AUDIO_RUNTIME" \
      XDG_CONFIG_HOME="$AUDIO_RUNTIME/config" \
      XDG_STATE_HOME="$AUDIO_RUNTIME/state" \
      "$@"
  }
  pulse_env() {
    env HOME="${HOME:-/root}" \
      XDG_RUNTIME_DIR="$AUDIO_RUNTIME" \
      XDG_CONFIG_HOME="$AUDIO_RUNTIME/config" \
      XDG_STATE_HOME="$AUDIO_RUNTIME/state" \
      PULSE_SERVER="$PULSE_SERVER_URL" \
      "$@"
  }

  env HOME="${HOME:-/root}" XDG_RUNTIME_DIR="$AUDIO_RUNTIME" XDG_CONFIG_HOME="$AUDIO_RUNTIME/config" XDG_STATE_HOME="$AUDIO_RUNTIME/state" \
    pipewire >>"$LOG" 2>&1 &
  PW_PID=$!
  for i in $(seq 1 50); do
    [ -S "$AUDIO_RUNTIME/pipewire-0" ] && break
    kill -0 "$PW_PID" 2>/dev/null || break
    sleep 0.1
  done
  if [ ! -S "$AUDIO_RUNTIME/pipewire-0" ]; then
    echo "pnix-audio-session: PipeWire daemon failed to start" >>"$LOG"
    fallback_exec
  fi

  env HOME="${HOME:-/root}" XDG_RUNTIME_DIR="$AUDIO_RUNTIME" XDG_CONFIG_HOME="$AUDIO_RUNTIME/config" XDG_STATE_HOME="$AUDIO_RUNTIME/state" \
    wireplumber >>"$LOG" 2>&1 &
  WP_PID=$!
  WP_READY=0
  for i in $(seq 1 40); do
    if wp_env timeout -s KILL 1 wpctl status >/dev/null 2>&1; then
      WP_READY=1
      break
    fi
    kill -0 "$WP_PID" 2>/dev/null || break
    sleep 0.1
  done
  if [ "$WP_READY" != "1" ]; then
    echo "pnix-audio-session: WirePlumber failed to initialize" >>"$LOG"
    fallback_exec
  fi
  # Let WirePlumber publish its default metadata before pipewire-pulse connects.
  sleep 0.3

  env HOME="${HOME:-/root}" XDG_RUNTIME_DIR="$AUDIO_RUNTIME" XDG_CONFIG_HOME="$AUDIO_RUNTIME/config" XDG_STATE_HOME="$AUDIO_RUNTIME/state" \
    pipewire-pulse >>"$LOG" 2>&1 &
  PULSE_PID=$!
  PULSE_READY=0
  for i in $(seq 1 50); do
    if pulse_env timeout -s KILL 1 pactl info >/dev/null 2>&1; then
      PULSE_READY=1
      break
    fi
    kill -0 "$PULSE_PID" 2>/dev/null || break
    sleep 0.1
  done
  if [ "$PULSE_READY" != "1" ]; then
    echo "pnix-audio-session: pipewire-pulse failed on TCP $PORT" >>"$LOG"
    fallback_exec
  fi

  pulse_env pactl load-module module-null-sink \
    sink_name=pnix_output sink_properties=device.description=PnixOutput \
    rate=48000 channels=2 format=s16le >/dev/null 2>&1 || true
  pulse_env pactl load-module module-null-sink \
    sink_name=pnix_input sink_properties=device.description=PnixInput \
    rate=48000 channels=2 format=s16le >/dev/null 2>&1 || true

  SINKS_READY=0
  for i in $(seq 1 40); do
    SINKS="$(pulse_env pactl list short sinks 2>/dev/null || true)"
    if printf '%s\n' "$SINKS" | grep -q pnix_output && printf '%s\n' "$SINKS" | grep -q pnix_input; then
      SINKS_READY=1
      break
    fi
    sleep 0.05
  done
  if [ "$SINKS_READY" != "1" ]; then
    echo "pnix-audio-session: PipeWire null sinks were not created" >>"$LOG"
    fallback_exec
  fi
  pulse_env pactl set-default-sink pnix_output >/dev/null 2>&1 || true
  pulse_env pactl set-default-source pnix_input.monitor >/dev/null 2>&1 || true

  # Existing bridge endpoints keep the host PCM bridge protocol unchanged. PipeWire-Pulse
  # routes these streams through WirePlumber, using the monitor as the playback capture.
  env HOME="${HOME:-/root}" XDG_RUNTIME_DIR="$AUDIO_RUNTIME" PULSE_SERVER="$PULSE_SERVER_URL" \
    setsid bash -c 'exec 2>/dev/null; parec --device=pnix_output.monitor --format=s16le --rate=48000 --channels=2 --latency-msec=200 | socat - TCP:127.0.0.1:47616,forever,interval=1' >>"$LOG" 2>&1 &
  PLAY_PID=$!
  env HOME="${HOME:-/root}" XDG_RUNTIME_DIR="$AUDIO_RUNTIME" PULSE_SERVER="$PULSE_SERVER_URL" \
    setsid bash -c 'exec 2>/dev/null; socat TCP:127.0.0.1:47617,forever,interval=1 - | pacat --playback --device=pnix_input --format=s16le --rate=48000 --channels=1 --latency-msec=200' >>"$LOG" 2>&1 &
  MIC_PID=$!

  export XDG_RUNTIME_DIR="$AUDIO_RUNTIME"
  export PULSE_SERVER="$PULSE_SERVER_URL"
  export PULSE_LATENCY_MSEC="${PULSE_LATENCY_MSEC:-300}"

elif need_tools pulseaudio pactl parec pacat socat setsid; then
  : > "$LOG"
  RUNTIME="$BASE_RUNTIME/pnix-audio-$PORT"
  mkdir -p "$RUNTIME" 2>/dev/null || true
  chmod 700 "$RUNTIME" 2>/dev/null || true
  export PULSE_SERVER="$PULSE_SERVER_URL"
  export PULSE_LATENCY_MSEC="${PULSE_LATENCY_MSEC:-300}"

  pulseaudio --daemonize=no --exit-idle-time=-1 \
    --load="module-native-protocol-tcp listen=127.0.0.1 port=$PORT auth-anonymous=1 auth-ip-acl=127.0.0.1/32" \
    >>"$LOG" 2>&1 &
  PULSE_PID=$!
  PULSE_READY=0
  for i in $(seq 1 60); do
    if pactl info >/dev/null 2>&1; then
      PULSE_READY=1
      break
    fi
    kill -0 "$PULSE_PID" 2>/dev/null || break
    sleep 0.1
  done
  if [ "$PULSE_READY" = "1" ]; then
    pactl load-module module-null-sink sink_name=pnix_output sink_properties=device.description=PnixOutput rate=48000 channels=2 format=s16le >/dev/null 2>&1 || true
    pactl load-module module-null-sink sink_name=pnix_input sink_properties=device.description=PnixInput rate=48000 channels=2 format=s16le >/dev/null 2>&1 || true
    pactl set-default-sink pnix_output >/dev/null 2>&1 || true
    pactl set-default-source pnix_input.monitor >/dev/null 2>&1 || true
    setsid bash -c 'exec 2>/dev/null; parec --device=pnix_output.monitor --format=s16le --rate=48000 --channels=2 --latency-msec=200 | socat - TCP:127.0.0.1:47616,forever,interval=1' &
    PLAY_PID=$!
    setsid bash -c 'exec 2>/dev/null; socat TCP:127.0.0.1:47617,forever,interval=1 - | pacat --playback --device=pnix_input --format=s16le --rate=48000 --channels=1 --latency-msec=200' &
    MIC_PID=$!
  else
    echo "pnix-audio-session: PulseAudio bridge failed on TCP $PORT" >>"$LOG"
  fi
else
  exec "${ORIG_ARGS[@]}"
fi

"${ORIG_ARGS[@]}" &
APP_PID=$!
wait "$APP_PID"
STATUS=$?
APP_PID=""
exit "$STATUS"
