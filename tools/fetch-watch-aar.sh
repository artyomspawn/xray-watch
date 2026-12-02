#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
dest=V2rayNG/app/libs/libv2ray.aar
digest=7d428665a2c56f6f9beefe3b18e785af1100cc0dc1da39fbfc0691bff7526859
mkdir -p "$(dirname "$dest")"
tmp=$(mktemp "${dest}.XXXXXX")
trap 'rm -f -- "$tmp"' EXIT

curl --fail --silent --show-error --location --retry 2 \
  https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.11.26/libv2ray.aar -o "$tmp"
printf '%s  %s\n' "$digest" "$tmp" | sha256sum --check
mv -- "$tmp" "$dest"
