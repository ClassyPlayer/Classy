# Agents and contributors

## Two players, one codebase

The app has two flavors with the same `applicationId`: `y2` (Android 4.4, API 19, microSD at `/storage/sdcard1`) and
`y1` (Android 4.2, API 17, microSD at `/storage/sdcard0`). Every feature must work on both.

- Write code for API 17. Lint treats `NewApi` as fatal (`app/lint.xml`). Put fallbacks for newer APIs in
  `core/ApiCompat`.
- Get storage folders from `StoragePaths`. Do not write a card path in the code.
- Before a pull request, run `./gradlew testY1ReleaseUnitTest testY2ReleaseUnitTest lintY1Release`. If lint fails on
  errors that were there before your change, check that none of them is `NewApi` and none is in a file you changed.

### Hardware differences

| | Y2 | Y1 |
| :--- | :--- | :--- |
| Chip | MT6582 | MT6572 |
| Side buttons | Power, Volume Up, Volume Down | None |
| Click wheel | 15 touch pads. The step keys give 9 rows a turn. | 8 touch pads. The step keys give 8 rows a turn. |
| Wheel pads | The stock kernel gives them (`/proc/tpd_testAdcCh`). | Only with the Classy ROM: its kernel modules (`tools/y1_wheel/`) add the file and put the Classy firmware into the wheel chip. |
| Bluetooth | A2DP and AVRCP. The ROM turns HFP, PBAP and MAP off. | A2DP. No headset profile (`IBluetoothHeadset` is not found). |
| Games | The game core runs. | The game core needs Android 4.4: the games show "Games could not start on this Android version." |

- A feature that needs a side button must also have a path on the Y1: a Settings row or a click wheel action. For
  example, the Power screen opens only with a hold of Power, so each of its rows needs a place in Settings too. To turn
  the screen off, the Y1 uses a hold of Center on the main menu (on both players).
- Get the wheel numbers from `WheelPads.geometry`. Do not write them in the code.
- In the pad mode, the Y2 wheel sends no step keys, but the Y1 wheel still sends them. `PadWheel.filterKey` drops them while the
  thumb is on the pads.
- Both players have the same input device names (`mtk-tpd`, `mtk-kpd`, `mtk-tpd-kpd`) and the same adb serial
  (`0123456789ABCDEF`). With both on USB, use `adb -t <transport_id>` (from `adb devices -l`).

## Code

- Keep logic without Android types in its own classes, with JVM tests in `app/src/test/` (see `books/`, `photos/`,
  `managers/Aiff.kt`). Android code then only wires them to views and files.
- UI sizes are in iPod classic screen units (320×240). `ClassyMetrics` scales them to the screen of the player.
- A screen with rows uses the shared list code: `ListScreen` (or an `EdgeFadeListView`), rows from
  `ListItemViewFactory`, steps through `RowFocus.step`, and the focus look from `FocusLook`. The list then has List
  Glide, Wheel Mode Fine, Wheel Loop Scroll, List Edges and the scroll thumb. If the shared code does not fit (row size,
  speed), change the shared code. Do not write list code for one screen.
- The main menu rows are in `controllers/menu/MainMenuItems.kt`. Users hide and order them in Settings
  (`Prefs.MAIN_MENU_HIDDEN`, `Prefs.MENU_ORDER`).
- When the library scan reads something new, raise `CACHE_VERSION` in `MediaLibraryManager` and in
  `tools/build_library_cache.py` together. The app then discards the old cache and scans again (no migration).
- The native game core binds its JNI symbols to `com.themoon.y1.games.FliwheelBridge`. Renaming or moving that class
  needs a rebuild of `liblitewheel_android.so`.
- New icons come from Tabler Icons.

## Texts

- Every text that the user sees goes through `t()` / `localize()`, with its key in all files of
  `app/src/main/assets/languages/`. CI runs `python3 scripts/check_translations.py --strict`.
