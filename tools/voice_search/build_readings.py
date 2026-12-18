#!/usr/bin/env python3
"""
Makes the dictionaries of Settings > Voice Search > Name Readings: how names with Chinese characters are said.

    build_readings.py <folder of the sources> <output folder>

The sources (the script does not download them):
    enamdict.gz       http://ftp.edrdg.org/pub/Nihongo/enamdict.gz                 EDRDG, CC BY-SA 4.0
    edict2.gz         http://ftp.edrdg.org/pub/Nihongo/edict2.gz                   EDRDG, CC BY-SA 4.0
    kanjidic2.xml.gz  http://www.edrdg.org/kanjidic/kanjidic2.xml.gz               EDRDG, CC BY-SA 4.0
    pinyin.txt        https://github.com/mozillazg/pinyin-data (pinyin.txt)        MIT
    phrase.txt        https://github.com/mozillazg/phrase-pinyin-data (pinyin.txt) MIT

The output is text in UTF-8, one entry on a line, sorted by its bytes (VoiceDictionary.kt searches it by halves):
    ja.tsv   characters <tab> readings as a word <tab> as a family name <tab> as a given name <tab> as a full name
    zh.tsv   characters <tab> readings (pinyin with no tones; a space between the syllables of a phrase)
The readings have a comma between them, the most usual first. Empty columns at the end are left out. A full name has a
space between the family name and the given name when they are known.
"""
import collections
import gzip
import re
import sys
import unicodedata
import xml.etree.ElementTree as ET
from pathlib import Path

IDEOGRAPH = re.compile("[㐀-䶿一-鿿豈-﫿々]")
KANA_ONLY = re.compile("[ぁ-ゖー]+$")
MAX_READINGS = 3
MAX_KEY = 8


def hiragana(text):
    return "".join(chr(ord(c) - 0x60) if "ァ" <= c <= "ヶ" else c for c in text).replace("・", "")


def lines(path, encoding):
    with gzip.open(path, "rt", encoding=encoding, errors="replace") as f:
        yield from f


# ---- Japanese words (edict2)

# The first kana of the endings of each verb class: 落とす is also 落とし and 落とさ, 読む is also 読ん
GODAN = {"う": "わいうえおっ", "く": "かきくけこい", "ぐ": "がぎぐげごい", "す": "さしすせそ", "つ": "たちつてとっ",
         "ぬ": "なにぬねのん", "ぶ": "ばびぶべぼん", "む": "まみむめもん", "る": "らりるれろっ"}


def forms(word, reading, tags):
    """The word and the starts of its other forms. The longest match then reads the rest as kana."""
    yield word, reading
    last = word[-1]
    if last != reading[-1] or len(word) < 2:
        return
    if re.search(r"\bv5", tags) and last in GODAN:
        for kana in GODAN[last]:
            yield word[:-1] + kana, reading[:-1] + kana
    elif re.search(r"\bv1\b", tags) and last == "る" or "adj-i" in tags and last == "い":
        # 見る: 見た. 高い: 高く. Only before kana, see VoiceDictionary: "見" alone is another entry
        for kana in "たてなまよられろ" if last == "る" else "くかけさ":
            yield word[:-1] + kana, reading[:-1] + kana


