# Classy

<p align="center"><img src="https://img.shields.io/badge/Platform-Android%204.2%20%7C%204.4-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Platform"> <img src="https://img.shields.io/badge/Device-Innioasis%20Y1%20%7C%20Y2-blue?style=flat-square" alt="Device"> <img src="https://img.shields.io/badge/Status-Beta-Orange?style=flat-square" alt="Status"> <img src="https://img.shields.io/badge/License-GPL%20v3%2B-blue?style=flat-square" alt="License: GPL v3 or later"></p>

Classy is an iPod classic-style launcher, music player and firmware for the Innioasis Y1 and Y2. It brings the click wheel menus, Cover Flow, synced lyrics and Now Playing of the iPod classic, and adds what the iPod never had: Play On to a Sonos or smart TV, Bluetooth in the car, Wi-Fi and FM radio.

**Website, with screenshots and videos of each feature: [classyplayer.github.io/Classy](https://classyplayer.github.io/Classy/)**

| Music                                 | Now Playing                            | Cover Flow                                |
| ------------------------------------- | -------------------------------------- | ----------------------------------------- |
| ![Music menu](site/media/music-l.png) | ![Now Playing](site/media/theme-l.png) | ![Cover Flow](site/media/coverflow-l.png) |

The album covers in the screenshots are from Creative Commons albums, for example *Edge of Summer* by Tenth Cloud ([CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); photo Anatoliy Laptev, artwork Anna Riet). The credits and the licence of each album are at the end of [site/index.html](site/index.html), in *Music and covers in the screenshots*.

## Features

- **The iPod interface**: Classic Light and Classic Dark (Auto changes at sunrise and sunset), menus that slide, Cover Flow, a letter jump in long lists, and Now Playing with synced and romanised lyrics.
- **Voice Search**: hold Play/Pause and say a song, an album or an artist, also with names that are not English; the player recognises the speech itself, with no network ([set-up](https://classyplayer.github.io/Classy/docs.html#voice)).
- **Library**: music on the internal storage and the microSD card, by artist, album, genre, composer, folder and playlist. Favorites, Recently Played, Top 25 Most Played and Last.fm scrobbles.
- **More than music**: videos, a photo viewer with slideshows, audiobooks with bookmarks, an ebook reader (EPUB and TXT, with covers, chapters and bookmarks), podcasts, Music Quiz and iPod click wheel games (not on the Y1, which runs Android 4.2).
- **Wireless**: Play On (Sonos, DLNA, Google Cast), Bluetooth headphones and car audio, Jellyfin and WebDAV sync, upload from a browser, and updates over Wi-Fi.
- **FM radio** with saved stations, also with the screen off. **Battery** history of the last 24 hours and 10 days.

File formats, folders, covers, lyrics files, playlists and the known limits: [Files and limits](https://classyplayer.github.io/Classy/#files) on the website.

## Devices

| Player | Status |
| :--- | :--- |
| Innioasis Y2 | Supported. Each release has the firmware (`rom_y2.zip`) and the app (`Classy-<version>.apk`). |
| Innioasis Y1 | Supported. Each release has the firmware for players with stock firmware 2.0.0 or higher (`rom_y1_type_a.zip`) and below 2.0.0 (`rom_y1_type_b.zip`), and the app (`Classy-<version>-y1.apk`, Android 4.2). |

## Install

1. Open the [Classy page on innioasis.app](https://innioasis.app/firmware.html?brand=Innioasis&model=Y2&software=inniclassic-y2) and install **Innioasis Updater CE**.
2. In Updater CE, choose your player (**Y2** or **Y1**) and **Classy**. Select a release and click **Install / Restore**.
3. Power off the player. Connect it only when the updater asks. Keep the cable in until the update is done.

> [!WARNING]
> A full flash erases the internal storage. First copy your files from it to a computer. Music on the microSD card stays.

> [!IMPORTANT]
> Y2, releases after `20261215-beta`: the firmware has the partition table of stock firmware 3.2.8, and the system and user data partitions are at a new place. The first install on a player with an older Classy firmware must be a full flash. If Updater CE shows **Keep my settings and media**, turn it off: with the old user data, the player does not start. If SP Flash Tool formatted the player with an older Classy firmware, install with SP Flash Tool (*Firmware Upgrade*): [Y2 boot chain and partition table](tools/rom_assets/README.md#y2-boot-chain-and-partition-table-stock-328).

To install a downloaded firmware file or only the app (APK): [Install](https://classyplayer.github.io/Classy/#install) on the website.

## Updates

**Settings → About → Check for Updates** installs new releases over Wi-Fi. **Update Channel**, above it, chooses **Stable** or **Beta** (the releases marked Pre-release). All releases and their notes: [Releases](https://github.com/ClassyPlayer/Classy/releases).

## Build from source

You need JDK 17 and the Android SDK:

```bash
./gradlew assembleDebug testDebugUnitTest
```

`assembleY2Debug` builds only the Y2 app (Android 4.4) and `assembleY1Debug` only the Y1 app (Android 4.2); `assembleDebug` builds both.

- The Last.fm API keys are not in the repository. Without them, only the upload to Last.fm is off. To add them, make an API account at [last.fm/api/account/create](https://www.last.fm/api/account/create) and put `lastfm.api.key=…` and `lastfm.api.secret=…` in `local.properties`.
- A debug build has a different signing key from the releases, so it does not install over a release. To test it on a player, make a firmware with it on Linux (the script uses `sudo` and loop mounts): `scripts/build-rom.sh y2 --launcher-apk app/build/outputs/apk/y2/debug/app-y2-debug.apk rom_y2.zip`. For the Y1: `scripts/build-rom.sh a` (or `b`) `--launcher-apk app/build/outputs/apk/y1/debug/app-y1-debug.apk rom_y1_type_a.zip`.
- Bugs and ideas: [issues](https://github.com/ClassyPlayer/Classy/issues). Pull requests: one change each, with a [Conventional Commits](https://www.conventionalcommits.org/) title. Add each new text that the user sees to all files in `app/src/main/assets/languages/` (CI runs `python3 scripts/check_translations.py --strict`). A text with a count (`Plurals.format`) has one form for each plural category of the language, separated by `|`: one|other (English, Spanish), one|few|many (Polish, Russian), one form (Chinese, Japanese, Korean). The `Language code` key of each file selects these rules.
- Your own language: copy `english.json` from `app/src/main/assets/languages/` to the `Languages` folder of the player with a new name (for example `deutsch.json`), translate the values, and choose it in **Settings → General → Language**. The built-in languages always load from the app, so a file in `Languages` with the name of a built-in language is not used.
- Maintainers publish releases as described in [RELEASING.md](RELEASING.md).

## Credits and license

- Original InniClassic project by Fabian Zettl: [FabianZettl/inniclassic](https://github.com/FabianZettl/inniclassic).
- Derived from [ismileblue/y1_launcher](https://github.com/ismileblue/y1_launcher) (JJ Launcher / MO-ON Launcher) by ismileblue.
- The iPod Classic interface uses [Nimbus Sans](https://en.wikipedia.org/wiki/Nimbus_Sans) (URW++), a metric-compatible alternative to Helvetica. The icons are from [Tabler Icons](https://tabler.io/icons).
- All third-party parts and their licenses: [THIRD_PARTY_NOTICES.md](app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md).

Copyright (C) 2026 the Classy contributors.

Classy is free software: you can redistribute it and/or modify it under the terms of the [GNU General Public License](LICENSE) as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. It is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.

Not affiliated with Apple or Innioasis. iPod and Cover Flow are trademarks of Apple Inc.

## Contributors

<!-- ALL-CONTRIBUTORS-LIST:START - Do not remove or modify this section -->
<!-- prettier-ignore-start -->
<!-- markdownlint-disable -->
<table>
  <tbody>
    <tr>
      <td align="center" valign="top" width="14.28%"><a href="https://potoniec.eu/"><img src="https://avatars.githubusercontent.com/u/32539363?v=4?s=100" width="100px;" alt="Jonasz Potoniec"/><br /><sub><b>Jonasz Potoniec</b></sub></a></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/ferrolho"><img src="https://avatars.githubusercontent.com/u/4166093?v=4?s=100" width="100px;" alt="Henrique Ferrolho"/><br /><sub><b>Henrique Ferrolho</b></sub></a></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/FabianZettl"><img src="https://avatars.githubusercontent.com/u/95052821?v=4?s=100" width="100px;" alt="Fabian Zettl"/><br /><sub><b>Fabian Zettl</b></sub></a></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/andsuor"><img src="https://avatars.githubusercontent.com/u/17765585?v=4?s=100" width="100px;" alt="andsuor"/><br /><sub><b>andsuor</b></sub></a></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/gvrubio"><img src="https://avatars.githubusercontent.com/u/82053814?v=4?s=100" width="100px;" alt="G. V. Rubio"/><br /><sub><b>G. V. Rubio</b></sub></a></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/christ123456327"><img src="https://avatars.githubusercontent.com/u/282882870?v=4?s=100" width="100px;" alt="christ123456327"/><br /><sub><b>christ123456327</b></sub></a></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/thomy2065"><img src="https://avatars.githubusercontent.com/u/79158081?v=4?s=100" width="100px;" alt="thomy2065"/><br /><sub><b>thomy2065</b></sub></a></td>
    </tr>
  </tbody>
</table>

<!-- markdownlint-restore -->
<!-- prettier-ignore-end -->
<!-- ALL-CONTRIBUTORS-LIST:END -->

This project follows the [all-contributors](https://github.com/all-contributors/all-contributors) specification. Contributions of any kind welcome!
