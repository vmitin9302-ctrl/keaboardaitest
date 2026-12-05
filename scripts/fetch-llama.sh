#!/usr/bin/env bash
# Скачивает llama.cpp нужной версии в app/src/main/cpp/llama.cpp (для CI и Linux/macOS).
set -euo pipefail

VERSION="${1:-v1.1.1}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TARGET="$ROOT/app/src/main/cpp/llama.cpp"

if [ -d "$TARGET" ]; then
  echo "llama.cpp уже на месте: $TARGET"
  exit 0
fi

TMP="$(mktemp -d)"
echo "Скачивание llama.cpp $VERSION ..."
curl -fsSL "https://github.com/ggml-org/llama.cpp/archive/refs/tags/$VERSION.tar.gz" -o "$TMP/llama.tar.gz"

echo "Распаковка ..."
tar -xzf "$TMP/llama.tar.gz" -C "$TMP"
mv "$TMP"/llama.cpp-* "$TARGET"

echo "Готово: $TARGET"
