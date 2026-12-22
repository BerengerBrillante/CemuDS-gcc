# SPDX-License-Identifier: MPL-2.0
"""CemuDS-gcc: makes the app's translations (assets/translations/<language>/cemu.po).

Cemu's own catalogs (bin/resources/<language>/cemu.mo) first, then cemuds.tsv on top: one text
per line: English, then the languages of OURS in that order; left empty where Cemu's own text is
used. Run it from anywhere before building the APK; it ends with an error if a text of the app is
missing in one of these languages. The other languages only have Cemu's texts.
"""
import csv
import gettext
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
ASSETS = HERE.parent / "app/src/main/assets/translations"
KOTLIN = HERE.parent / "app/src/main/java"
LITERAL = r'"((?:[^"\\]|\\.)*)"'
OURS = ("fr", "es", "it", "de", "zh", "ru", "fi")


def unescape(text):
    return text.replace('\\"', '"').replace("\\n", "\n")


def escape(text):
    return text.replace('"', '\\"').replace("\n", "\\n")


def app_texts():
    texts = set()
    for path in KOTLIN.rglob("*.kt"):
        source = path.read_text(encoding="utf-8")
        for call in re.finditer(r"\b(?:tr|trNoop)\(\s*", source):
            literal = re.match(LITERAL + r"((?:\s*\+\s*" + LITERAL + ")*)", source[call.end():])
            if literal:
                texts.add(unescape(literal.group(1) + "".join(re.findall(LITERAL, literal.group(2)))))
        # Its messages are translated where they are shown.
        if path.name == "DataStorageSettingsViewModel.kt":
            texts |= {unescape(t) for t in re.findall(LITERAL, source) if " " in t}
    texts.discard("")
    return texts


def main():
    ours = {language: {} for language in OURS}
    with open(HERE / "cemuds.tsv", encoding="utf-8", newline="") as file:
        for row in csv.reader(file, delimiter="\t", quoting=csv.QUOTE_NONE):
            for language, text in zip(OURS, row[1:], strict=True):
                if text:
                    ours[language][unescape(row[0])] = unescape(text)

    texts = app_texts()
    missing = []
    catalogs = {path.parent.name: path for path in (ROOT / "bin/resources").glob("*/cemu.mo")}
    for language in sorted(catalogs.keys() | set(OURS)):
        entries = {}
        if language in catalogs:  # Cemu has no Finnish
            with open(catalogs[language], "rb") as file:
                entries = {k: v for k, v in gettext.GNUTranslations(file)._catalog.items()
                           if isinstance(k, str) and k and v and "\x04" not in k}
        entries.update(ours.get(language, {}))
        for key, value in entries.items():
            # Texts with {0} go through MessageFormat, where a straight apostrophe is a quote.
            if re.search(r"\{\d\}", key):
                entries[key] = value.replace("'", "\u2019")
        if language in OURS:
            missing += [f"{language}: {text!r}" for text in sorted(texts - entries.keys())]
            for key in texts & entries.keys():
                if sorted(re.findall(r"\{\d\}", key)) != sorted(re.findall(r"\{\d\}", entries[key])):
                    missing.append(f"{language}: placeholders differ in {key!r}")
        output = ASSETS / language / "cemu.po"
        output.parent.mkdir(parents=True, exist_ok=True)
        lines = ['msgid ""\nmsgstr ""\n"Content-Type: text/plain; charset=UTF-8\\n"\n'
                 f'"Language: {language}\\n"\n']
        lines += [f'msgid "{escape(k)}"\nmsgstr "{escape(v)}"\n' for k, v in sorted(entries.items())]
        output.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    if missing:
        sys.exit("Missing translations:\n" + "\n".join(missing))
    print(f"{len(texts)} texts, all in {', '.join(OURS)}")


if __name__ == "__main__":
    main()
