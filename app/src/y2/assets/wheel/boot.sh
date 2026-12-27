
# /system/etc/classy_wheel.sh: /system/etc/install-recovery.sh runs it (as root, at each boot) from one line. Installed
# by scripts/build-rom.sh, and by the app (WheelModules, at each app start: also on players that got Classy by an app
# update, and when this file changes), which runs it with "reload" so a new module takes effect without a reboot. Keep
# it idempotent: it can run again while the modules are loaded. A marker register says that the controller has this
# version of the Classy wheel firmware: a new firmware patch takes a new marker in y2_wheelfw.c and y2_wheelangle.c, so
# that this script puts the new firmware in once.
# The charging modules go first: a sleeping wheel controller exits this script below (exit 2), and they must load anyway.
# A failed load is the exit code at the end, so the app tries again, and the wheel part still runs.
charge_rc=0
# Y2: a charge current limit (Settings > Battery > Charge Speed), tools/y2_wheel/y2_chargelimit.c
if [ "$(getprop ro.product.model)" = "Y2" ] && [ -f /system/lib/modules/y2_chargelimit.ko ] && [ ! -d /sys/module/y2_chargelimit ]; then
    insmod /system/lib/modules/y2_chargelimit.ko || charge_rc=3
fi

# Y2: live ADC reads for the charge controller (Charge Speed: Auto), tools/y2_wheel/y2_adc.c
if [ "$(getprop ro.product.model)" = "Y2" ] && [ -f /system/lib/modules/y2_adc.ko ] && [ ! -d /sys/module/y2_adc ]; then
    insmod /system/lib/modules/y2_adc.ko || charge_rc=3
fi

# Y2: the wheel angle, for Wheel Mode (Smooth, Quick, Fine). y2_wheelangle.ko adds /proc/tpd_wheelAngle (the
# controller's own angle: the centre of 5 pads, 600 steps a turn) only with the Classy wheel firmware. The two known
# wheel firmwares of the kernels (20251218 and 20260810) each have their own Classy firmware and marker (reg 9 = 0xa6,
# or reg 11 = 0xa7): the second line of /proc/tpd_y2_regs is "classy 1" when the marker of this kernel is there. When
# the wheel controller sleeps (reg 0 != 0xaa), exit 2 without unloading a loaded module: reloading while asleep drops
# /proc/tpd_wheelAngle until reboot. When it answers (reg 0 = 0xaa) with another firmware ("classy 0"), y2_wheelfw.ko
# puts it in, one time, and y2_wheelangle.ko loads again (tools/y2_wheel/README.md). y2_wheelfw.ko writes nothing on
# another kernel. Without the Classy firmware, the app uses the pad mask of /proc/tpd_testAdcCh.
mode="$1"
if [ "$(getprop ro.product.model)" = "Y2" ] && [ -f /system/lib/modules/y2_wheelangle.ko ]; then
    loaded=1
    if [ ! -e /proc/tpd_y2_regs ]; then
        insmod /system/lib/modules/y2_wheelangle.ko || exit 3
        loaded=0
    fi
    set -- $(cat /proc/tpd_y2_regs 2>/dev/null)
    [ "$1" = aa ] || exit 2
    if { [ "$loaded" = 1 ] && [ "$mode" = reload ]; } || { [ "${17}" = classy ] && [ "${18}" = 1 ] && [ ! -e /proc/tpd_wheelAngle ]; }; then
        rmmod y2_wheelangle || exit 3
        insmod /system/lib/modules/y2_wheelangle.ko || exit 3
        set -- $(cat /proc/tpd_y2_regs 2>/dev/null)
        [ "$1" = aa ] || exit 2
    fi
    if [ "${17}" = classy ] && [ "${18}" = 0 ]; then
        insmod /system/lib/modules/y2_wheelfw.ko mode=install
        rmmod y2_wheelangle
        insmod /system/lib/modules/y2_wheelangle.ko
    fi
fi
exit $charge_rc
