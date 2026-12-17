#!/bin/sh
# Baixa os modelos do Essentia usados por analyze.py para a pasta dada (padrão: ./models).
set -eu
dir="${1:-models}"
base="https://essentia.upf.edu/models"
mkdir -p "$dir"
fetch() { [ -s "$dir/$(basename "$1")" ] || curl -fsSL --retry 5 --retry-all-errors --connect-timeout 20 -o "$dir/$(basename "$1")" "$base/$1"; }
fetch feature-extractors/discogs-effnet/discogs-effnet-bs64-1.pb
for m in mood_happy mood_sad mood_relaxed mood_aggressive mood_party mood_acoustic mood_electronic \
  danceability voice_instrumental genre_discogs400; do
  fetch "classification-heads/$m/$m-discogs-effnet-1.pb"
  fetch "classification-heads/$m/$m-discogs-effnet-1.json"
done
