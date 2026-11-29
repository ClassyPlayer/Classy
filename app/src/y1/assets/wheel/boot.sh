
# /system/etc/classy_wheel.sh: /system/etc/install-recovery.sh runs it (as root, at each boot) from one line. Installed
# by scripts/build-rom.sh, and by the app (WheelModules, at each app start: also on players that got Classy by an app
# update, and when this file changes), which also runs it once. Keep it idempotent: it can run again while the modules
# are loaded. Reg 9 is the marker of this version of the Classy wheel firmware (a5): a new firmware patch takes a
# new marker in y1_wheelfw.c and y1_testadc.c and here, so that this script puts the new firmware in once.
# Y1: the wheel pads, for Wheel Mode (Smooth, Quick) and the games. y1_testadc.ko adds /proc/tpd_testAdcCh (the pad
# mask, as the Y2 kernel has it). It needs the Classy wheel firmware (reg 9 = 0xa5): when the wheel controller answers
# (reg 0 = 0x55) with another firmware, y1_wheelfw.ko puts it in, one time, and y1_testadc.ko loads again: it makes
# /proc/tpd_testAdcCh only when the firmware is there (tools/y1_wheel/README.md).
if [ "$(getprop ro.product.model)" = "Y1" ] && [ -f /system/lib/modules/y1_testadc.ko ]; then
    insmod /system/lib/modules/y1_testadc.ko
    set -- $(cat /proc/tpd_y1_regs 2>/dev/null)
    if [ "$1" = 55 ] && [ "${10}" != a5 ]; then
        insmod /system/lib/modules/y1_wheelfw.ko mode=install
        rmmod y1_testadc
        insmod /system/lib/modules/y1_testadc.ko
    fi
fi
