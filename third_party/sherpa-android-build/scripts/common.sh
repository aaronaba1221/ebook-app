# Shared settings, sourced by the build scripts.
ROOT=${ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}
source "$ROOT/config/versions.env"
export ANDROID_SDK=${ANDROID_SDK:-/workspace/android-sdk}
# Hosted runners often export ANDROID_NDK pointing at a preinstalled, different
# revision. Prefer the pinned NDK under ANDROID_SDK when that directory exists.
_PINNED_NDK="$ANDROID_SDK/ndk/$NDK_VERSION"
if [ -d "$_PINNED_NDK" ]; then
  export ANDROID_NDK="$_PINNED_NDK"
else
  export ANDROID_NDK="${ANDROID_NDK:-$_PINNED_NDK}"
fi
CMAKE_BIN=${CMAKE_BIN:-$ANDROID_SDK/cmake/3.31.6/bin}
export PATH="$CMAKE_BIN:$PATH"
_avail=$(awk "/MemAvailable/{print int(\$2/1024)}" /proc/meminfo); JOBS=${JOBS:-$([ "$_avail" -ge 3000 ] && echo 2 || echo 1)}   # shared box: 2 max, 1 if <3 GB free
export CMAKE_BUILD_PARALLEL_LEVEL=$JOBS
SRC=$ROOT/src
# F-Droid srclibs (or a local unpacked tree) may set ORT_SRC / SHERPA_SRC before this file is sourced.
ORT_SRC=${ORT_SRC:-$SRC/onnxruntime-$ORT_VERSION}
SHERPA_SRC=${SHERPA_SRC:-$SRC/sherpa-onnx}
# Reproducibility: fixed timestamp = sherpa v2.0.3 commit time (2026-11-22T10:36:20Z)
export SOURCE_DATE_EPOCH=${SOURCE_DATE_EPOCH:-1795343780}
export TZ=UTC LC_ALL=C
# WORK = per-build scratch tree (default work/<name>); prefix maps strip it from outputs
WORK=${WORK:-$ROOT/work}
repro_cflags() {  # $1 = build dir
  echo "-ffile-prefix-map=$1=/build -ffile-prefix-map=$ROOT=/src -ffile-prefix-map=$ANDROID_NDK=/ndk -fdebug-prefix-map=$1=/build -fmacro-prefix-map=$ROOT=/src -no-canonical-prefixes"
}
REPRO_LDFLAGS="-Wl,--build-id=none -Wl,-z,max-page-size=16384"
abi_triple() { case $1 in arm64-v8a) echo aarch64-linux-android;; x86_64) echo x86_64-linux-android;; *) echo "bad abi $1" >&2; return 1;; esac; }
log() { echo "[$(date +%H:%M:%S)] $*"; }

# Network-less compile when a network namespace can be created. Hosted
# GitHub ubuntu-24.04 runners block unprivileged user namespaces through
# AppArmor (`write failed /proc/self/uid_map: Operation not permitted`)
# until CI sets kernel.apparmor_restrict_unprivileged_userns=0. After that,
# `unshare -rn` works. If it still does not, `sudo unshare -n` creates a
# netns as root (no userns needed) and the command is dropped back to this
# user so outputs are not root-owned. Override with UNSHARE_NET=0|1.
# UNSHARE_NET=1 is fail-closed: never compile with networking on.
# When UNSHARE_NET is unset (auto), ad-hoc local builds may still fall back
# to a plain compile after a failed unshare -rn probe. Inputs were already
# fetched and sha-verified, and ORT/sherpa are pointed at that mirror.
_run_in_root_netns() {
  local user uid gid
  user=$(id -un)
  uid=$(id -u)
  gid=$(id -g)
  # Preserve ANDROID_SDK, PATH, JOBS, etc. Drop privileges for the compile.
  if command -v setpriv >/dev/null 2>&1; then
    sudo -n --preserve-env unshare -n -- setpriv --reuid="$uid" --regid="$gid" --init-groups -- "$@"
  else
    sudo -n --preserve-env unshare -n -- sudo -n --preserve-env -u "$user" -- "$@"
  fi
}
run_without_network() {
  if [ "${UNSHARE_NET:-auto}" = "auto" ]; then
    if unshare -rn true >/dev/null 2>&1; then
      UNSHARE_NET=1
      echo "using unshare -rn (no network during the compile)" >&2
    else
      UNSHARE_NET=0
      echo "unshare -rn is unavailable (no user namespace); compiling without a network namespace. Inputs were already fetched and sha-verified." >&2
    fi
    export UNSHARE_NET
  fi
  if [ "$UNSHARE_NET" = "1" ]; then
    if unshare -rn true >/dev/null 2>&1; then
      unshare -rn "$@"
      return
    fi
    if sudo -n unshare -n true >/dev/null 2>&1; then
      echo "unshare -rn unavailable; using sudo unshare -n (no network)" >&2
      _run_in_root_netns "$@"
      return
    fi
    echo "UNSHARE_NET=1 requires a network-less namespace (unshare -rn or sudo unshare -n); refusing to compile with networking on" >&2
    return 1
  else
    "$@"
  fi
}
