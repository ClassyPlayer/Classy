# Release posts (Reddit and Discord)

Write the posts after the release notes are final. Use the same facts, the same humanizer rules (SKILL.md), and the
promo picture. Keep them shorter than the notes: the main theme, 3 to 5 bullets, how to get it, the link.

## Reddit

A title and a Markdown body. Attach the promo PNG to the post, then paste the body in the Markdown editor (not the
rich text editor, which shows the `**` and `-` as text).

Title: `Classy <beta|stable> <date>: <headline without the period>`

```markdown
<One sentence: the main theme and who gets it.>

- <Bullet>
- <Bullet>
- <Bullet>

Also new on Y1 and Y2: <chip>, <chip>, <chip>.

<How to get it: Settings > About > Update Channel > Beta, or the ROM to flash and its risk.>

Release notes and downloads: https://github.com/ClassyPlayer/Classy/releases/tag/<TAG>
```

## Discord

The same body in Discord Markdown, with the PNG attached. Put the link in `<>`: Discord then shows no link preview
under the picture. Start with the title in bold.

```markdown
**Classy <beta|stable> <date>: <headline without the period>**
<One sentence.>
- <Bullet>
- <Bullet>
Also new on Y1 and Y2: <chip>, <chip>.
<How to get it.>
<https://github.com/ClassyPlayer/Classy/releases/tag/<TAG>>
```

## Example: beta 20261129

Title: `Classy beta 20261129: Better support for the Y1`

```markdown
This beta gives the Y1 a smoother click wheel and fixes the UI alignment.

- Smoother wheel: the app reads all 8 touch pads (16 positions a turn)
- List text sits on the centre line of its row
- List Glide now works on the Y1
- Clean USB connection, and the Classy boot logo

Also new on Y1 and Y2: sleep timer, M4A genres, cleaner Settings.

To get it, choose Settings > About > Update Channel > Beta. The smooth wheel also needs the firmware of this release: flash `rom_y1_type_a.zip` or `rom_y1_type_b.zip` with Innioasis Updater CE. A full flash erases the internal storage, so first copy your files to a computer.

Release notes and downloads: https://github.com/ClassyPlayer/Classy/releases/tag/20261129-beta
```
