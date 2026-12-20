#!/usr/bin/env bash
# Downloads the TimesFM 2.5 LiteRT model bundled into the app (assets/).
# Base weights: google/timesfm-2.5-200m-pytorch (Apache-2.0)
# LiteRT export: jaichang/timesfm-2p5-200m-litert (Apache-2.0)
set -euo pipefail

MODEL="timesfm-2p5-200m-litert_ctx512_h128_drq_w8a32.tflite"
URL="https://huggingface.co/jaichang/timesfm-2p5-200m-litert/resolve/main/${MODEL}"
EXPECTED_SHA256="0a9120c22a731722b7cef4d209e2d80186120b529d295b856ebd16ce1ba9eeaa"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEST="${ROOT}/app/src/main/assets/${MODEL}"
mkdir -p "$(dirname "${DEST}")"

if [[ -f "${DEST}" ]]; then
  actual="$(sha256sum "${DEST}" | awk '{print $1}')"
  if [[ "${actual}" == "${EXPECTED_SHA256}" ]]; then
    echo "Model already present and verified: ${DEST}"
    exit 0
  fi
fi

echo "Downloading ${MODEL} (~197 MB) ..."
curl -fSL --retry 3 -o "${DEST}.part" "${URL}"
actual="$(sha256sum "${DEST}.part" | awk '{print $1}')"
if [[ "${actual}" != "${EXPECTED_SHA256}" ]]; then
  rm -f "${DEST}.part"
  echo "Checksum mismatch: expected ${EXPECTED_SHA256}, got ${actual}" >&2
  exit 1
fi
mv "${DEST}.part" "${DEST}"
echo "Done. SHA-256 verified: ${actual}"