- A text with a count uses `Plurals.format`, with one form for each plural category of the language (see the README).
- The built-in languages always load from the app. An update of a language file needs no version or migration.

## Testing on a player

If `adb devices -l` lists a player, test the change on it, not only with unit tests. Build the flavor of that player
(`model:Y2` is `y2`).

- The app is a system app. On a player with an official firmware it is signed with the release key, so a debug build
  fails with `INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES`, and `adb uninstall` removes only the update, not the
  copy in `/system`. A firmware with your debug build (`scripts/build-rom.sh`, see the README; it needs Linux and
  `sudo`) lets `adb install -r` install your next debug builds. Flash it only when the owner of the player agrees:
  after it, the release updates (System Update) fail with the same certificate error until an official firmware is
  flashed again.
- After `adb install -r`, run `adb shell am force-stop com.themoon.y1`: HOME starts the new build. Do not reboot to
  restart it. An update with the same `versionCode` as the system copy is dropped at reboot.
- Menus: `adb shell input keyevent 21` / `22` turn the wheel, `23` is the centre button and `4` is Back. If Back does
  not act, send the top button as a real press. Find its device with `adb shell getevent -pl` (the one with
  `KEY_BACK`; the number is not the same on all players), then `adb shell sendevent /dev/input/eventN 1 158 1` and
  `adb shell sendevent /dev/input/eventN 0 0 0`, then about 150 ms later the same two with `0` in place of the last
  `1` of the first.
- Check which row has focus (a screenshot) before a scripted centre press or hold. On Now Playing, a hold opens the
  options, and two presses less than 300 ms apart change My Favorites (*Double-Click to Favorite*, On by default).
- Keep at least 130 ms between scripted wheel steps: 4 steps less than 100 ms apart start the letter jump in A–Z
  lists and Cover Flow, and the row counts are then wrong.
- Injected wheel steps do not reach the games. Ask a person to try the real wheel there.
- Screenshots: `adb shell screencap -p /data/local/tmp/s.png`, then `adb pull /data/local/tmp/s.png`. A sleeping
  screen gives a black picture: if `adb shell dumpsys power | grep mScreenOn` shows `false`, wake it with
  `adb shell input keyevent 26` first. On a screen that is on, the power key turns it off.
- Copy files off the player with `adb pull`, not `adb shell cat > file`: the adb shell of Android 4.4 turns LF into
  CRLF.
- If a `Log` line of the app does not show in `adb logcat`, check the result in the device state instead: shared
  preferences, `getprop`, `settings get`, files on the card. `adb shell am broadcast -a com.themoon.y1.RESCAN_LIBRARY`
  starts a library scan.
- Do not write to `/system` (remount, push to `priv-app` or `/system/lib`) without asking the owner of the player.
- In the pull request, say what you tested on which player and what you did not.

## Commits and pull requests

- Titles follow Conventional Commits, in plain words: `fix(tags): keep genre text after a number as it is written`.
- One change for each pull request. The description starts with `Closes #N.` when there is an issue, then a few short
  paragraphs: what changes for the user, any decision a reviewer should know, and what was tested on a player.
- Release notes: `.agents/skills/release-notes/` and `RELEASING.md`.

## Migrations

A migration (`app/src/main/java/com/themoon/y1/migrations/`) is for one of two changes:

1. A change outside the APK that an app update cannot deliver. System Update (OTA) installs only the APK. Examples: files
   in `/system`, the boot screen, framework resources.
2. A move of app or user files, when without it users cannot get to their data (for example playlists in an old
   folder).

- Do not write a migration for a default of a setting, the order or visibility of menu items, or a library rescan.
  Change the default in the code. Users change settings and menus in Settings. The code discards an old library cache
  and scans again.
- A migration must be idempotent. It must be safe on a player with a freshly flashed ROM, which can have the change
  already and has no old folders.
- Do not use the version or the id of a removed migration again (see `MigrationManager`).

The same rule is in the KDoc of `Migration` and `MigrationManager`.
