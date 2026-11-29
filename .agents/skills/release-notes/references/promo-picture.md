# Release promo picture

A 1920x1080 PNG for the release notes, Reddit and Discord. Left: the Classy wordmark, a pill with the channel and
tag, a headline, a subtitle, bullets, chips and a footer. Right: a drawing of the player with a real Classy
screenshot on its screen.

## Contents

- Content rules
- JSON fields
- Screenshot
- Render and check
- Upload and put in the release notes

## Content rules

- Headline: the main theme of the release, one line, ends with a period. Put the important word in `*stars*` (accent
  colour). Example: `Better support for the *Y1*.`
- Subtitle: one line that tells what the theme brings.
- Bullets: 3 to 5 short user-visible changes of the main theme. No final period.
- Chips: short names of other new features. Do not show small menu moves or label changes.
- Footer: 1 or 2 lines. Line 1: what the user must do to get the main change (for example the ROM to flash), with
  file names in `**bold**`. Line 2: the risk of that step, then `github.com/ClassyPlayer/Classy/releases`.
- Every text stays on one line. When the check says that a text is too long, make the text shorter. Do not wrap it
  and do not make the font smaller.
- Facts come from the release notes. Do not add numbers or claims that the notes do not have.

## JSON fields

Copy `assets/promo/example.json` (the beta 20261129 picture) to a work folder and change it.

| Field | Value |
| :--- | :--- |
| `pill` | `BETA <date>` for a beta, `<date>` for a stable release. Optional. |
| `headline` | Text, `*word*` for the accent colour. |
| `subtitle` | Text. Optional. |
| `bullets` | 3 to 5 texts. |
| `chipsLabel` | Label above the chips. Default `Also new on Y1 and Y2`. |
| `chips` | Texts. Optional. |
| `footer` | 1 or 2 texts, `**word**` for bold. |
| `device` | `y1-black`, `y1-silver`, `y2-black` or `y2-silver`. Use the player of the main theme. |
| `screen` | Path of a 480x360 PNG, relative to the JSON file. |
| `accent` | Optional CSS colour for the pill, the accent word and the bullet dots. Default `#5ab0f1`. |

## Screenshot

Use a real 480x360 screenshot of Classy that shows the main theme, in the Classic Light theme. On a player:
`adb shell screencap -p /data/local/tmp/s.png`, then `adb pull /data/local/tmp/s.png` (see AGENTS.md). The
screenshots in `site/media/*-l.png` are also 480x360 Classic Light. Do not use product photos or pictures from
other sites: the device is a drawing in `assets/promo/promo.html`.

## Render and check

```bash
python3 .agents/skills/release-notes/scripts/render_promo.py <work>/promo.json <work>/promo.png
```

`--device y2-black` (or another device) overrides the JSON. The script needs Python 3, Google Chrome or Chromium
(set `CHROME=/path/to/chrome` if it does not find it) and the Internet for the fonts (Google Fonts: EB Garamond and
Inter). It renders until two renders are the same (at most three), because headless Chrome can leave an area unpainted
in one render; a good render is the same each time.

- Exit 0: PNG written and the layout check is OK.
- Exit 2: PNG written, but a text is too long or the left column is too tall. Fix the JSON from the message and render
  again.
- Exit 1: no PNG. Read the message.

Then look at the PNG. Check that no text overlaps, the device is fully visible, and the screenshot fills the screen.

Without the script, the same page renders with Chrome directly, after you put the JSON between the
`/*PROMO_DATA*/` and `/*END_PROMO_DATA*/` markers of a copy of `promo.html` (with an absolute `file://` URL in `screen`):

```bash
# macOS
"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu --hide-scrollbars \
  --force-device-scale-factor=1 --window-size=1920,1080 --virtual-time-budget=6000 \
  --screenshot="$PWD/promo.png" "file://$PWD/promo.html"
# Linux: the same flags with google-chrome or chromium
```

## Upload and put in the release notes

Upload the PNG as a GitHub user attachment. Do not commit it and do not add it as a release asset. Do not print the
token.

```bash
curl -s -X POST "https://uploads.github.com/user-attachments/assets?name=promo-<TAG>.png&content_type=image/png&repository_id=$(gh api repos/ClassyPlayer/Classy --jq .id)" \
  -H "Authorization: Bearer $(gh auth token)" -H "Content-Type: image/png" \
  --data-binary @<work>/promo.png | python3 -c 'import json,sys; print(json.load(sys.stdin)["url"])'
```

The result is `https://github.com/user-attachments/assets/<uuid>`. An anonymous fetch of it gives 404; the release
page shows it to all. In the release body, put it after the beta line (or first, for a stable release), with the
headline as the alt text:

```markdown
![Better support for the Y1](https://github.com/user-attachments/assets/<uuid>)
```
