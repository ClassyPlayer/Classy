#!/usr/bin/env bash
# Build a Classy ROM for the Innioasis Y1 (type a/b) or Y2 (type y2).
#
# Lives in this repository as:  scripts/build-rom.sh
#
# Usage: build-rom.sh <a|b|y2> [--launcher-apk PATH] [--launcher-tag TAG] [--launcher-apk-url URL] [output.zip]
#
# Type a|b — Y1 bases from the y1-community/y1-ata-rom release 0.1 (the ROMs that the rockbox-y1 releases
#            type-a-base and type-b-base had, until those releases were removed). Checked by SHA-256.
#            Only the partition images and the scatter file go into the output.
# Type y2  — base ROM from y2-test release (Solar Y2 pack), strip Solar
#            artefacts, install Classy launcher as /system/priv-app/com.themoon.y1.apk,
#            pin scripts/Y2.kl (wheel -> DPAD_LEFT/RIGHT), add the stock
#            Bluetooth.apk + Bluetooth.odex from tools/rom_assets (the base has none) with
#            the phone profiles (HFP, PBAP, MAP) turned off in the installed Bluetooth.apk,
#            and turn off the SystemUI low-battery dialog (the launcher shows its own).
#            The boot chain (preloader, lk.bin, the kernel in boot.img and recovery.img) and the
#            partition table (scatter file) are the ones of Innioasis stock firmware 3.2.8, from
#            y1-community/y1-stock-rom; the ramdisks (root ADB) stay the ones of the base
#            (tools/y2_boot_chain.py, tools/rom_assets/README.md). Both archives are checked by SHA-256.
#
# Optional override (Y2_BASE_SHA256: the hash of another base, or empty for no check):
#   Y2_BASE_URL=https://.../rom_y2.zip Y2_BASE_SHA256= ./scripts/build-rom.sh y2 out.zip
#   Y2_STOCK_URL=file:///.../rom_y2.zip ./scripts/build-rom.sh y2 out.zip   (a local copy of stock 3.2.8)
set -euo pipefail

TYPE=""
LAUNCHER_APK_PATH=""
LAUNCHER_TAG=""
LAUNCHER_APK_URL=""
OUTPUT=""
# SHA-256 of the base archive; empty = not checked (Y2: the base URL and its hash can be set from outside)
BASE_SHA256=""
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
WORK_DIR=""
MOUNT_SYS=""
MOUNT_USER=""

LAUNCHER_REPO="${LAUNCHER_REPO:-ClassyPlayer/Classy}"
# The ABI of the launcher's native libraries (app/build.gradle abiFilters); they go to /system/lib.
LAUNCHER_LIB_ABI_DIR="lib/armeabi-v7a"

# Published Y2 base (Solar-built pack for stripping + Classy install).
Y2_BASE_URL="${Y2_BASE_URL:-https://github.com/ryan-specter/jj_auto/releases/download/y2-test/rom_y2.zip}"
Y2_BASE_SHA256="${Y2_BASE_SHA256-c2b0b33258264e8661d5ff7575691874b241cbda72a66ad062281c850768cb78}"

# Innioasis stock firmware 3.2.8 for the Y2 (a read-back of a retail player): the Y2 ROM takes its boot chain and
# its partition table. The preloader and lk.bin are the files of the archive. The kernel (with its MediaTek
# header: Linux 3.4.67, build@113, #1 SMP PREEMPT Wed Aug 19 10:55:30 CST 2026) is the one in its boot.img and
# recovery.img. See tools/rom_assets/README.md.
Y2_STOCK_URL="${Y2_STOCK_URL:-https://github.com/y1-community/y1-stock-rom/releases/download/3.2.8-fm/rom_y2.zip}"
Y2_STOCK_SHA256="72255744d040f6348c9b4d2b71555f6826f87829fd75a91fedebef2943aa8113"
Y2_PRELOADER="preloader_eastaeon82_wet_kk.bin"
Y2_SCATTER="MT6582_Android_scatter.txt"
Y2_PRELOADER_SHA256="7c9957cdb7d8c81c76272e9fe595ae5cde96a4429e68ef93e2b10c833023e3db"
Y2_LK_SHA256="f90386d286f98d447b5b0ea7e02cafc3a76121c3818246f932949ab48f33bdb5"
Y2_KERNEL_SHA256="e7f0466fc32f3653659d15f563f4ab74bc66b3bad9e49d25dec930c6c4a85f6c"
Y2_SCATTER_SHA256="e5fe03e9f3219cc9b5ead27892f2ddb722acc16adce3306d27feb87893cd977e"
# Build leftovers in the Y2 base archive: copies of its own kernel, ramdisks and lk.bin. They do not go into the output.
Y2_BASE_LEFTOVERS="kernel kernel_eastaeon82_wet_kk.bin ramdisk.img ramdisk-recovery.img appsboot.mbn appsboot.raw"

# Original /system/app/Bluetooth.apk + Bluetooth.odex of the Innioasis build the Y2 base uses
# (see tools/rom_assets/README.md). The y2-test base has none, so Bluetooth cannot turn on.
Y2_BT_APK_SHA256="064855fd299e54d30e114b4d441e1f14657e62b4325cfed5e5c7b9a652e81b37"
Y2_BT_ODEX_SHA256="f543c2842589e70f6d4582e8992e2ccf1f2e0e1fa19b454fabf039b5f8e08fc2"
# The installed Bluetooth.apk after tools/patch_bluetooth_profiles.py (only resources.arsc bools change).
Y2_BT_APK_PATCHED_SHA256="99d8d244e6dd083266985ef473bbe86fe51026d11ab724f9a78ca677cc388013"

# Patched /system/framework/android.policy.jar for the Classy boot screen (tools/rom_assets/android.policy.jar).
BOOT_POLICY_JAR_SHA256="e4a0adb8281e5940220ad810d48bd797ddaf4e961d4cc7ef1a1f9533b4f6880a"
# Y1 boot animation: the boot logo until the UI starts (tools/build_boot_animation.py)
BOOT_ANIMATION_SHA256="409d4708d60db5b438cc3a042980e901236328cc118f32f08f933855330000a4"
# The wheel kernel modules of tools/y1_wheel (Y1 wheel pads) and tools/y2_wheel (Y2 wheel angle), built by
# tools/wheel_kmod/build.sh into app/src/<flavor>/assets/wheel
Y1_TESTADC_SHA256="d28b74087240acddfeca38d5a761830ab63fd896a4ec5f226d19b9a4f5f872c3"
Y1_WHEELFW_SHA256="ba1aa976a37e6e436ec945dbe5e84e806ab436769f4ed4749b84d590299eb9ad"
Y2_WHEELANGLE_SHA256="62906621a2e17255bd12b61773f7d4979e7f5eaab7d56d54694229f2f5275267"
Y2_WHEELFW_SHA256="16a10d1fb595ff991883c55494c7259904f52ead148d13df54df3a1d63413c7b"
Y2_CHARGELIMIT_SHA256="fbe9512f09397aa514f11dde5c9d56f6a563088f7bc9de69d1d528e31454169a"
Y2_ADC_SHA256="f534df9974b06f417af87b3407d897af93baad3a807e574ddaf2053c069f19bd"

usage() {
    cat >&2 <<EOF
usage: $0 <a|b|y2> [--launcher-apk PATH] [--launcher-tag TAG] [--launcher-apk-url URL] [output.zip]

  a|b                   Type A (firmware 2.0.0+) or Type B (firmware before 2.0.0) — Y1
  y2                    Y2 ROM from y2-test base (Solar stripped, Classy + Y2.kl)
  --launcher-apk        Path to local APK to bundle (e.g. app-release.apk)
  --launcher-tag        Release tag (default: latest)
  --launcher-apk-url    Direct APK download URL (skips HTML/API lookup)
  output.zip            Output archive path
EOF
    exit 1
}

