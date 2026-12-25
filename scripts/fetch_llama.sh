#!/usr/bin/env bash
# Fetches llama.cpp at the exact commit Nexus AI builds against.
# Usage: bash scripts/fetch_llama.sh
set -euo pipefail

COMMIT="0a59041a37667478c8dd35f5b37ed264455372ef"
DEST="third_party/llama.cpp"

if [ -f "$DEST/CMakeLists.txt" ] && [ -d "$DEST/.git" ] && [ "$(git -C "$DEST" rev-parse HEAD 2>/dev/null || true)" = "$COMMIT" ]; then
  echo "llama.cpp is already at $COMMIT"
  exit 0
fi

rm -rf "$DEST"
mkdir -p "$DEST"
git -C "$DEST" init -q
git -C "$DEST" remote add origin https://github.com/ggml-org/llama.cpp.git
git -C "$DEST" fetch -q --depth 1 origin "$COMMIT"
git -C "$DEST" checkout -q FETCH_HEAD
echo "llama.cpp checked out at $(git -C "$DEST" rev-parse HEAD)"
