#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"

# WIRESPEC_CLI is the command of a CLI to use, such as the jar in the Docker build. Without it, the native CLI of this
# repository is used.
if [ -n "${WIRESPEC_CLI:-}" ]; then
  read -ra CLI <<< "$WIRESPEC_CLI"
else
  OS="$(uname -s)"
  ARCH="$(uname -m)"

  case "${OS}_${ARCH}" in
    Linux_x86_64)  PLATFORM="linuxX64" ;;
    Darwin_arm64)  PLATFORM="macosArm64" ;;
    Darwin_x86_64) PLATFORM="macosX64" ;;
    *) echo "Unsupported platform: ${OS}_${ARCH}" >&2; exit 1 ;;
  esac

  ROOT_DIR="$SCRIPT_DIR/../.."
  CLI_KEXE="$ROOT_DIR/src/plugin/cli/build/bin/${PLATFORM}/releaseExecutable/cli.kexe"

  if [ ! -f "$CLI_KEXE" ]; then
    echo "Building wirespec CLI..."
    "$ROOT_DIR/gradlew" -p "$ROOT_DIR" -Pwirespec.nativeTargets="$PLATFORM" ":src:plugin:cli:${PLATFORM}Binaries"
  fi
  CLI=("$CLI_KEXE")
fi

"${CLI[@]}" convert OpenAPIV2 \
  -i "$SCRIPT_DIR/petstore.json" \
  -o "$SCRIPT_DIR/src/generated" \
  -l Rust \
  -p '' \
  --shared

"${CLI[@]}" compile \
  -i "$SCRIPT_DIR/tests/wire.ws" \
  -o "$SCRIPT_DIR/tests/generated" \
  -l Rust \
  -p '' \
  --shared

"${CLI[@]}" compile \
  -i "$SCRIPT_DIR/tests/library.ws" \
  -o "$SCRIPT_DIR/tests/generated_serde" \
  -l Rust \
  -p '' \
  --shared \
  -e RustSerde