while [ "$#" -gt 0 ]; do
    case "$1" in
        a|b|y2)
            TYPE="$1"
            shift
            ;;
        --launcher-apk)
            LAUNCHER_APK_PATH="${2:-}"
            [ -n "$LAUNCHER_APK_PATH" ] || usage
            shift 2
            ;;
        --launcher-tag)
            LAUNCHER_TAG="${2:-}"
            [ -n "$LAUNCHER_TAG" ] || usage
            shift 2
            ;;
        --launcher-apk-url)
            LAUNCHER_APK_URL="${2:-}"
            [ -n "$LAUNCHER_APK_URL" ] || usage
            shift 2
            ;;
        -h|--help)
            usage
            ;;
        *)
            if [ -z "$OUTPUT" ]; then
                OUTPUT="$1"
                shift
            else
                usage
            fi
            ;;
    esac
done

[ -n "$TYPE" ] || usage

cleanup() {
    if [ -n "$MOUNT_SYS" ] && mountpoint -q "$MOUNT_SYS" 2>/dev/null; then
        sudo umount "$MOUNT_SYS" || true
    fi
    if [ -n "$MOUNT_USER" ] && mountpoint -q "$MOUNT_USER" 2>/dev/null; then
        sudo umount "$MOUNT_USER" || true
    fi
    if [ -n "$WORK_DIR" ] && [ -d "$WORK_DIR" ]; then
        rm -rf "$WORK_DIR"
    fi
}
trap cleanup EXIT

die() {
    echo "error: $*" >&2
    exit 1
}

require_cmd() {
    command -v "$1" >/dev/null 2>&1 || die "missing required command: $1"
}

case "$TYPE" in
    a)
        BASE_URL="https://github.com/y1-community/y1-ata-rom/releases/download/0.1/rom.zip"
        BASE_SHA256="d3b79ca460a3d3ec2c41ba57893127a0f9a90278e374dd33cdb5de5bb46e367e"
        OUTPUT="${OUTPUT:-$REPO_ROOT/rom_y1_type_a.zip}"
        ;;
    b)
        BASE_URL="https://github.com/y1-community/y1-ata-rom/releases/download/0.1/rom_type_b.zip"
        BASE_SHA256="b7956fddd768f5ff4ae9a84c4f33820a0eac9919d02fe4f315c1e83785e7cb88"
        OUTPUT="${OUTPUT:-$REPO_ROOT/rom_y1_type_b.zip}"
        ;;
    y2)
        BASE_URL="$Y2_BASE_URL"
        BASE_SHA256="$Y2_BASE_SHA256"
        OUTPUT="${OUTPUT:-$REPO_ROOT/rom_y2.zip}"
        ;;
esac

case "$OUTPUT" in
    /*) ;;
    *) OUTPUT="$PWD/$OUTPUT" ;;
esac

require_cmd curl
require_cmd unzip
require_cmd zip
require_cmd cmp
require_cmd sudo
command -v sha256sum >/dev/null 2>&1 || command -v shasum >/dev/null 2>&1 || die "require sha256sum or shasum"

resolve_latest_launcher_tag() {
    local release_url tag

    release_url="$(
        curl -fsSIL -A 'classy-rom-build/1.0' \
            "https://github.com/${LAUNCHER_REPO}/releases/latest" \
        | awk -F': ' 'tolower($1) ~ /^location$/ { print $2 }' \
        | tr -d '\r' \
        | tail -1
    )"
    [ -n "$release_url" ] || die "could not resolve latest ${LAUNCHER_REPO} release URL"
    tag="${release_url##*/}"
    [ -n "$tag" ] || die "could not parse latest ${LAUNCHER_REPO} release tag"
    printf '%s' "$tag"
}

download_launcher_apk() {
    local dest="$1"
    local tag="${2:-}"
    local apk_url="${3:-}"

    if [ -n "$apk_url" ]; then
        echo "Downloading $(basename "$apk_url")"
        curl -fsSL -o "$dest" "$apk_url"
        return
    fi

    if [ -z "$tag" ]; then
        tag="$(resolve_latest_launcher_tag)"
    fi

    local apk_urls
    apk_urls="$(
        curl -fsSL -A 'classy-rom-build/1.0' \
            "https://github.com/${LAUNCHER_REPO}/releases/expanded_assets/${tag}" \
        | grep -Eo "href=\"/${LAUNCHER_REPO}/releases/download/[^\"]+(Classy|InniClassic|app-release)[^\"]*\.apk\"" \
        | sed 's/^href="//; s/"$//' || true
    )"
    # Releases have two APKs: Classy-<tag>.apk (Y2, minSdk 19) and Classy-<tag>-y1.apk (Y1, Android 4.2, minSdk 17)
    if [ "$TYPE" = "y2" ]; then
        apk_url="$(printf '%s\n' "$apk_urls" | grep -v -- '-y1\.apk$' | head -1 || true)"
    else
        apk_url="$(printf '%s\n' "$apk_urls" | grep -- '-y1\.apk$' | head -1 || true)"
        # Releases before the split have one APK, built for Android 4.4: a Y1 ROM with it has no launcher that starts
        [ -n "$apk_url" ] || die "release ${tag} has no -y1.apk (Android 4.2) for the Y1; pass --launcher-apk or a newer --launcher-tag"
    fi
    [ -n "$apk_url" ] || die "could not find launcher APK for release ${tag} in ${LAUNCHER_REPO}"

    apk_url="https://github.com${apk_url}"
    echo "Downloading $(basename "$apk_url") from release ${tag}"
    curl -fsSL -o "$dest" "$apk_url"
}

sha256_of() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{ print $1 }'
    else
        shasum -a 256 "$1" | awk '{ print $1 }'
    fi
}

# The line of install-recovery.sh that runs the wheel boot script (WheelModules.HOOK in the app: the same text)
WHEEL_HOOK='[ -f /system/etc/classy_wheel.sh ] && sh /system/etc/classy_wheel.sh'

# The app flavor of ROM type $1 (y1 or y2): its assets have the wheel modules and their boot block (app/src/<flavor>/assets/wheel)
wheel_flavor() {
    if [ "$1" = "y2" ]; then echo y2; else echo y1; fi
}

# The wheel kernel modules of ROM type $1, as "<file>:<SHA-256>": the first one is the one that install-recovery.sh loads
wheel_modules() {
    if [ "$1" = "y2" ]; then
        echo "y2_wheelangle.ko:$Y2_WHEELANGLE_SHA256 y2_wheelfw.ko:$Y2_WHEELFW_SHA256 y2_chargelimit.ko:$Y2_CHARGELIMIT_SHA256 y2_adc.ko:$Y2_ADC_SHA256"
    else
        echo "y1_testadc.ko:$Y1_TESTADC_SHA256 y1_wheelfw.ko:$Y1_WHEELFW_SHA256"
    fi
}

verify_sha256() {
    local file="$1"
    local expected="$2"
    local actual

    [ -f "$file" ] || die "missing $file"
    actual="$(sha256_of "$file")"
    [ "$actual" = "$expected" ] || die "SHA-256 mismatch for $file: got $actual, expected $expected"
}

