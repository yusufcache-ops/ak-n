#!/bin/sh
# Tasarım SVG'lerini (tasarim/svg) oyunun kullandığı PNG'lere çevirir. Gerekli: rsvg-convert.
# Boyut: dünya biriminin 2 katı piksel (1080 birim yüksekliğindeki ekran 2160 piksele kadar net kalır).
set -e
cd "$(dirname "$0")/.."
OUT=app/src/main/res/drawable-nodpi
mkdir -p "$OUT"
for f in tasarim/svg/*.svg; do
  n=$(basename "$f" .svg)
  case "$n" in
    ic_launcher_*) w=432 ;;
    boss_*) w=576 ;;
    tile_*) w=512 ;;
    icon_skill_*) w=384 ;;
    prop_tree) w=384 ;;
    prop_rock) w=200 ;;
    fx_slash_arc) w=256 ;;
    fx_lightning) w=128 ;;
    fx_ice_ring|fx_quake_wave|fx_levelup_glow) w=512 ;;
    fx_poison_cloud) w=384 ;;
    loot_xp_small) w=48 ;;
    ui_*) w=96 ;;
    loot_gold) w=64 ;;
    loot_*) w=96 ;;
    *) w=192 ;;
  esac
  rsvg-convert -w "$w" "$f" -o "$OUT/$n.png"
done
echo "$(ls "$OUT" | wc -l) dosya, $(du -sh "$OUT" | cut -f1)"
