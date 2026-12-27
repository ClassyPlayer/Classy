# Y2 wheel angle

The Y2 kernel's `/proc/tpd_testAdcCh` gives the mask of the 15 touch pads under the thumb: 30 positions a turn (12°).
The wheel controller also computes a finer angle, 200 steps a turn (1.8°), but the stock firmware uses it only for its
step keys and gives it to no one. These two kernel modules give it to the app. They are in the Y2 app's assets
(`app/src/y2/assets/wheel/`, with `boot.sh`, the boot block). The Y2 ROM (`scripts/build-rom.sh y2`) installs them and
`boot.sh` as `/system/etc/classy_wheel.sh`, which `/system/etc/install-recovery.sh` runs at each boot (one line); on a player that got Classy by an app
update, the app (`WheelModules`, at each start, with root) does the same and runs the script once; it also brings a new
version of a module or of the script with a later app update. A new firmware patch takes a new marker in the
flasher and the loader module, so the script puts it in once.

Two wheel firmwares of the stock kernels are known. The same modules and the same script work with the two: the
firmware in the kernel says which one it is. On a kernel with another firmware the modules write nothing to the
controller and make no `/proc/tpd_wheelAngle` (one line in the kernel log says why).

| Kernel | Its wheel firmware (`spt511x_firmware`) | Classy regs |
|---|---|---|
| Classy base ROM (kernel of 2026-06-03) | `20251218_b9cdb6ae`, 0xef3 bytes, regs 0–8 | marker reg 9 = 0xa6, angle reg 10, pads regs 11–40 |
| Stock 3.2.1 (kernel of 2026-08-14), stock 3.2.4 and 3.2.8 (kernel of 2026-08-19) | `20260810_74c50539`, 0xf58 bytes, regs 0–10 (reg 9: the host writes 1–3 for the touch threshold 3000, 5000 or 7000; reg 10: the threshold now) | marker reg 11 = 0xa7, angle reg 12, pads regs 13–42 |

| File | What it does |
|---|---|
| `y2_wheelangle.c` → `y2_wheelangle.ko` | Adds `/proc/tpd_wheelAngle` (0444) only when the controller has the Classy wheel firmware of this kernel (its marker) at load time: read = the angle `0`–`599` (clockwise; pad p at p × 40, from the signals of the strongest pad and two neighbours on each side), or `-1` with no thumb. Also `/proc/tpd_y2_regs` (root; the boot script reads it): regs 0–15, then a line `classy 1` (the marker is there now) or `classy 0`. It uses the stock driver's `tpd_read_byte` (I²C 0-0051). |
| `y2_wheelfw.c` → `y2_wheelfw.ko` | One shot (the init always returns -EAGAIN). Puts the Classy wheel firmware into the controller with the stock kernel's own update functions (`spt511x_*`, programming port 0-0060). `mode=probe` writes nothing; `install` (the boot script uses it), `trial` (the next boot puts the stock firmware back; where `/system/etc/classy_wheel.sh` is installed, it then puts the Classy firmware in again: remove it first for a lasting return to stock) and `stock`. |

## The Classy wheel firmware

The stock firmware of the kernel (8051 code, `spt511x_firmware`) with two changes, made by `y2_wheelfw.ko` at run time
(no firmware file in this repository):

- The I²C slave also gives the regs after the stock ones: a marker of the Classy firmware, the angle of the stock main
  loop (the strongest pad and its two neighbours; RAM 0x12, 0xff = no thumb) and the signal of each pad (low 16 bits,
  high byte first; `y2_wheelangle.ko` reads the pads near the thumb). The stock regs and all writes stay as they are.
- In test mode (reg 5 = 2) the main loop also computes the angle. The stock firmware computes it only in normal mode.
- The buttons, the step keys and the pad mask (regs 7/8) stay as they are.