# Remove Solar packages / helpers / config (used when base is a Solar Y2 pack).
strip_solar_artefacts() {
    local sys_mount="$1"
    local user_mount="$2"

    echo "==> Stripping Solar artefacts (if present)"

    while IFS= read -r apk; do
        [ -n "$apk" ] || continue
        echo "  removing $apk"
        sudo rm -f "$apk"
    done < <(
        find "$sys_mount/app" "$sys_mount/priv-app" \
            \( -iname '*solar*' -o -iname 'com.solar.*' -o -iname 'Solar*.apk' \) \
            2>/dev/null || true
    )

    for name in \
        com.solar.launcher.apk \
        com.solar.updater.apk \
        SolarUpdater.apk \
        SolarGlobalContext.apk \
        SolarGlobalContextModal.apk \
        SolarHomeHelper.apk \
        SolarContextBridgeY1.apk \
        SolarContextBridgeY2.apk \
        SolarThemeFont.apk \
        SolarRockboxIme.apk \
        SolarVersions.apk \
        Y1Bridge.apk
    do
        sudo rm -f "$sys_mount/app/$name" "$sys_mount/priv-app/$name" 2>/dev/null || true
    done

    sudo rm -rf "$sys_mount/etc/solar" 2>/dev/null || true
    sudo rm -f "$sys_mount/etc/init.d/"*Solar* 2>/dev/null || true
    sudo rm -f "$sys_mount/etc/init.d/99SolarInit.sh" \
               "$sys_mount/etc/init.d/99SolarPrep.sh" 2>/dev/null || true
    sudo rm -f "$sys_mount/etc/init.d/"*Xposed* \
               "$sys_mount/etc/init.d/99XposedInit.sh" 2>/dev/null || true
    if [ -f "$sys_mount/bin/app_process.orig" ]; then
        echo "  restoring stock /system/bin/app_process from app_process.orig"
        sudo cp -f "$sys_mount/bin/app_process.orig" "$sys_mount/bin/app_process"
        sudo chmod 755 "$sys_mount/bin/app_process"
        sudo chown root:shell "$sys_mount/bin/app_process" 2>/dev/null || sudo chown root:root "$sys_mount/bin/app_process"
        sudo rm -f "$sys_mount/bin/app_process.orig"
    fi
    sudo rm -f "$sys_mount/framework/XposedBridge.jar" 2>/dev/null || true
    sudo rm -rf "$sys_mount/data/data/de.robv.android.xposed.installer" 2>/dev/null || true

    if [ -n "$user_mount" ] && [ -d "$user_mount" ]; then
        sudo rm -rf "$user_mount/data/com.solar.launcher" \
                    "$user_mount/data/com.solar.updater" \
                    "$user_mount/data/com.solar.launcher.homehelper" \
                    "$user_mount/data/com.solar.launcher.globalcontext" \
                    2>/dev/null || true
        sudo rm -f "$user_mount/com.solar.launcher.apk" 2>/dev/null || true
        while IFS= read -r f; do
            [ -n "$f" ] || continue
            echo "  removing $f"
            sudo rm -rf "$f"
        done < <(find "$user_mount" -maxdepth 3 \( -iname '*solar*' \) 2>/dev/null || true)
    fi
}

# Android 4.4 (Y2) grants signature|system permissions (STATUS_BAR, to hide the notification icons and tickers)
# only to apps in /system/priv-app. Android 4.2 (Y1) has no priv-app: there /system/app gets them.
launcher_dir() {
    if [ -d "$1/priv-app" ]; then echo priv-app; else echo app; fi
}

