"""Apply the English UI to a temporary build copy of the Android app."""

import json
import re
import shutil
from pathlib import Path

ENGLISH = Path(__file__).resolve().parent / "english"
HANGUL = re.compile(r"[가-힣]")
# Translate a complete display string, including leading or trailing spaces in
# concatenated labels. Java dialog bodies also have literal backslash-n breaks.
BOUNDARIES = re.compile(r"""(\\n|["'<>\n])""")


def apply_english(app_dir: Path) -> None:
    strings = json.loads((ENGLISH / "strings.json").read_text(encoding="utf-8"))
    for path in app_dir.rglob("*"):
        if path.suffix not in {".java", ".xml", ".html", ".js"}:
            continue
        original = path.read_text(encoding="utf-8")
        text = original.replace('<html lang="ko">', '<html lang="en">')
        text = text.replace("앱 버전: ", "App version ")
        parts = BOUNDARIES.split(text)
        for index, part in enumerate(parts):
            if HANGUL.search(part):
                if part not in strings:
                    raise ValueError(f"Missing English translation in {path.name}: {part!r}")
                parts[index] = strings[part]
        translated = "".join(parts)
        if translated != original:
            path.write_text(translated, encoding="utf-8")

    # Fixed gauge titles and the theme picker's example readings are rasterized.
    for folder in ("theme-backgrounds", "theme-previews"):
        for target in (app_dir / "assets" / folder).glob("*.png"):
            shutil.copyfile(ENGLISH / folder / target.name, target)
