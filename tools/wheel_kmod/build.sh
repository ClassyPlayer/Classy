#!/bin/bash
# Builds the wheel kernel modules of tools/y1_wheel and tools/y2_wheel for the stock Y1 and Y2 kernels into the app's
# assets, app/src/<player>/assets/wheel/ (the ROM build and the app's migration take them from there; see the README.md
# of each folder). Usage: build.sh [y1] [y2] (no argument: both).
# Needs Docker. The first run downloads the kernel sources (~65 MB each) into the Docker volume classy-y1-ksrc.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
image=classy-y1-kmod:gcc4.7
volume=classy-y1-ksrc

docker build -q -t "$image" "$here" > /dev/null
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT

# build <player> <Linux version> <SHA-256 of its tar.xz>: the modules of the player's Makefile, with its config
build() {
    local player="$1" kernel="$2" kernel_sha256="$3"
    local src="$here/../${player}_wheel" mod="$work/$player" modules m
    modules="$(sed -n 's/^obj-m := //p' "$src/Makefile" | sed 's/\.o//g')"
    mkdir "$mod"
    cp "$src"/Makefile "$src"/*.c "$src/${player}_config" "$here"/wheelfw_*.h "$mod"/
    docker run --rm --platform linux/amd64 -v "$volume:/k" -v "$mod:/mod" "$image" bash -euc "
        cd /k
        if [ ! -d linux-$kernel ]; then
            wget -q https://cdn.kernel.org/pub/linux/kernel/v3.x/linux-$kernel.tar.xz
            echo '$kernel_sha256  linux-$kernel.tar.xz' | sha256sum -c - > /dev/null
            tar xJf linux-$kernel.tar.xz
        fi
        cd linux-$kernel
        export ARCH=arm CROSS_COMPILE=arm-linux-gnueabi-
        cat arch/arm/configs/vexpress_defconfig /mod/${player}_config > arch/arm/configs/classy_${player}_defconfig
        make -s classy_${player}_defconfig < /dev/null > /dev/null 2>&1
        make -s modules_prepare < /dev/null 2>&1 | grep -v -e Module.symvers -e 'no dependencies' -e '^$' || true
        make -s M=/mod modules < /dev/null 2>&1 | grep -v -e Module.symvers -e 'no dependencies' -e 'Clock skew' -e 'in the future' -e '^$' || true
        for m in $modules; do
            arm-linux-gnueabi-strip --strip-debug /mod/\$m.ko
            strings /mod/\$m.ko | grep -qx 'vermagic=$kernel SMP preempt mod_unload ARMv7 '
            size=\$(arm-linux-gnueabi-readelf -SW /mod/\$m.ko | awk '/gnu.linkonce.this_module/ { for (i = 1; i < NF; i++) if (\$i == \"PROGBITS\") print \$(i + 3) }')
            [ \"\$size\" = 00013c ] || { echo \"\$m: struct module is 0x\$size bytes, not 0x13c\" >&2; exit 1; }
        done
    "
    local assets="$here/../../app/src/$player/assets/wheel"
    for m in $modules; do
        cp "$mod/$m.ko" "$assets/$m.ko"
        shasum -a 256 "$assets/$m.ko"
    done
}

[ $# -gt 0 ] || set -- y1 y2
for player in "$@"; do
    case "$player" in
        y1) build y1 3.4.5 43c63e7efe1a8f886f75db417aae97357ca0076011720a13c9af0a564543a59e ;;
        y2) build y2 3.4.67 2daceb8aeb35735b5a84d85870597bb355d8b51f10106150a6a4d2dd21a7bfd9 ;;
        *) echo "usage: $0 [y1] [y2]" >&2; exit 2 ;;
    esac
done