audit_rom_contents() {
    local base_dir="$1"
    local sys_mount="$2"
    local user_mount="$3"
    local rom_type="$4"
    local errors=0

    echo "==> Auditing ROM contents (type=${rom_type})"

    for required in boot.img lk.bin logo.bin recovery.img system.img userdata.img; do
        if [ ! -f "$base_dir/$required" ]; then
            echo "audit fail: missing $required in ROM archive" >&2
            errors=$((errors + 1))
        fi
    done

    # Y1 bases ship MT6572 scatter; Y2 bases ship MT6582.
    if [ ! -f "$base_dir/MT6572_Android_scatter.txt" ] \
        && [ ! -f "$base_dir/MT6582_Android_scatter.txt" ]; then
        echo "audit fail: missing MT6572/MT6582 Android scatter in ROM archive" >&2
        errors=$((errors + 1))
    fi

    if find "$sys_mount/app" "$sys_mount/priv-app" -iname '*innioasis*' 2>/dev/null | grep -q .; then
        echo "audit fail: stock launcher APK still present under /system/app" >&2
        find "$sys_mount/app" "$sys_mount/priv-app" -iname '*innioasis*' 2>/dev/null >&2 || true
        errors=$((errors + 1))
    fi

    if find "$sys_mount/app" "$sys_mount/priv-app" \( -iname '*solar*' -o -iname 'com.solar.*' \) 2>/dev/null | grep -q .; then
        echo "audit fail: Solar APK(s) still present under /system" >&2
        find "$sys_mount/app" "$sys_mount/priv-app" \( -iname '*solar*' -o -iname 'com.solar.*' \) 2>/dev/null >&2 || true
        errors=$((errors + 1))
    fi

    if [ -d "$sys_mount/etc/solar" ]; then
        echo "audit fail: /system/etc/solar still present" >&2
        errors=$((errors + 1))
    fi

    local launcher_apk="$sys_mount/$(launcher_dir "$sys_mount")/com.themoon.y1.apk"
    if [ ! -f "$launcher_apk" ]; then
        echo "audit fail: com.themoon.y1.apk missing from /system/$(launcher_dir "$sys_mount")" >&2
        errors=$((errors + 1))
    else
        # Each native library of the APK must be in /system/lib (Android does not unpack them for a system APK)
        local so_entry="" so_name=""
        while IFS= read -r so_entry; do
            so_name="$(basename "$so_entry")"
            if [ ! -f "$sys_mount/lib/$so_name" ]; then
                echo "audit fail: /system/lib/$so_name (native library of com.themoon.y1.apk) missing" >&2
                errors=$((errors + 1))
            elif ! unzip -p "$launcher_apk" "$so_entry" | cmp -s - "$sys_mount/lib/$so_name"; then
                echo "audit fail: /system/lib/$so_name is not the one in com.themoon.y1.apk" >&2
                errors=$((errors + 1))
            fi
        done < <(unzip -Z1 "$launcher_apk" "$LAUNCHER_LIB_ABI_DIR/*.so" 2>/dev/null || true)
        if [ -z "$(unzip -Z1 "$launcher_apk" "$LAUNCHER_LIB_ABI_DIR/libvlcjni.so" 2>/dev/null || true)" ]; then
            echo "audit fail: com.themoon.y1.apk has no $LAUNCHER_LIB_ABI_DIR/libvlcjni.so" >&2
            errors=$((errors + 1))
        fi
    fi

    if [ -f "$sys_mount/etc/init.d/99Y1ButtonScript" ] || [ -f "$sys_mount/etc/init.d/99Y1LauncherInit.sh" ]; then
        echo "audit fail: legacy init.d scripts still present" >&2
        errors=$((errors + 1))
    fi

    if [ -f "$sys_mount/app/org.rockbox.apk" ]; then
        echo "audit fail: org.rockbox.apk still present" >&2
        errors=$((errors + 1))
    fi

    if [ ! -f "$sys_mount/etc/install-recovery.sh" ]; then
        echo "audit fail: /system/etc/install-recovery.sh missing" >&2
        errors=$((errors + 1))
    fi

    if [ -d "$sys_mount/media/custom_media" ]; then
        echo "audit fail: /system/media/custom_media still present" >&2
        errors=$((errors + 1))
    fi

    # The Y1 bases have the Rockbox boot animation
    if [ "$rom_type" != "y2" ] \
        && [ "$(sha256_of "$sys_mount/media/bootanimation.zip" 2>/dev/null)" != "$BOOT_ANIMATION_SHA256" ]; then
        echo "audit fail: /system/media/bootanimation.zip is not the Classy boot animation" >&2
        errors=$((errors + 1))
    fi

    # The wheel modules: install-recovery.sh loads them at each boot (tools/y1_wheel, tools/y2_wheel)
    local wheel_entry wheel_module wheel_ok=1
    for wheel_entry in $(wheel_modules "$rom_type"); do
        wheel_module="${wheel_entry%%:*}"
        [ "$(sha256_of "$sys_mount/lib/modules/$wheel_module" 2>/dev/null)" = "${wheel_entry#*:}" ] || wheel_ok=0
    done
    cmp -s "$sys_mount/etc/classy_wheel.sh" "$REPO_ROOT/app/src/$(wheel_flavor "$rom_type")/assets/wheel/boot.sh" || wheel_ok=0
    if [ "$wheel_ok" != 1 ] || ! grep -qxF "$WHEEL_HOOK" "$sys_mount/etc/install-recovery.sh"; then
        echo "audit fail: the wheel modules or /system/etc/classy_wheel.sh are not the app's, or install-recovery.sh does not run it" >&2
        errors=$((errors + 1))
    fi

    if [ -f "$sys_mount/xbin/preloadfiles.sh" ]; then
        echo "audit fail: /system/xbin/preloadfiles.sh still present" >&2
        errors=$((errors + 1))
    fi

    # The boot screen jar is built from the Y2's Android 4.4 framework: Y1 ROMs (Android 4.2) keep the stock jar
    if [ "$rom_type" = "y2" ]; then
        if [ ! -f "$sys_mount/framework/android.policy.jar" ]; then
            echo "audit fail: /system/framework/android.policy.jar missing" >&2
            errors=$((errors + 1))
        elif [ "$(sha256_of "$sys_mount/framework/android.policy.jar")" != "$BOOT_POLICY_JAR_SHA256" ]; then
            echo "audit fail: /system/framework/android.policy.jar is not the patched Classy boot screen jar" >&2
            errors=$((errors + 1))
        fi

        if [ -f "$sys_mount/framework/android.policy.odex" ]; then
            echo "audit fail: stale /system/framework/android.policy.odex still present" >&2
            errors=$((errors + 1))
        fi

        if [ -f "$sys_mount/framework/framework-res.apk" ] \
            && ! python3 "$REPO_ROOT/tools/swap_boot_strings.py" "$sys_mount/framework/framework-res.apk" --check >/dev/null 2>&1; then
            echo "audit fail: framework-res.apk still has stock boot strings" >&2
            errors=$((errors + 1))
        fi
    elif [ ! -f "$sys_mount/framework/android.policy.jar" ]; then
        echo "audit fail: /system/framework/android.policy.jar missing" >&2
        errors=$((errors + 1))
    elif [ "$(sha256_of "$sys_mount/framework/android.policy.jar")" = "$BOOT_POLICY_JAR_SHA256" ]; then
        echo "audit fail: /system/framework/android.policy.jar is the Android 4.4 boot screen jar (Y1 runs Android 4.2)" >&2
        errors=$((errors + 1))
    fi

    # Y1: Generic.kl == Stock.kl (scripts/Stock.kl).
    # Y2: pin scripts/Y2.kl onto the device input names launcher needs.
    if [ "$rom_type" = "y2" ]; then
        if [ ! -f "$sys_mount/lib/libaudiocustparam.so" ]; then
            echo "audit fail: /system/lib/libaudiocustparam.so missing" >&2
            errors=$((errors + 1))
        elif ! python3 "$REPO_ROOT/tools/patch_y2_audio.py" --check "$sys_mount/lib/libaudiocustparam.so" >/dev/null 2>&1; then
            echo "audit fail: libaudiocustparam.so does not have low-gain headset curve" >&2
            errors=$((errors + 1))
        fi

        if [ ! -f "$sys_mount/app/Bluetooth.apk" ] || [ ! -f "$sys_mount/app/Bluetooth.odex" ]; then
            echo "audit fail: /system/app/Bluetooth.apk or Bluetooth.odex missing (Bluetooth cannot turn on)" >&2
            errors=$((errors + 1))
        elif [ "$(sha256_of "$sys_mount/app/Bluetooth.apk")" != "$Y2_BT_APK_PATCHED_SHA256" ] \
            || [ "$(sha256_of "$sys_mount/app/Bluetooth.odex")" != "$Y2_BT_ODEX_SHA256" ]; then
            echo "audit fail: /system/app/Bluetooth.apk or Bluetooth.odex is not the stock pair (APK with the profile patch)" >&2
            errors=$((errors + 1))
        fi
        if [ -f "$sys_mount/app/Bluetooth.apk" ] \
            && ! python3 -B "$REPO_ROOT/tools/patch_bluetooth_profiles.py" --check "$sys_mount/app/Bluetooth.apk" >/dev/null 2>&1; then
            echo "audit fail: Bluetooth.apk still has the hands-free, phone book or message profile on" >&2
            errors=$((errors + 1))
        fi

        if ! python3 "$REPO_ROOT/tools/patch_low_battery_warning.py" --check "$sys_mount/framework/framework-res.apk" >/dev/null 2>&1; then
            echo "audit fail: framework-res.apk still has the low-battery dialog levels" >&2
            errors=$((errors + 1))
        fi

        # Android 4.4 keeps the first value of a ro.* key, so each key must occur once
        local radio_prop=""
        for radio_prop in ro.radio.noril=1 ro.carrier=wifi-only; do
            if [ "$(grep -c "^${radio_prop%%=*}=" "$sys_mount/build.prop" 2>/dev/null)" != 1 ] \
                || ! grep -qx "$radio_prop" "$sys_mount/build.prop" 2>/dev/null; then
                echo "audit fail: /system/build.prop must have $radio_prop once" >&2
                errors=$((errors + 1))
            fi
        done

        # The boot chain and the partition table of stock 3.2.8, and root ADB in the ramdisk of boot.img
        if ! python3 -B "$REPO_ROOT/tools/y2_boot_chain.py" check "$base_dir" \
            --preloader-sha256 "$Y2_PRELOADER_SHA256" --lk-sha256 "$Y2_LK_SHA256" \
            --kernel-sha256 "$Y2_KERNEL_SHA256" --scatter-sha256 "$Y2_SCATTER_SHA256"; then
            echo "audit fail: the preloader, lk.bin, the kernel or the partition table is not the one of stock 3.2.8, or boot.img has no root ADB" >&2
            errors=$((errors + 1))
        fi

        # Build leftovers of the base with its own kernel, ramdisks and lk.bin
        local y2_leftover=""
        for y2_leftover in $Y2_BASE_LEFTOVERS; do
            if [ -e "$base_dir/$y2_leftover" ]; then
                echo "audit fail: $y2_leftover of the base (old boot chain) still present in ROM archive" >&2
                errors=$((errors + 1))
            fi
        done

        local y2_kl=""
        for y2_kl in Generic.kl Stock.kl mtk-tpd-kpd.kl mtk-kpd.kl Rockbox.kl Y2-Rockbox.kl; do
            if [ ! -f "$sys_mount/usr/keylayout/$y2_kl" ]; then
                echo "audit fail: keylayout $y2_kl missing" >&2
                errors=$((errors + 1))
            elif ! cmp -s "$SCRIPT_DIR/Y2.kl" "$sys_mount/usr/keylayout/$y2_kl"; then
                echo "audit fail: $y2_kl is not identical to scripts/Y2.kl" >&2
                errors=$((errors + 1))
            fi
        done
        if ! grep -qE '^key[[:space:]]+103[[:space:]]+DPAD_LEFT' "$sys_mount/usr/keylayout/mtk-tpd-kpd.kl"; then
            echo "audit fail: mtk-tpd-kpd.kl wheel scancode 103 is not DPAD_LEFT" >&2
            errors=$((errors + 1))
        fi
        if ! grep -qE '^key[[:space:]]+108[[:space:]]+DPAD_RIGHT' "$sys_mount/usr/keylayout/mtk-tpd-kpd.kl"; then
            echo "audit fail: mtk-tpd-kpd.kl wheel scancode 108 is not DPAD_RIGHT" >&2
            errors=$((errors + 1))
        fi
    else
        if [ ! -f "$sys_mount/usr/keylayout/Generic.kl" ] || [ ! -f "$sys_mount/usr/keylayout/Stock.kl" ]; then
            echo "audit fail: keylayout files missing" >&2
            errors=$((errors + 1))
        elif ! cmp -s "$sys_mount/usr/keylayout/Generic.kl" "$sys_mount/usr/keylayout/Stock.kl"; then
            echo "audit fail: Generic.kl is not identical to Stock.kl" >&2
            errors=$((errors + 1))
        fi
        if ! cmp -s "$sys_mount/usr/keylayout/mtk-kpd.kl" "$SCRIPT_DIR/Stock.kl"; then
            echo "audit fail: mtk-kpd.kl is not identical to scripts/Stock.kl (Y1 wheel would send DPAD_UP/DOWN)" >&2
            errors=$((errors + 1))
        fi
    fi

    if [ -n "$user_mount" ] && [ -d "$user_mount" ]; then
        if [ -f "$user_mount/jj_launcher.apk" ]; then
            echo "audit fail: legacy /data/jj_launcher.apk still present" >&2
            errors=$((errors + 1))
        fi

        if [ -f "$user_mount/com.innioasis.y1.apk" ]; then
            echo "audit fail: com.innioasis.y1.apk present in userdata" >&2
            errors=$((errors + 1))
        fi

        if [ -d "$user_mount/org.rockbox" ]; then
            echo "audit fail: /data/org.rockbox still present" >&2
            errors=$((errors + 1))
        fi
    fi

    if [ "$errors" -ne 0 ]; then
        die "ROM audit failed with $errors error(s)"
    fi

    echo "==> ROM audit passed"
}