def words(path, alone):
    found = collections.defaultdict(dict)
    for line in lines(path, "euc_jp"):
        m = re.match(r"(\S+) \[([^\]]+)\] /(.*)", line)
        if not m:
            continue
        heads, readings, text = m.groups()
        common = "(P)" in text
        rare = re.search(r"\((arch|obs|rare)\)", text) is not None
        # 人 alone is "hito", not the "jin" and "nin" of its compounds
        part = re.match(r"\((n-)?(suf|pref|ctr)", text) is not None
        for number, r in enumerate(readings.split(";")):
            if re.search(r"\((ok|ik|sk|rk)\)", r):
                continue
            only = re.search(r"\(([^()]*[^\x00-\x7f][^()]*)\)", r)
            kana = hiragana(re.sub(r"\(.*", "", r))
            if not KANA_ONLY.match(kana):
                continue
            for h in heads.split(";"):
                head = re.sub(r"\(.*", "", h)
                if not IDEOGRAPH.search(head) or re.search(r"\((iK|sK|oK)\)", h) or len(head) > MAX_KEY:
                    continue
                if only and head not in re.split("[;,]", only.group(1)):
                    continue
                rank = (0 if common and "(P)" in h + r or common and ";" not in heads + readings else 1 if common else 3 if rare else 2, number)
                for i, (form, said) in enumerate(forms(head, kana, text[:200])):
                    key = (rank[0], part, i > 0, len(form) == 1 and said not in alone.get(form, ()), rank[1])
                    if form not in found or said not in found[form] or key < found[form][said]:
                        found[form][said] = key
    result = {}
    for w, r in found.items():
        best = sorted(r, key=r.get)
        # A rare word gives no second reading to a usual one
        result[w] = [x for x in best if r[x][0] <= max(1, r[best[0]][0])][:MAX_READINGS]
    return result


def kanji(path):
    """
    One character: its first Chinese reading, for compounds that are in no dictionary, and the start of its first kun
    reading. And the kun readings that need no kana after the character: alone, 街 is "machi", not "gai".
    """
    result, alone = {}, {}
    for c in ET.fromstring(gzip.open(path).read()).iter("character"):
        on = [hiragana(r.text) for r in c.iter("reading") if r.get("r_type") == "ja_on"]
        kun = [hiragana(r.text.split(".")[0].strip("-")) for r in c.iter("reading") if r.get("r_type") == "ja_kun"]
        alone[c.find("literal").text] = {hiragana(r.text) for r in c.iter("reading") if r.get("r_type") == "ja_kun"}
        both = on[:1] + kun[:1]
        if both:
            result[c.find("literal").text] = both
    return result, alone


# ---- Japanese names (enamdict)

def names(path):
    family, given, full = (collections.defaultdict(list) for _ in range(3))
    # A reading that is also a place or another kind of name is more usual: 米津 "yonezu" is (p,s), "kometsu" only (s)
    kinds = collections.Counter()
    for line in lines(path, "euc_jp"):
        m = re.match(r"(\S+) \[([^\]]+)\] /\(([a-z,\-]+)\)", line)
        if not m:
            continue
        text, reading, tags = m.group(1), hiragana(m.group(2)), set(m.group(3).split(","))
        if not IDEOGRAPH.search(text) or not KANA_ONLY.match(reading) or len(text) > MAX_KEY:
            continue
        kinds[text, reading] += len(tags)
        for tag, to in (("s", family), ("f", given), ("m", given), ("g", given), ("u", given), ("h", full), ("group", full)):
            if tag in tags and reading not in to[text]:
                to[text].append(reading)
    # People whose full name is known tell which reading of a family name and of a given name is usual
    used_family, used_given = collections.Counter(), collections.Counter()
    parts = {}
    for text, readings in full.items():
        for reading in readings:
            for i in range(1, len(text)):
                a, b = text[:i], text[i:]
                for r in family.get(a, ()):
                    rest = reading[len(r):]
                    if reading.startswith(r) and (rest in given.get(b, ()) or rest == hiragana(b)):
                        used_family[a, r] += 1
                        used_given[b, rest] += 1
                        parts[text, reading] = (a, r, b, rest)
    for table, used in ((family, used_family), (given, used_given)):
        usual = usual_parts(table, used)
        for text, readings in table.items():
            readings.sort(key=lambda r: (-used[text, r], kinds[text, r] < 2, -usual(text, r)))
            del readings[MAX_READINGS:]
    # A full name that its two parts already give is left out
    for text in list(full):
        first = full[text][0]
        p = parts.get((text, first))
        if p and family[p[0]][0] == p[1] and (given.get(p[2], [hiragana(p[2])])[0] == p[3]):
            del full[text]
        else:
            # 久石譲: "jou" is in no list for 譲, but the rest of the name after "hisaishi" is the given name
            split = p[1] + " " + p[3] if p else next(
                (r + " " + first[len(r):] for i in (2, 3, 1) for r in family.get(text[:i], ()) if len(text) > i and first.startswith(r) and first != r), first)
            full[text] = [split]
    return family, given, full


