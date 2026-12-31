#!/usr/bin/env bash
# ------------------------------------------------------------------
# 下载 Telegram TinyASR 的模型到 app/src/main/assets/tinyasr/（随 APK 内置，运行时完全离线）：
#   zh.tzf.gz           中文识别（zh-Hans / zh-Hant）
#   en-ru-uk.tzf.gz     英文识别（同包含俄语、乌克兰语）
#   tinylid.bin.gz      TinyLID 语种识别（78 种语言）
#   silero_vad.onnx.gz  Silero VAD 语音活动检测
# 文件保持 .gz 压缩，APK 更小；应用首次启动时解压到私有目录。
# ------------------------------------------------------------------
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HF_MODEL_REF="${HF_MODEL_REF:-0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239}"
BASE="https://huggingface.co/TelegramMessenger/TinyASR/resolve/${HF_MODEL_REF}/models"
DEST="$ROOT/app/src/main/assets/tinyasr"
STAMP="$ROOT/app/build/tinyasr-model-ref.txt"
FILES=(zh.tzf.gz en-ru-uk.tzf.gz tinylid.bin.gz silero_vad.onnx.gz)

mkdir -p "$DEST" "$(dirname "$STAMP")"
SAME_REF=false
if [ -f "$STAMP" ] && [ "$(cat "$STAMP")" = "$HF_MODEL_REF" ]; then
  SAME_REF=true
fi
for f in "${FILES[@]}"; do
  out="$DEST/$f"
  if [ "$SAME_REF" = true ] && [ -s "$out" ] && gzip -t "$out" 2>/dev/null; then
    echo "已存在 $f"
    continue
  fi
  echo "下载 $f ..."
  curl -fL --retry 5 --retry-delay 5 -o "$out.part" "$BASE/$f"
  gzip -t "$out.part"
  mv "$out.part" "$out"
done

# 校验：解压后的 TinyASR 模型文件头必须是 "TZF"
magic="$(gzip -dc "$DEST/zh.tzf.gz" | head -c 3 || true)"
[ "$magic" = "TZF" ] || { echo "zh.tzf 文件头不正确"; exit 1; }
printf '%s' "$HF_MODEL_REF" > "$STAMP"

echo "模型准备完成（Hugging Face ${HF_MODEL_REF:0:7}）："
du -h "$DEST"/*