WORK_DIR="$(mktemp -d)"
BASE_DIR="$WORK_DIR/base"
MOUNT_SYS="$BASE_DIR/mount_sys"
MOUNT_USER="$BASE_DIR/mount_user"
LAUNCHER_APK="$WORK_DIR/launcher.apk"

mkdir -p "$BASE_DIR" "$MOUNT_SYS" "$MOUNT_USER"

if [ -n "$LAUNCHER_APK_PATH" ]; then
    [ -f "$LAUNCHER_APK_PATH" ] || die "launcher APK not found at $LAUNCHER_APK_PATH"
    echo "==> Using local launcher APK: $LAUNCHER_APK_PATH"
    cp "$LAUNCHER_APK_PATH" "$LAUNCHER_APK"
elif [ -n "$LAUNCHER_APK_URL" ]; then
    echo "==> Downloading launcher APK from direct URL"
    download_launcher_apk "$LAUNCHER_APK" "$LAUNCHER_TAG" "$LAUNCHER_APK_URL"
elif [ -n "$LAUNCHER_TAG" ]; then
    echo "==> Downloading launcher APK for tag ${LAUNCHER_TAG}"
    download_launcher_apk "$LAUNCHER_APK" "$LAUNCHER_TAG"
else
    # Check if a built APK exists in the repository
    # The flavour for the ROM: y2 (minSdk 19) for the Y2, y1 (minSdk 17) for the Y1 types a|b
    if [ "$TYPE" = "y2" ]; then apk_flavor="y2"; else apk_flavor="y1"; fi
    LOCAL_BUILT_APK="$(find "$REPO_ROOT/app/build/outputs/apk/$apk_flavor" -name '*.apk' 2>/dev/null | head -1 || true)"
    if [ -n "$LOCAL_BUILT_APK" ] && [ -f "$LOCAL_BUILT_APK" ]; then
        echo "==> Using repository built APK: $LOCAL_BUILT_APK"
        cp "$LOCAL_BUILT_APK" "$LAUNCHER_APK"
    else
        echo "==> Downloading latest launcher APK from ${LAUNCHER_REPO}"
        download_launcher_apk "$LAUNCHER_APK"
    fi
fi

echo "==> Downloading type-${TYPE} base firmware"
echo "    $BASE_URL"
curl -fsSL --retry 5 --retry-delay 5 -o "$BASE_DIR/rom.zip" "$BASE_URL"
if [ -n "$BASE_SHA256" ]; then
    verify_sha256 "$BASE_DIR/rom.zip" "$BASE_SHA256"
fi
unzip -q "$BASE_DIR/rom.zip" -d "$BASE_DIR"