def usual_parts(table, used):
    """
    For a name that no known person has: how usual the sounds at its start and its end are for its first and its last
    character in the other names (米津: 米 is "yone" in 米田, 米山 and 米沢, so "yonezu" comes before "komezu").
    """
    start, end = collections.Counter(), collections.Counter()
    for text, readings in table.items():
        if len(text) == 2:
            for r in readings:
                weight = 1 + 5 * used[text, r]
                start[text[0], r[:2]] += weight
                end[text[-1], r[-1]] += weight
    return lambda text, r: start[text[0], r[:2]] * end[text[-1], r[-1]]


def japanese(source):
    single, alone = kanji(source / "kanjidic2.xml.gz")
    word = words(source / "edict2.gz", alone)
    family, given, full = names(source / "enamdict.gz")
    for c, readings in single.items():
        have = word.setdefault(c, [])
        have += [r for r in readings if r not in have]
    drop_regular(word)
    table = []
    for key in set(word) | set(family) | set(given) | set(full):
        columns = [",".join(t.get(key, ())) for t in (word, family, given, full)]
        table.append("\t".join([key] + columns).rstrip("\t"))
    return table


def drop_regular(word):
    """Leaves out the words that the shorter ones already give (the longest match of VoiceDictionary, its first reading)."""
    for key in sorted(word, key=len):
        if len(key) < 2 or len(word[key]) > 1:
            continue
        said, i = "", 0
        while i < len(key):
            for end in range(len(key) if i else len(key) - 1, i, -1):
                if key[i:end] in word:
                    said += word[key[i:end]][0]
                    i = end
                    break
            else:
                said += key[i]
                i += 1
        if said == word[key][0]:
            del word[key]


# ---- Chinese

def plain(pinyin):
    text = unicodedata.normalize("NFD", pinyin.strip().lower())
    text = "".join(c for c in text if c == "̈" or not unicodedata.combining(c))
    return unicodedata.normalize("NFC", text).replace("ü", "v").replace("ê", "e")


def chinese(source):
    single = {}
    for line in (source / "pinyin.txt").read_text("utf-8").splitlines():
        m = re.match(r"U\+([0-9A-F]+): (\S+)", line)
        if m and IDEOGRAPH.match(chr(int(m.group(1), 16))) and int(m.group(1), 16) < 0x10000:
            single[chr(int(m.group(1), 16))] = list(dict.fromkeys(plain(p) for p in m.group(2).split(",")))[:2]
    table = {c: ",".join(p) for c, p in single.items()}
    for line in (source / "phrase.txt").read_text("utf-8").splitlines():
        if line.startswith("#") or ":" not in line:
            continue
        text, said = line.split(":", 1)
        syllables = [plain(p) for p in said.split("#")[0].split()]
        if len(text) != len(syllables) or len(text) > MAX_KEY or not all(IDEOGRAPH.match(c) for c in text):
            continue
        # Only the phrases that change the usual reading of a character
        if any(single.get(c, [""])[0] != p for c, p in zip(text, syllables)):
            table[text] = " ".join(syllables)
    return [f"{k}\t{v}" for k, v in table.items()]


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    source, out = Path(sys.argv[1]), Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    for name, table in (("ja.tsv", japanese(source)), ("zh.tsv", chinese(source))):
        data = b"".join(sorted(line.encode("utf-8") + b"\n" for line in table))
        (out / name).write_bytes(data)
        print(f"{name}: {len(table)} entries, {len(data)} bytes, gz {len(gzip.compress(data))}")


if __name__ == "__main__":
    main()
