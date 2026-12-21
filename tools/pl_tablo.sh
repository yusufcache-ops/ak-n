#!/bin/sh
# Bir animasyonun karelerini tablo yapar (satır = yön). Kullanım: pl_tablo.sh <animasyon klasörü> <çıktı png> [büyütme %]
set -e
A="$1"; OUT="$2"; Z="${3:-300}"
T=$(mktemp -d)
for d in south south-east east north-east north north-west west south-west; do
  [ -d "$A/$d" ] || continue
  convert $(ls "$A/$d"/*.png | sort -V) -background none +append +repage "$T/$d.png"
done
convert $(for d in south south-east east north-east north north-west west south-west; do [ -f "$T/$d.png" ] && echo "$T/$d.png"; done) -background none -append +repage "$T/all.png"
convert "$T/all.png" -background '#1C3226' -flatten -filter point -resize "$Z%" "$OUT"
rm -rf "$T"
