#!/bin/bash
# Builds y2_wheelangle.ko and y2_wheelfw.ko for the stock Y2 kernel into tools/rom_assets/ (see README.md).
# Needs Docker. The first run downloads Linux 3.4.67 (~65 MB) into the Docker volume classy-y1-ksrc (shared with
# tools/y1_wheel/build.sh, which uses the same image).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
assets="$here/../rom_assets"
image=classy-y1-kmod:gcc4.7
volume=classy-y1-ksrc
kernel_sha256=2daceb8aeb35735b5a84d85870597bb355d8b51f10106150a6a4d2dd21a7bfd9

docker build -q -t "$image" "$here/../y1_wheel" > /dev/null
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
cp "$here"/Makefile "$here"/y2_wheelangle.c "$here"/y2_wheelfw.c "$here"/y2_config "$work"/

docker run --rm --platform linux/amd64 -v "$volume:/k" -v "$work:/mod" "$image" bash -euc "
    cd /k
    if [ ! -d linux-3.4.67 ]; then
        wget -q https://cdn.kernel.org/pub/linux/kernel/v3.x/linux-3.4.67.tar.xz
        echo '$kernel_sha256  linux-3.4.67.tar.xz' | sha256sum -c - > /dev/null
        tar xJf linux-3.4.67.tar.xz
    fi
    cd linux-3.4.67
    export ARCH=arm CROSS_COMPILE=arm-linux-gnueabi-
    cat arch/arm/configs/vexpress_defconfig /mod/y2_config > arch/arm/configs/classy_y2_defconfig
    make -s classy_y2_defconfig < /dev/null > /dev/null 2>&1
    make -s modules_prepare < /dev/null 2>&1 | grep -v -e Module.symvers -e 'no dependencies' -e '^$' || true
    make -s M=/mod modules < /dev/null 2>&1 | grep -v -e Module.symvers -e 'no dependencies' -e 'Clock skew' -e 'in the future' -e '^$' || true
    for m in y2_wheelangle y2_wheelfw; do
        arm-linux-gnueabi-strip --strip-debug /mod/\$m.ko
        strings /mod/\$m.ko | grep -qx 'vermagic=3.4.67 SMP preempt mod_unload ARMv7 '
        size=\$(arm-linux-gnueabi-readelf -SW /mod/\$m.ko | awk '/gnu.linkonce.this_module/ { for (i = 1; i < NF; i++) if (\$i == \"PROGBITS\") print \$(i + 3) }')
        [ \"\$size\" = 00013c ] || { echo \"\$m: struct module is 0x\$size bytes, not 0x13c\" >&2; exit 1; }
    done
"
for m in y2_wheelangle y2_wheelfw; do
    cp "$work/$m.ko" "$assets/$m.ko"
    shasum -a 256 "$assets/$m.ko"
done