# Some packs nest images one directory deep.
if [ ! -f "$BASE_DIR/system.img" ]; then
    nested="$(find "$BASE_DIR" -maxdepth 3 -name system.img 2>/dev/null | head -1)"
    if [ -n "$nested" ]; then
        nested_dir="$(dirname "$nested")"
        echo "==> Promoting nested ROM dir: $nested_dir"
        shopt -s dotglob nullglob
        for item in "$nested_dir"/*; do
            base="$(basename "$item")"
            case "$base" in
                mount_sys|mount_user|rom.zip) continue ;;
            esac
            mv -f "$item" "$BASE_DIR/" 2>/dev/null || true
        done
        shopt -u dotglob nullglob
    fi
fi

# The Y1 base archives also hold SP Flash Tool for Windows and build leftovers (kernel, ramdisk images): the output
# keeps the files that the Y1 ROMs always had
if [ "$TYPE" != "y2" ]; then
    echo "==> Keeping only the partition images and the scatter file of the base"
    shopt -s dotglob nullglob
    for item in "$BASE_DIR"/*; do
        case "$(basename "$item")" in
            mount_sys|mount_user|rom.zip) ;;
            EBR1|MBR|MT6572_Android_scatter.txt|boot.img|cache.img|lk.bin|logo.bin|preloader_g368_nyx.bin|recovery.img|secro.img|system.img|userdata.img) ;;
            *) rm -rf "$item" ;;
        esac
    done
    shopt -u dotglob nullglob
fi

[ -f "$BASE_DIR/system.img" ] || die "system.img not found after extracting base ROM"
[ -f "$BASE_DIR/userdata.img" ] || die "userdata.img not found after extracting base ROM"

# Y2: the boot chain and the partition table of stock 3.2.8 (tools/y2_boot_chain.py, tools/rom_assets/README.md).
# The stock preloader, lk.bin and kernel have the stock partition table in their code, so the ROM needs the stock
# scatter file with them. The ramdisks stay the ones of the base: the stock ones have no adbd and no root ADB.
if [ "$TYPE" = "y2" ]; then
    STOCK_DIR="$WORK_DIR/stock"
    mkdir -p "$STOCK_DIR"
    echo "==> Downloading stock firmware 3.2.8 (boot chain and partition table)"
    echo "    $Y2_STOCK_URL"
    curl -fsSL --retry 5 --retry-delay 5 -o "$WORK_DIR/stock.zip" "$Y2_STOCK_URL"
    verify_sha256 "$WORK_DIR/stock.zip" "$Y2_STOCK_SHA256"
    unzip -q "$WORK_DIR/stock.zip" "$Y2_PRELOADER" lk.bin boot.img recovery.img EBR1 "$Y2_SCATTER" -d "$STOCK_DIR"
    rm -f "$WORK_DIR/stock.zip"

    echo "==> Installing the stock preloader and lk.bin"
    verify_sha256 "$STOCK_DIR/$Y2_PRELOADER" "$Y2_PRELOADER_SHA256"
    verify_sha256 "$STOCK_DIR/lk.bin" "$Y2_LK_SHA256"
    cp -f "$STOCK_DIR/$Y2_PRELOADER" "$BASE_DIR/$Y2_PRELOADER"
    cp -f "$STOCK_DIR/lk.bin" "$BASE_DIR/lk.bin"

    echo "==> Building boot.img and recovery.img: the stock kernel with the ramdisk of the base"
    for boot_image in boot.img recovery.img; do
        [ -f "$BASE_DIR/$boot_image" ] || die "$boot_image not found after extracting base ROM"
        python3 -B "$REPO_ROOT/tools/y2_boot_chain.py" boot \
            "$STOCK_DIR/$boot_image" "$BASE_DIR/$boot_image" "$STOCK_DIR/$boot_image.new"
        mv -f "$STOCK_DIR/$boot_image.new" "$BASE_DIR/$boot_image"
    done

    # USRDATA goes to the end of the flash, as in the base (music in /data/media): no FAT partition
    echo "==> Installing the stock scatter file, with EBR1 and EBR2 for it"
    verify_sha256 "$STOCK_DIR/$Y2_SCATTER" "$Y2_SCATTER_SHA256"
    [ -f "$BASE_DIR/MBR" ] || die "MBR not found after extracting base ROM"
    cp -f "$STOCK_DIR/$Y2_SCATTER" "$BASE_DIR/$Y2_SCATTER"
    python3 -B "$REPO_ROOT/tools/y2_boot_chain.py" ebr "$STOCK_DIR/EBR1" "$BASE_DIR/EBR1" "$BASE_DIR/EBR2"

    for leftover in $Y2_BASE_LEFTOVERS; do
        rm -f "$BASE_DIR/$leftover"
    done
fi

# Replace boot logo if logo_classy.bin or logo_inniclassic.bin is present
if [ -f "$REPO_ROOT/tools/rom_assets/logo_classy.bin" ]; then
    echo "==> Applying Classy boot logo (tools/rom_assets/logo_classy.bin)"
    cp -f "$REPO_ROOT/tools/rom_assets/logo_classy.bin" "$BASE_DIR/logo.bin"
elif [ "$TYPE" != "y2" ] && [ -f "$REPO_ROOT/tools/rom_assets/logo_inniclassic.bin" ]; then
    echo "==> Applying InniClassic boot logo (tools/rom_assets/logo_inniclassic.bin)"
    cp -f "$REPO_ROOT/tools/rom_assets/logo_inniclassic.bin" "$BASE_DIR/logo.bin"
fi

echo "==> Mounting system.img and userdata.img"
sudo mount -t ext4 -o loop,rw "$BASE_DIR/system.img" "$MOUNT_SYS"
sudo mount -t ext4 -o loop,rw "$BASE_DIR/userdata.img" "$MOUNT_USER"

echo "==> Patching system partition"
while IFS= read -r apk; do
    [ -n "$apk" ] || continue
    echo "  removing $apk"
    sudo rm -f "$apk"
done < <(find "$MOUNT_SYS/app" "$MOUNT_SYS/priv-app" -iname '*innioasis*' 2>/dev/null || true)

sudo rm -f "$MOUNT_SYS/app/org.rockbox.apk"
sudo rm -f "$MOUNT_SYS/lib/librockbox.so"
sudo rm -f "$MOUNT_SYS/etc/init.d/99Y1ButtonScript"
sudo rm -f "$MOUNT_SYS/etc/init.d/99Y1LauncherInit.sh"
sudo rm -rf "$MOUNT_SYS/media/custom_media"
sudo rm -f "$MOUNT_SYS/xbin/preloadfiles.sh"

# The Y1 bases show the Rockbox animation after the boot logo: the Classy one shows the boot logo until the UI starts
if [ "$TYPE" != "y2" ]; then
    echo "==> Installing the Classy boot animation (app/src/y1/assets/boot/bootanimation.zip)"
    verify_sha256 "$REPO_ROOT/app/src/y1/assets/boot/bootanimation.zip" "$BOOT_ANIMATION_SHA256"
    sudo cp -f "$REPO_ROOT/app/src/y1/assets/boot/bootanimation.zip" "$MOUNT_SYS/media/bootanimation.zip"
    sudo chmod 644 "$MOUNT_SYS/media/bootanimation.zip"
    sudo chown root:root "$MOUNT_SYS/media/bootanimation.zip"
fi

# The wheel modules (tools/y1_wheel/README.md, tools/y2_wheel/README.md): install-recovery.sh loads the first one at each
# boot (Y1 y1_testadc.ko: the pad mask; Y2 y2_wheelangle.ko: the wheel angle), and the *_wheelfw.ko puts the Classy wheel
# firmware into the wheel controller one time
wheel_assets="$REPO_ROOT/app/src/$(wheel_flavor "$TYPE")/assets/wheel"
echo "==> Installing the wheel modules (${wheel_assets#"$REPO_ROOT"/}: $(wheel_modules "$TYPE" | sed 's/:[0-9a-f]*//g')) in /system/lib/modules"
for entry in $(wheel_modules "$TYPE"); do
    verify_sha256 "$wheel_assets/${entry%%:*}" "${entry#*:}"
done
sudo mkdir -p "$MOUNT_SYS/lib/modules"
for entry in $(wheel_modules "$TYPE"); do
    module="${entry%%:*}"
    sudo cp -f "$wheel_assets/$module" "$MOUNT_SYS/lib/modules/$module"
    sudo chmod 644 "$MOUNT_SYS/lib/modules/$module"
    sudo chown root:root "$MOUNT_SYS/lib/modules/$module"
done

echo "==> Configuring /system/etc/install-recovery.sh for SuperSU and FM radio"
sudo tee "$MOUNT_SYS/etc/install-recovery.sh" > /dev/null << 'EOF'
#!/system/bin/sh

# Launch SuperSU daemon if present (required under SELinux enforcing on KitKat)
if [ -f /system/xbin/daemonsu ]; then
    /system/xbin/daemonsu --auto-daemon &
elif [ -f /system/xbin/su ]; then
    /system/xbin/su --daemon &
fi

# Ensure FM radio hardware character device nodes exist and are accessible by all apps
[ ! -c /dev/fm ] && mknod /dev/fm c 193 0 2>/dev/null
chmod 666 /dev/fm 2>/dev/null
chmod 666 /dev/FM50AF 2>/dev/null
chown system:media /dev/fm 2>/dev/null

# Bypass Android safe media volume limit (>80% headphone cap)
setprop audio.safemedia.bypass true
settings put global audio_safe_volume_state 2 2>/dev/null
settings put system audio_safe_volume_state 2 2>/dev/null
settings put global safe_media_volume_enabled 0 2>/dev/null
settings put system safe_media_volume_enabled 0 2>/dev/null

# Y2: stop daemons it cannot use (logs, analog TV, OTA, A-GPS, MTK device management). init starts them at each
# boot. ctl.stop needs no Java VM. Their files stay executable: without the execute bit, init restarts them every 5 s.
# rild, gsm0710muxd and com.android.phone stay: in airplane mode the MTK RIL powers the modem off.
if [ "$(getprop ro.product.model)" = "Y2" ]; then
    for svc in mobile_log_d netdiag matv agpsd fotabinder DMAgent PPLAgent; do
        setprop ctl.stop $svc
    done
fi

