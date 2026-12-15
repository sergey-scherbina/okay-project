#!/bin/sh
# Install okay-project for a project directory (default: the current one).
#
#   curl -fsSL https://raw.githubusercontent.com/sergey-scherbina/okay-project/main/install.sh | sh
#   sh install.sh [--global] [--plugins] [--version vX.Y.Z] [DIR]
#
# A global `okay` on PATH is used as it is. Otherwise the binary for this
# machine is downloaded from the GitHub release (or built from source when there
# is none) and installed into the project as .okay-project/bin/okay-local, or
# into ~/.local/bin with --global. The skills come from that same binary.
set -eu

REPO=sergey-scherbina/okay-project
global=0
plugins=""
version=latest
dir=""

while [ $# -gt 0 ]; do
  case "$1" in
    --global) global=1 ;;
    --plugins) plugins=--plugins ;;
    --version) version=$2; shift ;;
    -h|--help) sed -n '2,12p' "$0"; exit 0 ;;
    -*) echo "install.sh: unknown option $1" >&2; exit 2 ;;
    *) dir=$1 ;;
  esac
  shift
done

fetch_binary() {
  os=$(uname -s | tr '[:upper:]' '[:lower:]')
  arch=$(uname -m)
  [ "$arch" = aarch64 ] && arch=arm64
  asset="okay-$os-$arch"
  tmp=$(mktemp -d)
  if [ "$version" = latest ]; then
    url="https://github.com/$REPO/releases/latest/download/$asset"
  else
    url="https://github.com/$REPO/releases/download/$version/$asset"
  fi
  if curl -fsSL -o "$tmp/okay" "$url" 2>/dev/null; then
    chmod +x "$tmp/okay"
    echo "$tmp/okay"
    return
  fi
  echo "install.sh: no release binary $asset; building from source (needs scala-cli and clang)" >&2
  command -v scala-cli >/dev/null 2>&1 || { echo "install.sh: scala-cli not found" >&2; exit 1; }
  git clone -q --depth 1 "https://github.com/$REPO" "$tmp/src" >&2
  (cd "$tmp/src" && scala-cli --power package . --platform scala-native \
      --native-mode release-fast -o "$tmp/okay" --force >&2)
  echo "$tmp/okay"
}

if [ "$global" = 1 ]; then
  bin=$(fetch_binary)
  "$bin" install --global --bin "$bin"
  case ":$PATH:" in
    *":$HOME/.local/bin:"*) ;;
    *) echo "install.sh: add ~/.local/bin to PATH" >&2 ;;
  esac
  [ -n "$dir" ] && "$HOME/.local/bin/okay" install --root "$dir" $plugins
  exit 0
fi

if okay=$(command -v okay 2>/dev/null); then
  "$okay" install --root "${dir:-.}" $plugins
else
  bin=$(fetch_binary)
  "$bin" install --root "${dir:-.}" --bin "$bin" $plugins
fi
