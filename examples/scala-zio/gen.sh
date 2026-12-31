#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# WIRESPEC_CLI is the command of a CLI to use, such as the jar in the Docker build. Without it, the native CLI of this
# repository is used.
if [ -n "${WIRESPEC_CLI:-}" ]; then
  read -ra CLI <<< "$WIRESPEC_CLI"
else
  ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"

  UNAME="$(uname -s)_$(uname -m)"
  case "$UNAME" in
    Linux_x86_64)  PLATFORM="linuxX64" ;;
    Darwin_arm64)  PLATFORM="macosArm64" ;;
    Darwin_x86_64) PLATFORM="macosX64" ;;
    *)             echo "Unsupported platform: $UNAME" >&2; exit 1 ;;
  esac

  CLI_KEXE="$ROOT_DIR/src/plugin/cli/build/bin/$PLATFORM/releaseExecutable/cli.kexe"

  if [ ! -f "$CLI_KEXE" ]; then
    echo "Building Wirespec CLI for $PLATFORM..."
    (cd "$ROOT_DIR" && ./gradlew -Pwirespec.nativeTargets="$PLATFORM" ":src:plugin:cli:${PLATFORM}Binaries")
  fi
  CLI=("$CLI_KEXE")
fi

OUT_DIR="$SCRIPT_DIR/target/generated-sources"
mkdir -p "$OUT_DIR"

echo "Generating Scala code from wirespec defs..."
"${CLI[@]}" compile \
  -i "$SCRIPT_DIR/wirespec" \
  -o "$OUT_DIR" \
  -l Scala \
  -p community.flock.wirespec.generated \
  --shared
