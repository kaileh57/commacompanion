#!/bin/bash
set -eu
cd "$(dirname "$0")"
out=../../android/src/main/assets/stage
compile() {
    "${MATC:-matc}" -p mobile -a opengl -a vulkan -V dynamicLighting,shadowReceiver,skinning,vsm,fog,ssr,stereo -S -o "$out/$1.filamat" "${@:3}" "$2.mat"
}
compile shell shell
compile contour contour -T DEPTH=true
compile ghost contour -T DEPTH=false
