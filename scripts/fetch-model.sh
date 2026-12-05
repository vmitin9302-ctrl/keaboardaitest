#!/usr/bin/env bash
# Кладёт маленькую GGUF-модель в assets для сборки «всё включено».
set -euo pipefail

MODEL_ID="${1:-qwen2.5-0.5b}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIR="$ROOT/app/src/main/assets/models"

case "$MODEL_ID" in
  qwen2.5-0.5b)
    FILE="qwen2.5-0.5b-instruct-q4_k_m.gguf"
    URL="https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
    ;;
  *)
    echo "Неизвестная модель: $MODEL_ID" >&2
    exit 1
    ;;
esac

mkdir -p "$DIR"
if [ -f "$DIR/$FILE" ]; then
  echo "Модель уже на месте: $DIR/$FILE"
  exit 0
fi

echo "Скачивание $MODEL_ID (~470 МБ) ..."
curl -fL "$URL" -o "$DIR/$FILE"
echo "Готово: $DIR/$FILE"
