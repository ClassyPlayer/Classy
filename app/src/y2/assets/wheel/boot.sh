
# Added to the end of /system/etc/install-recovery.sh (init runs it as root at each boot) by scripts/build-rom.sh, and by
# the app's migration 22 on players that got Classy by an app update (Migration022WheelModules), which also runs it once.
# Keep it idempotent: it can run again while the modules are loaded.
# Y2: the wheel angle, for Wheel Mode (Smooth, Quick). y2_wheelangle.ko adds /proc/tpd_wheelAngle (the controller's own
# angle, 200 steps a turn) only with the Classy wheel firmware (reg 9 = 0xa6): when the wheel controller answers
# (reg 0 = 0xaa) with another firmware, y2_wheelfw.ko puts it in, one time, and y2_wheelangle.ko loads again
# (tools/y2_wheel/README.md). Without it, the app uses the pad mask of /proc/tpd_testAdcCh.
if [ "$(getprop ro.product.model)" = "Y2" ] && [ -f /system/lib/modules/y2_wheelangle.ko ]; then
    insmod /system/lib/modules/y2_wheelangle.ko
    set -- $(cat /proc/tpd_y2_regs 2>/dev/null)
    if [ "$1" = aa ] && [ "${10}" != a6 ]; then
        insmod /system/lib/modules/y2_wheelfw.ko mode=install
        rmmod y2_wheelangle
        insmod /system/lib/modules/y2_wheelangle.ko
    fi
fi
