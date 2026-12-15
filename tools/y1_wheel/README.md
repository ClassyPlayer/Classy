# Y1 wheel pads

The Y2 kernel has `/proc/tpd_testAdcCh`: in its test mode, the wheel controller gives the mask of the touch pads under
the thumb, and Wheel Mode (Smooth, Quick) and the games use it (`PadWheel`, `WheelSensor`). The stock Y1 kernel has no
such file, and the stock Y1 wheel firmware does not give the mask. These two kernel modules add both. The Y1 ROMs
(`scripts/build-rom.sh a|b`) install them from the Y1 app's assets (`app/src/y1/assets/wheel/`) and `boot.sh` as
`/system/etc/classy_wheel.sh`, which `/system/etc/install-recovery.sh` runs at each boot (one line); on a player that got Classy by an app
update, the app (`WheelModules`, at each start, with root) does the same and runs the script once; it also brings a new
version of a module or of the script with a later app update. A new firmware patch takes a new marker (reg 9) in the
flasher, the loader module and `boot.sh`, so the script puts it in once.

| File | What it does |
|---|---|
| `y1_testadc.c` → `y1_testadc.ko` | Adds `/proc/tpd_testAdcCh` (0666, the same text as on the Y2) only when the controller has the Classy wheel firmware (reg 9 = 0xa5) at load time, so that the app shows Wheel Mode only when the pads work: write `1`/`0` = test mode on/off (controller reg 5 ← 2/0; a failed write gives an error and keeps the mode), read = `reg8 << 8 \| reg7` (the pad mask) or `Not in test mode`. Also `/proc/tpd_y1_regs` (root): regs 0–15. It uses the stock driver's `tpd_read_byte`/`tpd_write_byte` (I²C 1-0051). |
| `y1_wheelfw.c` → `y1_wheelfw.ko` | One shot (the init always returns -EAGAIN). Puts the Classy wheel firmware into the controller with the stock kernel's own update functions (`spt511x_*`, programming port 1-0060). `mode=probe` writes nothing; `install` (the boot script uses it), `trial` (the next boot puts the stock firmware back; where `/system/etc/classy_wheel.sh` is installed, it then puts the Classy firmware in again: remove it first for a lasting return to stock) and `stock`. |

## The Classy wheel firmware

The stock firmware (8051 code, `spt511x_firmware` in the kernel, 0xf79 bytes, CRC-32 `a32f5dd4`) with three changes,
made by `y1_wheelfw.ko` at run time (no firmware file in this repository):

- The I²C slave gives regs 7 and 8: the pad mask that the stock main loop makes already (RAM 0x3f/0x3e, from the touch
  status at XDATA 0xc829–0xc830). Bit i = pad i, 8 pads clockwise; reg 9 = 0xa5 marks the Classy firmware.
- Reg 5 = 2 (test mode) keeps the controller awake. The stock firmware goes to sleep 3 s after the last touch for each
  value other than 0 (and 1 = sleep now, for the kernel's suspend).
- The buttons and the step keys stay as they are; the app drops the step keys while the thumb is on the pads.

The kernel's update at boot compares the version tag in the controller's EEPROM (`20231204_a32f5dd4`, date and CRC) with
its own. `install` writes the stock tag after the Classy firmware, so the update keeps it. The tag is erased before each
write: if a write fails or stops, the next boot writes the stock firmware again (and the boot script tries again).
`install` first compares the flash: when the controller has the Classy firmware and the stock tag, it writes nothing.

`y1_wheelfw.ko` writes nothing when the kernel's firmware CRC, its tag or a changed place is not as expected.
Type A and type B (firmware before 2.0.0) have the same firmware and tag.

## Build

```bash
tools/wheel_kmod/build.sh y1
```

Needs Docker. It builds the modules against Linux 3.4.5 (`vexpress_defconfig` + `y1_config`) with GCC 4.7 (Ubuntu 14.04,
`arm-linux-gnueabi`), into `app/src/y1/assets/wheel/` (with `boot.sh`, the boot block), and checks the vermagic (`3.4.5 SMP preempt mod_unload ARMv7 `) and
the size of `struct module` (0x13c, as the stock modules). The build gives the same bytes each time. After a change,
update `Y1_TESTADC_SHA256` and `Y1_WHEELFW_SHA256` in `scripts/build-rom.sh`.

## Test on a Y1 (root)

```bash
adb push app/src/y1/assets/wheel/y1_testadc.ko app/src/y1/assets/wheel/y1_wheelfw.ko /data/local/tmp/
adb shell su -c 'insmod /data/local/tmp/y1_wheelfw.ko mode=probe; dmesg | grep y1_wheelfw'
adb shell su -c 'insmod /data/local/tmp/y1_testadc.ko; cat /proc/tpd_y1_regs'
```

Back to stock: `am force-stop com.themoon.y1` (it stops the pad reads), `rmmod y1_testadc` (it removes
`/proc/tpd_testAdcCh` and sets test mode off), `insmod y1_wheelfw.ko mode=stock`, then remove the two modules from
`/system/lib/modules`. Check that `/proc/tpd_testAdcCh` is not there. Also remove `/system/etc/classy_wheel.sh`. Note: the app
(`WheelModules`) installs all of it again at its next start.
