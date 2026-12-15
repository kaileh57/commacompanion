#!/bin/bash
set -eu
cd "$(dirname "$0")"/../..
mkdir -p build/media android/src/main/res/raw
for lens in road wide driver; do
    blender -b -t 6 --python-exit-code 1 -P tools/media/coast.py -- "$lens" build/media
    ffmpeg -v warning -y -framerate 24 -i "build/media/${lens}%04d.png" -an \
        -c:v libx265 -tag:v hvc1 -pix_fmt yuv420p -crf 24 -preset fast -x265-params 'keyint=12:bframes=2:pools=5' \
        -movflags faststart "android/src/main/res/raw/$lens.mp4"
done
