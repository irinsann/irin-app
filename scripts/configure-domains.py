#!/usr/bin/env python3
"""Replace reserved example hostnames in a fresh checkout, never production resources."""
import argparse
import pathlib
import re
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("app", help="Private application hostname")
parser.add_argument("assets", help="Public image hostname")
parser.add_argument("share", help="Public file-share hostname")
parser.add_argument("--legacy-media", default="media.example.invalid")
parser.add_argument("--legacy-share", default="share.example.invalid")
a = parser.parse_args()
hosts = [a.app, a.assets, a.share, a.legacy_media, a.legacy_share]
for host in hosts:
    if not re.fullmatch(r"(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?", host):
        parser.error("Use bare, lowercase fully-qualified DNS hostnames")
if len(set(hosts[:3])) != 3 or any(h.endswith(".invalid") for h in hosts[:3]):
    parser.error("Choose three distinct real DNS hostnames")
mapping = dict(zip(("app.example.invalid", "assets.example.invalid", "s.example.invalid", "media.example.invalid", "share.example.invalid"), hosts))
pattern = re.compile("|".join(map(re.escape, mapping)))
root = pathlib.Path(__file__).resolve().parents[1]
changed = []
paths = [p for base in ("src", "public") for p in (root / base).rglob("*") if p.is_file() and p.suffix in (".js", ".mjs", ".html", ".css", ".json", ".webmanifest")]
paths += [root / "docs" / "worker-metadata.example.json"]
for path in paths:
    before = path.read_text(encoding="utf-8")
    after = pattern.sub(lambda m: mapping[m.group()], before)
    if after != before:
        path.write_text(after, encoding="utf-8")
        changed.append(str(path.relative_to(root)))
if not changed:
    parser.error("No placeholders found; use a fresh checkout for a new hostname set")
print(f"Updated {len(changed)} files. Review changes before deploying.")