# Reset cached NVRAM volume table once so the patched libaudiocustparam.so takes effect on existing installs
if [ ! -f /data/nvram/.audio_vol_lowgain_v1 ]; then
    rm -f /data/nvram/APCFG/APRDEB/Audio_Vol_custom
    mkdir -p /data/nvram 2>/dev/null
    touch /data/nvram/.audio_vol_lowgain_v1 2>/dev/null
    chmod 644 /data/nvram/.audio_vol_lowgain_v1 2>/dev/null
fi

# Start the MediaTek Bluetooth daemon (mtkbt) early.
# It is declared oneshot+disabled in init.rc so it won't auto-start — we must kick it here.
# Without mtkbt running, bluetooth.blueangel.so cannot open /dev/socket/bt.int.adp and ALL
# BT operations (power-on, connect, unpair) fail with "No such file or directory".
setprop ctl.start mtkbt

# USB device name: init never sets it, so computers show the kernel default "MediaTek MT65xx Android Phone".
# Use the maker and the model instead (as AOSP init.usb.rc does). It shows at the next USB connection.
echo -n Innioasis > /sys/class/android_usb/android0/iManufacturer
echo -n "$(getprop ro.product.model)" > /sys/class/android_usb/android0/iProduct

# Prevent Bluetooth from auto-enabling on every boot / com.android.bluetooth restart.
# The MTK firmware persists BT state in persist.bluetooth.on; clearing it means the user's
# explicit OFF choice is respected after reboot rather than being overridden by the stack.
setprop persist.bluetooth.on 0

# No window animations (instant iPod-like screen changes) and no lockscreen. Android keeps these settings, so set
# them once. Each settings call starts a Java VM, so wait for the boot in the background: Bluetooth above starts on time.
# animator_duration_scale stays: at 0 every View.animate() in the app (Cover Flow, menu focus) jumps to its end.
if [ ! -f /data/local/.ui_settings_v1 ]; then
    (
        while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done
        settings put global window_animation_scale 0 \
            && settings put global transition_animation_scale 0 \
            && settings put secure lockscreen.disabled 1 \
            && touch /data/local/.ui_settings_v1
    ) &
fi
EOF
# The wheel modules at each boot: the boot script of this player (as the app's WheelModules installs it on OTA players)
sudo cp -f "$wheel_assets/boot.sh" "$MOUNT_SYS/etc/classy_wheel.sh"
sudo chmod 644 "$MOUNT_SYS/etc/classy_wheel.sh"
sudo chown root:root "$MOUNT_SYS/etc/classy_wheel.sh"
printf '\n# The wheel modules of Classy (tools/y1_wheel, tools/y2_wheel)\n%s\n' "$WHEEL_HOOK" | sudo tee -a "$MOUNT_SYS/etc/install-recovery.sh" > /dev/null
sudo chmod 755 "$MOUNT_SYS/etc/install-recovery.sh"
sudo chown root:root "$MOUNT_SYS/etc/install-recovery.sh"

if [ -d "$MOUNT_SYS/bin" ]; then
    sudo rm -f "$MOUNT_SYS/bin/install-recovery.sh"
    sudo ln -sf /system/etc/install-recovery.sh "$MOUNT_SYS/bin/install-recovery.sh" 2>/dev/null || \
    sudo cp -f "$MOUNT_SYS/etc/install-recovery.sh" "$MOUNT_SYS/bin/install-recovery.sh"
fi

if [ -f "$MOUNT_SYS/build.prop" ]; then
    if ! grep -q "^audio.safemedia.bypass" "$MOUNT_SYS/build.prop"; then
        echo "==> Setting audio.safemedia.bypass=true in build.prop"
        echo "audio.safemedia.bypass=true" | sudo tee -a "$MOUNT_SYS/build.prop" > /dev/null
    fi
    if [ "$TYPE" = "y2" ]; then
        echo "==> Setting ro.radio.noril=1 and ro.carrier=wifi-only in build.prop"
        for radio_prop in ro.radio.noril=1 ro.carrier=wifi-only; do
            # Android 4.4 keeps the first value of a ro.* key: drop each old line, then add the key once
            sudo sed -i "/^${radio_prop%%=*}=/d" "$MOUNT_SYS/build.prop"
            echo "$radio_prop" | sudo tee -a "$MOUNT_SYS/build.prop" > /dev/null
        done
    fi
fi

if [ -f "$MOUNT_SYS/framework/framework-res.apk" ]; then
    echo "==> Patching framework-res.apk to disable Safe Media Volume"
    sudo python3 "$REPO_ROOT/tools/patch_safe_volume.py" "$MOUNT_SYS/framework/framework-res.apk"
    sudo chmod 644 "$MOUNT_SYS/framework/framework-res.apk"
    sudo chown root:root "$MOUNT_SYS/framework/framework-res.apk"

    # The jar is the Y2's Android 4.4 android.policy.jar with the patch: in the Y1's Android 4.2 it does not match
    # the framework (and its odex files), so Y1 ROMs keep the stock jar and the stock boot strings
    if [ "$TYPE" = "y2" ]; then
        echo "==> Patching boot screen (android.policy.jar + boot strings)"
        verify_sha256 "$REPO_ROOT/tools/rom_assets/android.policy.jar" "$BOOT_POLICY_JAR_SHA256"
        sudo cp -f "$REPO_ROOT/tools/rom_assets/android.policy.jar" "$MOUNT_SYS/framework/android.policy.jar"
        sudo rm -f "$MOUNT_SYS/framework/android.policy.odex"
        sudo chmod 644 "$MOUNT_SYS/framework/android.policy.jar"
        sudo chown root:root "$MOUNT_SYS/framework/android.policy.jar"
        sudo python3 "$REPO_ROOT/tools/swap_boot_strings.py" "$MOUNT_SYS/framework/framework-res.apk"
        sudo chmod 644 "$MOUNT_SYS/framework/framework-res.apk"
        sudo chown root:root "$MOUNT_SYS/framework/framework-res.apk"
    else
        echo "==> Y1 (Android 4.2): stock boot screen kept (the Classy boot screen jar is for Android 4.4)"
    fi
fi

