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
TINYASR_REF="${TINYASR_REF:-c2e03f26442ab2e4b9e14c3919a85eede2f86d84}"
BASE="https://raw.githubusercontent.com/dkaraush/tinyasr/${TINYASR_REF}/models"
DEST="$ROOT/app/src/main/assets/tinyasr"
FILES=(zh.tzf.gz en-ru-uk.tzf.gz tinylid.bin.gz silero_vad.onnx.gz)

mkdir -p "$DEST"
for f in "${FILES[@]}"; do
  out="$DEST/$f"
  if [ -s "$out" ] && gzip -t "$out" 2>/dev/null; then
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

echo "模型准备完成："
du -h "$DEST"/*