For `20260810` these are the same changes at other addresses: its I²C code is that of `20251218` moved by 0x65, with
the regs at RAM 0x79 (not 0x75) and 11 of them (not 9), so the Classy regs start at 11 and its own regs 9 and 10 stay.
Its angle code (0x0997, was 0x0932) gives the same angle and pad signals for the same pad data; it compares with the
threshold of reg 9 (3000 at start) where `20251218` has the fixed 3000. Its main loop keeps the pad mask in RAM
(0x61/0x62), not in R4/R5, so the new code for the test mode saves no register. The new code is after the stock
firmware (0x0f60–0x0f9f; the kernel's `spt511x_write_flash` takes addresses below 0x1000).

The kernel's update at boot compares the version tag in the controller's EEPROM (date and CRC of its firmware) with
its own, and writes its stock firmware when they are not equal: also when the controller has the firmware of the
other kernel. `install` writes the stock tag after the Classy firmware, so the update keeps it. The tag is erased
before each write: if a write fails or stops, the next boot writes the stock firmware again (and the boot script
tries again). `install` first compares the flash: when the controller has the Classy firmware and the stock tag, it
writes nothing.

Stock 3.2.1, 3.2.4 and 3.2.8 have the tag `20260810_74c50539` too. So after a return from a Classy ROM with this
kernel to one of them, the controller keeps the Classy wheel firmware (the stock regs, the step keys and the buttons
are the same). To remove it, use `mode=stock` before the return (*Test on a Y2*, below). A stock firmware with the
other tag (3.1.7) writes its own wheel firmware at its first boot.

`y2_wheelfw.ko` writes nothing when the kernel's tag is not one of the two, or the CRC of the kernel's firmware, a
changed place or the CRC of the Classy firmware that it makes (`57813372` from `20251218`, `add6be8e` from `20260810`)
is not as expected. The Classy firmware from `20260810` was checked without a player, in an 8051 emulation against
the stock firmware: its interrupt code (the same reads of the stock regs, the same writes, the same stack depth), its
test mode (the same pad mask and interrupt pulse; no more stack than the stock normal mode) and its angle code
(against that of `20251218`).

Measured on a Y2 with `20251218` (thumb on the pads, test mode): the angle and the pad mask agree (median 0.03 pad); a
still thumb changes the angle by at most 1 step; thumb taps on Menu, Next, Play/Pause and Previous give about 52, 101, 146 and 196
(pads 4, 7.5, 11 and 15). A thumb touches off the centre of its tip (a fingertip at 3 o'clock gives about 97), so the app
uses the even grid: 50, 100, 150 and 200 (pads 3.75, 7.5, 11.25 and 15; the angle is pad × 200 / 15). Between two
pads the angle jumps 6–8 steps (the formula uses three pads), so the steps are 1.8° inside a pad and about 13° at its
edges: still finer than the 12° of the mask, and the same at each turn.

## Build

```bash
tools/wheel_kmod/build.sh y2
```

Needs Docker. As for the Y1 (the same script and image), but against Linux 3.4.67 (`vexpress_defconfig` +
`y2_config`), into `app/src/y2/assets/wheel/` (with `boot.sh`, the boot block); it checks the vermagic (`3.4.67 SMP preempt mod_unload ARMv7 `) and the size of
`struct module` (0x13c; the stock kernel calls `init` at 0xbc and `exit` at 0x134). After a change, update
`Y2_WHEELANGLE_SHA256`, `Y2_WHEELFW_SHA256` and `Y2_CHARGELIMIT_SHA256` and `Y2_ADC_SHA256` in `scripts/build-rom.sh`.

## Test on a Y2 (root)

```bash
adb push app/src/y2/assets/wheel/y2_wheelangle.ko app/src/y2/assets/wheel/y2_wheelfw.ko /data/local/tmp/
adb shell 'insmod /data/local/tmp/y2_wheelfw.ko mode=trial; dmesg | grep y2_wheelfw'
adb shell 'insmod /data/local/tmp/y2_wheelangle.ko; cat /proc/tpd_y2_regs; cat /proc/tpd_wheelAngle'
```

The kernel log shows the kernel's tag and the CRC of the Classy firmware; `/proc/tpd_y2_regs` then shows the marker
(reg 9 = `a6` or reg 11 = `a7`) and `classy 1`.
The screen must be on (with the screen off the controller sleeps, and each read gives 0xff). Keep it on during a run
of `y2_wheelfw.ko`: the touch driver resets the controller when the screen goes on, and can hold it in reset when the
screen goes off (the run then fails; after a write that failed, the next boot writes the stock firmware again).
Back to stock:
`am force-stop com.themoon.y1`, `rmmod y2_wheelangle`, `insmod y2_wheelfw.ko mode=stock`, then remove the two modules
from `/system/lib/modules`. Also remove `/system/etc/classy_wheel.sh`. Note: the app
(`WheelModules`) installs all of it again at its next start.

## Charge limit (`y2_chargelimit.ko`)

A wall charger charges the Y2 at 1100 mA, which heats it; the stock kernel has no setting for it (`Charging_CallState`
only pauses the charge). The module finds the battery driver's `set_bat_charging_current_limit(mA)` (not exported; -1 = no
limit) and gives it `/sys/module/y2_chargelimit/parameters/ma` (root, -1 to 2000). The app's Settings → Battery → Charge
Speed (`ChargeSpeed`) writes there the limit of its setting (Gentle 500, Slow 300, Auto from the PMIC temperature, Off 1 = no current; Fast -1) at each start, each charger plug and each setting change, and Auto each 10 s; `boot.sh` loads the module. Measured
on a Y2: the charger's sense voltage above the battery falls from ~170 mV to ~120 mV (300 mA) and ~85 mV (200 mA).

## Live ADC reads (`y2_adc.ko`)

The battery thread of the stock kernel measures the charger's sense voltage and the battery voltage about every 10 s, and
sysfs (`ISenseVoltage`, `batt_vol`) shows its last numbers (`batt_vol` is also an average of some minutes). The module finds
the driver's own ADC readers, `read_adc_v_i_sense` and `read_adc_v_bat_sense` (not exported), and gives each read of
`/sys/module/y2_adc/parameters/isense_mv` and `vbat_mv` (mV, a fresh measurement; `samples`, default 5, is the ADC's
average). The difference follows the charge current within ~2 s (the kernel's own numbers: ~10 s): 5 mA for each mV, from
a calibration with `tools/y2-adc-calibrate.sh` (59, 90, 139, 178, 218 mV at limits of 300 to 1100 mA, so a sense resistor
of 0.2 ohm). One read in some is wrong (the battery thread uses the ADC too): use the median of some reads.
`ChargeAuto.measuredMa()` does, and keeps the limit of Auto near the current that the charger gives.