# Y2 Solar base only: strip Solar before installing Classy. Type a|b skip this (Y1 path unchanged).
if [ "$TYPE" = "y2" ]; then
    strip_solar_artefacts "$MOUNT_SYS" "$MOUNT_USER"
    echo "==> Patching Y2 audio gain table for quiet headphone listening"
    sudo python3 "$REPO_ROOT/tools/patch_y2_audio.py" "$MOUNT_SYS/lib/libaudiocustparam.so"
    sudo chmod 644 "$MOUNT_SYS/lib/libaudiocustparam.so"
    sudo chown root:root "$MOUNT_SYS/lib/libaudiocustparam.so"

    echo "==> Turning off the SystemUI low-battery dialog and sound in framework-res.apk"
    sudo python3 "$REPO_ROOT/tools/patch_low_battery_warning.py" "$MOUNT_SYS/framework/framework-res.apk"
    sudo chmod 644 "$MOUNT_SYS/framework/framework-res.apk"
    sudo chown root:root "$MOUNT_SYS/framework/framework-res.apk"

    echo "==> Installing stock Bluetooth.apk + Bluetooth.odex (tools/rom_assets) in /system/app"
    verify_sha256 "$REPO_ROOT/tools/rom_assets/Bluetooth.apk" "$Y2_BT_APK_SHA256"
    verify_sha256 "$REPO_ROOT/tools/rom_assets/Bluetooth.odex" "$Y2_BT_ODEX_SHA256"
    sudo mkdir -p "$MOUNT_SYS/app"
    for bt_file in Bluetooth.apk Bluetooth.odex; do
        sudo cp -f "$REPO_ROOT/tools/rom_assets/$bt_file" "$MOUNT_SYS/app/$bt_file"
        sudo chmod 644 "$MOUNT_SYS/app/$bt_file"
        sudo chown root:root "$MOUNT_SYS/app/$bt_file"
    done

    # The Y2 has no phone: without HFP, PBAP and MAP a car asks for no phone book or messages,
    # so Settings shows no access dialog (the click wheel cannot answer it). A2DP and AVRCP stay on.
    # The manifest sets android:enabled of these profile components to the patched bools, so Android
    # disables them (also the PBAP receiver, which AdapterService does not control). Only an explicit
    # `pm enable` in /data overrides this.
    echo "==> Turning off the hands-free, phone book and message profiles in Bluetooth.apk"
    sudo python3 -B "$REPO_ROOT/tools/patch_bluetooth_profiles.py" "$MOUNT_SYS/app/Bluetooth.apk"
    sudo chmod 644 "$MOUNT_SYS/app/Bluetooth.apk"
    sudo chown root:root "$MOUNT_SYS/app/Bluetooth.apk"

    # Only for a re-signed MtkBt.apk (not in the repo). Bluetooth.apk and MtkBt.apk share
    # android.uid.bluetooth, so they need the same signature: the stock pair above needs
    # the stock MtkBt.apk of the base.
    if [ -f "$REPO_ROOT/tools/rom_assets/MtkBt.apk" ]; then
        echo "==> Installing signature-aligned MtkBt.apk (tools/rom_assets/MtkBt.apk)"
        sudo mkdir -p "$MOUNT_SYS/app"
        sudo cp -f "$REPO_ROOT/tools/rom_assets/MtkBt.apk" "$MOUNT_SYS/app/MtkBt.apk"
        sudo chmod 644 "$MOUNT_SYS/app/MtkBt.apk"
        sudo chown root:root "$MOUNT_SYS/app/MtkBt.apk"
        sudo rm -f "$MOUNT_SYS/app/MtkBt.odex"
    fi
fi

LAUNCHER_DIR="$(launcher_dir "$MOUNT_SYS")"
echo "==> Installing the launcher as /system/$LAUNCHER_DIR/com.themoon.y1.apk"
sudo rm -f "$MOUNT_SYS/app/com.themoon.y1.apk" "$MOUNT_SYS/priv-app/com.themoon.y1.apk"
sudo mkdir -p "$MOUNT_SYS/$LAUNCHER_DIR" "$MOUNT_SYS/usr/keylayout"
sudo cp "$LAUNCHER_APK" "$MOUNT_SYS/$LAUNCHER_DIR/com.themoon.y1.apk"
sudo chmod 644 "$MOUNT_SYS/$LAUNCHER_DIR/com.themoon.y1.apk"
sudo chown root:root "$MOUNT_SYS/$LAUNCHER_DIR/com.themoon.y1.apk"

# Android 4.2/4.4 unpack the native libraries of an APK only for user apps and updated system apps, not for
# an APK in /system/app or /system/priv-app: those must be in /system/lib. Without them, LibVLC calls System.exit(1) when a video
# opens (the app restarts at the main menu), and the ExoPlayer FLAC/Opus/FFmpeg extensions are not available.
echo "==> Installing the launcher's native libraries in /system/lib"
LAUNCHER_LIB_DIR="$WORK_DIR/launcher-lib"
mkdir -p "$LAUNCHER_LIB_DIR"
unzip -q -j -o "$LAUNCHER_APK" "$LAUNCHER_LIB_ABI_DIR/*.so" -d "$LAUNCHER_LIB_DIR" \
    || die "no $LAUNCHER_LIB_ABI_DIR native libraries in the launcher APK"
sudo mkdir -p "$MOUNT_SYS/lib"
for so in "$LAUNCHER_LIB_DIR"/*.so; do
    sudo cp -f "$so" "$MOUNT_SYS/lib/"
    sudo chmod 644 "$MOUNT_SYS/lib/$(basename "$so")"
    sudo chown root:root "$MOUNT_SYS/lib/$(basename "$so")"
done

echo "==> Patching userdata partition"
sudo rm -rf "$MOUNT_USER/org.rockbox"
sudo rm -f "$MOUNT_USER/com.innioasis.y1.apk"
sudo rm -f "$MOUNT_USER/data/com.innioasis.y1.apk"
sudo rm -f "$MOUNT_USER/jj_launcher.apk"
sudo rm -f "$MOUNT_USER/data/initialized"
sudo rm -f "$MOUNT_USER/data/jj_launcher_initialized"
sudo rm -rf "$MOUNT_USER/media/0/custom_media" \
            "$MOUNT_USER/media/custom_media"
if [ "$TYPE" = "y2" ]; then
    strip_solar_artefacts "$MOUNT_SYS" "$MOUNT_USER"
    sudo rm -f "$MOUNT_USER/data/nvram/APCFG/APRDEB/Audio_Vol_custom"
    sudo rm -f "$MOUNT_USER/data/nvram/.audio_vol_lowgain_v1"
fi

# Pin compatible keylayouts last on /system so first boot cannot
# inherit the Rockbox base map. Lives in system.img (not userdata).
# Y1: scripts/Stock.kl -> Generic.kl + Stock.kl.
# Y2: scripts/Y2.kl -> Generic.kl + device-named layouts (mtk-tpd-kpd carries the wheel).
if [ "$TYPE" = "y2" ]; then
    [ -f "$SCRIPT_DIR/Y2.kl" ] || die "missing $SCRIPT_DIR/Y2.kl"
    echo "==> Pinning Y2 keylayout (scripts/Y2.kl) for first boot"
    for kl_name in Generic.kl Stock.kl mtk-tpd-kpd.kl mtk-kpd.kl Rockbox.kl Y2-Rockbox.kl; do
        sudo cp "$SCRIPT_DIR/Y2.kl" "$MOUNT_SYS/usr/keylayout/$kl_name"
        sudo chmod 644 "$MOUNT_SYS/usr/keylayout/$kl_name"
        sudo chown root:root "$MOUNT_SYS/usr/keylayout/$kl_name"
        echo "  /system/usr/keylayout/$kl_name"
    done
else
    echo "==> Pinning Y1 keylayout (scripts/Stock.kl)"
    # mtk-kpd.kl too: the Y1 keypad/wheel device is named mtk-kpd, so Android reads that file
    # (not Generic.kl) and its stock content sends DPAD_UP/DOWN for the wheel, which the launcher ignores.
    for kl_name in Stock.kl Generic.kl mtk-kpd.kl; do
        sudo cp "$SCRIPT_DIR/Stock.kl" "$MOUNT_SYS/usr/keylayout/$kl_name"
        sudo chmod 644 "$MOUNT_SYS/usr/keylayout/$kl_name"
        sudo chown root:root "$MOUNT_SYS/usr/keylayout/$kl_name"
    done
fi

audit_rom_contents "$BASE_DIR" "$MOUNT_SYS" "$MOUNT_USER" "$TYPE"

echo "==> Syncing and unmounting images"
sync
sudo umount "$MOUNT_SYS"
sudo umount "$MOUNT_USER"
MOUNT_SYS=""
MOUNT_USER=""

rm -f "$BASE_DIR/rom.zip"
rm -rf "$BASE_DIR/mount_sys" "$BASE_DIR/mount_user"

mkdir -p "$(dirname "$OUTPUT")"
echo "==> Creating $OUTPUT"
rm -f "$OUTPUT"
(
    cd "$BASE_DIR"
    # Pack base contents (scatter, images, SP Flash Tool helpers, etc.).
    zip -r -q "$OUTPUT" ./*
)

echo "==> Built $OUTPUT ($(du -h "$OUTPUT" | awk '{print $1}'))"
