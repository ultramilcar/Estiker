#!/usr/bin/env bash
# Descarga las bibliotecas nativas en versiones fijas y verificadas.
set -euo pipefail
D=${1:?carpeta}
mkdir -p "$D"
traer() { # carpeta repositorio etiqueta commit
  [ -d "$D/$1" ] && return
  git -c advice.detachedHead=false clone -q --depth 1 -b "$3" "https://github.com/$2" "$D/$1"
  [ "$(git -C "$D/$1" rev-parse HEAD)" = "$4" ] || { echo "Commit inesperado en $1"; exit 1; }
}
traer libwebp webmproject/libwebp v1.5.0 a4d7a715337ded4451fec90ff8ce79728e04126c
traer opus xiph/opus v1.5.2 ddbe48383984d56acd9e1ab6a090c54ca6b735a6
if [ ! -d "$D/ncnn" ]; then
  V=20261020
  curl -sfL --retry 3 -o "$D/ncnn.zip" "https://github.com/Tencent/ncnn/releases/download/$V/ncnn-$V-android.zip"
  echo "62a9edb493ceb42a5c9cbf2d3a79b3f44bff06c625134ffb64d183dcc42c25fc  $D/ncnn.zip" | sha256sum -c -
  unzip -q "$D/ncnn.zip" -d "$D" && mv "$D/ncnn-$V-android" "$D/ncnn" && rm "$D/ncnn.zip"
fi
