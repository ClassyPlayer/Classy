Binary assets for the flashable `rom.zip`, kept in the repo so ROM builds are reproducible without depending on a local Innioasis Updater install.

## `logo_classy.bin` — the one to actually use

**Classy**, white logo centered on black, 480×360 (the Y1's real panel resolution). This is what goes into new `rom.zip` builds as `logo.bin` (picked up automatically by `scripts/build-rom.sh`). Generated from `docs/icons/icon.png` by [`tools/build_boot_logo.py`](../build_boot_logo.py):

```bash
python3 tools/build_boot_logo.py docs/icons/icon.png tools/rom_assets/logo_classy.bin
```

Requires Pillow and numpy (`pip install Pillow numpy`).

## `logo_inniclassic.bin` — previous branding asset

The previous **InniClassic** bold text splash, kept for historical reference. Also buildable with `build_boot_logo.py`:

```bash
python3 tools/build_boot_logo.py "InniClassic" tools/rom_assets/logo_inniclassic.bin
```

## `logo_stock_innioasis.bin` — reference sample, not shipped

The `LOGO` partition (boot splash, 3 MB, `MT6572_Android_scatter.txt` partition `SYS13`) extracted from a genuine Innioasis Y1 stock firmware ZIP (`y1-community_y1-stock-rom_ADB-2.1.9`, matches the "System Software 2.1.9" the standalone APK install path is verified against). Kept around as the header template `build_boot_logo.py` copies bytes 0–511 from (see format notes below) — not meant to be flashed itself.

The `system.img`/`rom.zip` builds through v1.3.2 shipped a **Rockbox**-branded `logo.bin` instead of either of the above — a leftover from the source device the original 12-partition set was captured from (its history: stock firmware → Rockbox → this launcher). It was a valid, correctly-structured `LOGO` partition, so it flashed and displayed fine, just with Rockbox's splash instead of anything InniClassic- or Innioasis-branded.

## `app/src/y1/assets/boot/bootanimation.zip` — Y1 boot animation

It is an asset of the Y1 app (not in this folder), so the ROM and the app have one copy. The Y1 bases (type a|b) have the Rockbox animation in `/system/media/bootanimation.zip`: it shows after the boot logo until the UI starts. This zip has one frame, the picture of stream 0 of `logo_classy.bin`, so the Classy boot logo stays until the UI starts. Built by [`tools/build_boot_animation.py`](../build_boot_animation.py) (stored zip, fixed file times; build it again after a change of the logo, and update `BOOT_ANIMATION_SHA256` in `scripts/build-rom.sh`):

```bash
python3 tools/build_boot_animation.py
```

`scripts/build-rom.sh a|b` checks the hash, installs it as `/system/media/bootanimation.zip` (root:root 644), and the audit fails if it is not there. The Y2 ROM keeps the animation of its base.

## `Bluetooth.apk` + `Bluetooth.odex` — Y2 Bluetooth service

The Y2 base ROM (`y2-test`) has no `Bluetooth.apk`, so Bluetooth cannot turn on (#21). These are the original `/system/app/Bluetooth.apk` + `Bluetooth.odex` of the same Innioasis build as the base (fingerprint `Y2/Y2/Y2:4.4.2/KOT49H/1779084676:user/test-keys`), taken from `original_system.img` in the y1-community [`y2-ata`](https://github.com/y1-community/y2-ata-rom/releases/tag/y2-ata) ROM (`rom_y2.zip`). They are signed with the same Innioasis key as the stock `MtkBt.apk`, and the odex matches the base framework, so they need no patch or re-signing.

| File | Size | SHA-256 |
|---|---|---|
| `Bluetooth.apk` | 442,761 | `064855fd299e54d30e114b4d441e1f14657e62b4325cfed5e5c7b9a652e81b37` |
| `Bluetooth.odex` | 966,200 | `f543c2842589e70f6d4582e8992e2ccf1f2e0e1fa19b454fabf039b5f8e08fc2` |

`scripts/build-rom.sh y2` checks both hashes, installs the files in `/system/app` (root:root 644), then runs [`tools/patch_bluetooth_profiles.py`](../patch_bluetooth_profiles.py) on the installed `Bluetooth.apk` (hands-free, phone book and message profiles off; only `resources.arsc` changes, as with the `framework-res.apk` patches, so the odex still matches). The files here stay stock. The audit fails if the files are missing, if the odex is different, or if the installed APK is not the patched stock APK (SHA-256 `99d8d244e6dd083266985ef473bbe86fe51026d11ab724f9a78ca677cc388013`). Keep the stock `MtkBt.apk`.

## `android.policy.jar` — Classy boot screen (TYPE_BOOT_PROGRESS dialog)

Android 4.4 KitKat system dialog (`PhoneWindowManager$29` in `system_server`) shown on boot during `dexopt` ("Android is upgrading..."). Stock version draws a Holo title bar, spinner, and dark grey rectangle.

This patched jar removes the title bar (`setTitle(null)`), hides the circular spinner, styles the background to solid black, horizontally and vertically centers the text at 22sp white `sans-serif-light`, and adds an iPod Classic-style horizontal progress bar below the message that fills as packages are optimized.

| File | Size | SHA-256 |
|---|---|---|
| `android.policy.jar` | 117,716 | `e4a0adb8281e5940220ad810d48bd797ddaf4e961d4cc7ef1a1f9533b4f6880a` |

`scripts/build-rom.sh y2` installs it to `/system/framework/android.policy.jar` (root:root 644) and removes `/system/framework/android.policy.odex` so Dalvik re-optimizes the jar into `/data/dalvik-cache`. Pair with [`tools/swap_boot_strings.py`](../swap_boot_strings.py) for `framework-res.apk` boot message text ("Updating X of Y", "Starting up…", "Finishing up…").

Y1 ROMs (type a|b, Android 4.2) keep the stock jar and boot strings: this jar is the Android 4.4 one, and the app does not install it below Android 4.4 or on a device that is not a Y2.

## Y2 boot chain and partition table: stock 3.2.8

These files are not in the repo: `scripts/build-rom.sh y2` downloads two archives and checks their SHA-256.

| Archive | What the Y2 ROM takes from it |
|---|---|
| Y2 base, `rom_y2.zip` of the [`y2-test`](https://github.com/ryan-specter/jj_auto/releases/tag/y2-test) release (an Innioasis test build of 2026-05-18 with root ADB, in a Solar pack) | `system.img`, `userdata.img`, `cache.img`, `secro.img`, `MBR`, and the ramdisks of `boot.img` and `recovery.img` |
| Innioasis stock firmware 3.2.8, `rom_y2.zip` of the [`3.2.8-fm`](https://github.com/y1-community/y1-stock-rom/releases/tag/3.2.8-fm) release of y1-community/y1-stock-rom (a read-back of a retail player) | the preloader, `lk.bin`, the kernel of `boot.img` and `recovery.img`, the scatter file, `EBR1` (changed, see below) |

| File in the ROM | Content | SHA-256 |
|---|---|---|
| `preloader_eastaeon82_wet_kk.bin` | stock, build 2026-08-19 (120,384 bytes) | `7c9957cdb7d8c81c76272e9fe595ae5cde96a4429e68ef93e2b10c833023e3db` |
| `lk.bin` | stock, as read back: 242,440 bytes and zeros to the partition size (393,216 bytes) | `f90386d286f98d447b5b0ea7e02cafc3a76121c3818246f932949ab48f33bdb5` |
| kernel in `boot.img` and `recovery.img` | stock, `Linux version 3.4.67 (build@113) #1 SMP PREEMPT Wed Aug 19 10:55:30 CST 2026`, with its MediaTek header (4,944,896 bytes) | `e7f0466fc32f3653659d15f563f4ab74bc66b3bad9e49d25dec930c6c4a85f6c` |
| `MT6582_Android_scatter.txt` | stock | `e5fe03e9f3219cc9b5ead27892f2ddb722acc16adce3306d27feb87893cd977e` |

[`tools/y2_boot_chain.py`](../y2_boot_chain.py) makes the images and checks them in the audit:

- **`boot.img`, `recovery.img`**: the stock kernel with the ramdisk of the base. The stock ramdisk has no `/sbin/adbd`, `ro.secure=1`, `ro.adb.secure=1` and `persist.sys.usb.config=mass_storage`, and it keeps the music on a FAT partition. The ramdisk of the base has `adbd`, `ro.secure=0`, `ro.adb.secure=0`, `persist.sys.usb.config=mtp,adb` (root ADB) and keeps the music in `/data/media` (`init.ssd.rc`), as `system.img` of the base needs it. The stock images are read-backs of the 16 MB partitions; the new images have the size of their content.
- **Scatter file**: the stock preloader, `lk.bin` and kernel have the stock partition table in their code: 21 entries, with `EBR2` and `FAT`. The base has 19. The kernel copies the table that the flash tool wrote from the scatter file (PMT) into its own table entry by entry, and does not compare the names. With the scatter file of the base, the kernel would have `expdb` (its panic log) at the start of `/system`, and no reserved area at the end of the flash (the entry `bmtpool`). So the ROM has the stock scatter file: `ANDROID`, `CACHE` and `USRDATA` start 0x80000 bytes later than in the ROMs before. The table on the flash then agrees with the kernel when it has 21 entries: the factory table, or a table that SP Flash Tool wrote from this scatter file. A player that SP Flash Tool formatted with an older Classy ROM has a table of 19 entries, and a flash tool that does not write the table (MTKClient) leaves it: flash such a player with SP Flash Tool (*Firmware Upgrade*).
- **`EBR1`, `EBR2`**: the stock `EBR1` has `ANDROID`, `CACHE`, `USRDATA` (800 MB) and a link to `EBR2`, which has `FAT` (the rest of the flash). The Y2 ROM has no FAT partition: its `EBR1` gives the rest of the flash to `USRDATA` (as the `EBR1` of the base does) and has no link, and its `EBR2` is empty. The kernel finds `/system`, `/cache` and `/data` by the partition number (5, 6, 7), which is the same.

The first flash of a ROM with this partition table on a player that has an older Classy ROM must be a full flash that also writes `USRDATA` (it erases the internal storage: copy the music from it first). `ANDROID`, `CACHE` and `USRDATA` move, so a flash of only `system.img` puts it 0x80000 bytes away from the partition that the `EBR1` on the player gives, and a flash that keeps the user data (*Keep my settings and media* in Innioasis Updater CE, or *Download Only* without `USRDATA` in SP Flash Tool) leaves a `/data` that does not mount: the player does not start.

A newer stock firmware: change `Y2_STOCK_URL` and the `Y2_STOCK_SHA256`, `Y2_PRELOADER_SHA256`, `Y2_LK_SHA256`, `Y2_KERNEL_SHA256` and `Y2_SCATTER_SHA256` values in `scripts/build-rom.sh`, and build the wheel modules for the new kernel ([`tools/y2_wheel`](../y2_wheel)).


## Format notes

MTK `LOGO` partition, fully reverse-engineered from stock firmware and `libshowlogo.so` (`check_logo_index_valid`). The container holds 39 image streams (stream 0 = primary boot logo, stream 38 = secondary splash, streams 1–37 = battery charging animations, percentages, and alerts):

- Bytes 0–3: constant `88 16 88 58` (`0x58881688` LE `PART_MAGIC`).
- Bytes 4–7: `uint32` LE `dsize`, partition payload size read by `mboot_common_load_logo` (equals the table's `total_size` field at byte 516).
- Bytes 8–11: ASCII `LOGO` tag.
- Bytes 12–511: reserved MTK partition header padding (copied verbatim from stock reference).
- Byte 512: `uint32` LE `frame_count` (39 in stock firmware).
- Byte 516: `uint32` LE `total_size` (cumulative size of table + all streams, matching bytes 4–7).
- Byte 520 onward: `frame_count` × `uint32` LE cumulative byte offsets measured from byte 512:
  - `offset[0] = 520 + 4 * frame_count - 512 = 164` (the start of stream 0 relative to byte 512).
  - `offset[i] = offset[i-1] + len(stream[i-1])`.
  - For stream $i$, LK calculates length as `offset[i+1] - offset[i]` (or `total_size - offset[i]` for the last stream) and payload address as `table_base + offset[i]`.
- From there: individual `zlib`-compressed streams. Streams 0 and 38 are raw RGB565 (`(R>>3)<<11 | (G>>2)<<5 | B>>3`, little-endian `uint16` per pixel, row-major, 480×360), while other streams contain charging animations and UI elements.


When rebuilding `rom.zip`, use `logo_classy.bin` in place of `logo.bin` from the reference partition set (everything else — `EBR1`, `MBR`, `boot.img`, `cache.img`, `lk.bin`, `preloader_g368_nyx.bin`, `recovery.img`, `secro.img`, `userdata.img`, `MT6572_Android_scatter.txt` — stays whatever the previous release's `rom.zip` shipped, only `system.img`'s APK and the logo change).

## Wheel kernel modules (Y1 pads, Y2 angle)

They are not here: they are in the app's assets (`app/src/y1/assets/wheel/`, `app/src/y2/assets/wheel/`), so that the
ROM build and the app (`WheelModules`) use the same files. See [`tools/y1_wheel`](../y1_wheel) and
[`tools/y2_wheel`](../y2_wheel).
