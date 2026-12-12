#!/usr/bin/env python3
"""The versions of the site: one directory per minor release under versions/.

  versions.py cut X.Y.Z [--date YYYY-MM-DD] [--from REF] [--docs]
                         record the release X.Y.Z. For a new minor, copy content/ (next) to versions/vX.Y/content and
                         make it the latest. For a patch of a minor that is there, change only its label and date, and
                         copy the pages again when --docs is given. --from takes them from a git ref (a tag).
  versions.py config     write the generated blocks of hugo.yaml from versions/versions.json
  versions.py check      fail when those blocks or the directories do not fit versions/versions.json
  versions.py labels     take the newest patch of every version, and its date, from the git tags vX.Y.Z. The deploy runs
                         it, so a patch release needs no commit for the site. Fails when the newest release is of a
                         minor that has no docs yet: run `cut` then

content/ is next, the pages of the coming release: `hugo server` shows them at /next/, the built site never has them.
So the site always describes a released version, also when it is deployed from main between two releases. The newest
version is at the root of the site, the older ones are under /vX.Y/, without their home page. To correct a released
page, edit it in versions/vX.Y/content, and in content/ where next says the same.

content/releases and content/versions.md are about all versions; they are not copied and always taken from content/.

The same file in every repository that has such a site; see README.md beside it.
"""
import argparse
import datetime
import io
import json
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
from pathlib import Path

SITE = Path(__file__).resolve().parent.parent
CONFIG = SITE / "hugo.yaml"
PRODUCTION = SITE / "config" / "production" / "hugo.yaml"
VERSIONS = SITE / "versions"
DATA = VERSIONS / "versions.json"
RELEASE = re.compile(r"v?(\d+)\.(\d+)\.(\d+)")
# {{< screenshot src="<module>/<rest>" >}}: goldens of an app, kept in <repository>/<module>/screenshots/<rest>.
# Other pictures lie beside the page that shows them and are copied with it.
SCREENSHOT = re.compile(r'\{\{<\s*screenshot\b[^>]*?\bsrc="([^"/]+)/([^"]+)"')
# shot: <module>/<rest> in front matter: the same, without "-light.png" and "-dark.png".
SHOT = re.compile(r'^[ \t-]*shot:\s*["\']?([^\s"\'/]+)/([^\s"\']+)', re.M)
COMMON = ("releases", "versions.md")

PRODUCTION_TEXT = """\
# The built site: next (content/, the pages of the coming release) is not part of it. Written by shared/versions.py.
cascade:
  - build: { render: never, list: never }
    target: { sites: { matrix: { versions: [next] } } }
"""


def fail(message):
    sys.exit(f"versions.py: {message}")


def key(name):
    return tuple(int(part) for part in name.removeprefix("v").split("."))


def load():
    if not DATA.exists():
        return []
    return sorted(json.loads(DATA.read_text()), key=lambda v: key(v["name"]), reverse=True)


def save(versions):
    DATA.write_text("[\n" + ",\n".join("  " + json.dumps(v) for v in versions) + "\n]\n")


def blocks(versions):
    names = [v["name"] for v in versions]
    if not names:
        fail("versions/versions.json lists no version; run `versions.py cut X.Y.Z` first")
    latest, older = names[0], names[1:]
    top = [f"defaultContentVersion: {latest} # the latest release, at the root of the site", "versions:"]
    top += [f"  {name}: {{ weight: {i} }}" for i, name in enumerate(names, start=1)]
    top += ["  next: { weight: 1000 }"]  # last: Hugo writes robots.txt for the first version only

    def mount(source, name, target="content", files=""):
        return f"    - {{ source: {source}, target: {target}{files}, sites: {{ matrix: {{ versions: [{name}] }} }} }}"

    hidden = ', files: ["! releases/**", "! versions.md"]'
    mounts = [mount("content", "next", files=hidden), mount(f"versions/{latest}/content", latest)]
    mounts += [mount(f"content/{name}", latest, f"content/{name}") for name in COMMON if (SITE / "content" / name).exists()]
    for name in older:
        mounts += [mount(f"versions/{name}/content", name, files=', files: ["! _index.md"]'), mount("shared/version-home", name)]
    return {"versions": top, "version-mounts": mounts}


def render(text, versions):
    for name, lines in blocks(versions).items():
        pattern = re.compile(rf"^( *)# {name}:begin[^\n]*\n.*?^ *# {name}:end$", re.M | re.S)
        if not pattern.search(text):
            fail(f"hugo.yaml has no `# {name}:begin` … `# {name}:end` block")
        text = pattern.sub(
            lambda m: f"{m[1]}# {name}:begin (written by shared/versions.py, do not edit)\n" + "\n".join(lines) + f"\n{m[1]}# {name}:end", text
        )
    return text


def write_config(versions):
    CONFIG.write_text(render(CONFIG.read_text(), versions))
    PRODUCTION.parent.mkdir(parents=True, exist_ok=True)
    PRODUCTION.write_text(PRODUCTION_TEXT)


def snapshot(source, target):
    """Copy the pages and the goldens they show. source is a site/ directory, with the repository around it."""
    if target.exists():
        shutil.rmtree(target)
    content = source / "content"
    shutil.copytree(content, target / "content", ignore=lambda folder, names: COMMON if Path(folder) == content else [])
    for page in (target / "content").rglob("*.md"):
        text = page.read_text()
        wanted = SCREENSHOT.findall(text)
        wanted += [(module, f"{rest}-{theme}.png") for module, rest in SHOT.findall(text) for theme in ("light", "dark")]
        for module, rest in wanted:
            picture = source.parent / module / "screenshots" / rest
            if not picture.exists():
                fail(f"{page.relative_to(target)}: no picture {module}/screenshots/{rest}")
            copy = target / "screenshots" / module / rest
            copy.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(picture, copy)


def cut(args):
    match = RELEASE.fullmatch(args.release)
    if not match:
        fail(f"{args.release!r} is not X.Y.Z")
    patch = ".".join(match.groups())
    name = f"v{match[1]}.{match[2]}"
    versions = load()
    entry = next((v for v in versions if v["name"] == name), None)
    if entry and key(entry["patch"]) > key(patch):
        fail(f"{name} already documents {entry['patch']}")
    target = VERSIONS / name
    copied = entry is None or args.docs
    if copied and args.ref:
        repository = subprocess.run(["git", "-C", SITE, "rev-parse", "--show-toplevel"], check=True, capture_output=True, text=True).stdout.strip()
        archive = subprocess.run(["git", "-C", repository, "archive", args.ref], check=True, capture_output=True).stdout
        with tempfile.TemporaryDirectory() as work:
            with tarfile.open(fileobj=io.BytesIO(archive)) as tar:
                tar.extractall(work, filter="data")
            snapshot(Path(work) / SITE.relative_to(repository), target)
    elif copied:
        snapshot(SITE, target)
    record = {"name": name, "patch": patch, "date": args.date}
    versions = [v for v in versions if v["name"] != name] + [record]
    versions.sort(key=lambda v: key(v["name"]), reverse=True)
    save(versions)
    write_config(versions)
    print(f"{name} documents {patch}" + (f", pages copied from {args.ref or 'content/'}" if copied else "; its pages are unchanged (--docs copies them again)"))


def check():
    versions = load()
    if CONFIG.read_text() != render(CONFIG.read_text(), versions) or not PRODUCTION.exists() or PRODUCTION.read_text() != PRODUCTION_TEXT:
        fail("hugo.yaml or config/production/hugo.yaml is stale: run `shared/versions.py config`")
    listed = {v["name"] for v in versions}
    present = {p.name for p in VERSIONS.iterdir() if p.is_dir()}
    if listed != present:
        fail(f"versions/ and versions.json differ: {', '.join(sorted(listed ^ present))}")
    for v in versions:
        if not RELEASE.fullmatch(v["patch"]) or not v["patch"].startswith(v["name"].removeprefix("v") + "."):
            fail(f"versions.json: {v['patch']} is no release of {v['name']}")
        datetime.date.fromisoformat(v["date"])


def labels():
    versions = load()
    command = ["git", "-C", SITE, "for-each-ref", "--format=%(refname:strip=2) %(creatordate:short)", "refs/tags/v*"]
    tags = [line.split() for line in subprocess.run(command, check=True, capture_output=True, text=True).stdout.splitlines()]
    tags = sorted(((key(tag), date) for tag, date in tags if RELEASE.fullmatch(tag)), reverse=True)  # no v1.0.0-rc.1
    if not tags:
        fail("no tag vX.Y.Z here; a shallow clone has none (checkout with fetch-depth: 0)")
    if tags[0][0][:2] > key(versions[0]["name"]):
        fail("the docs do not know v{}.{}.{}: run `site/shared/versions.py cut` for it and commit".format(*tags[0][0]))
    for version in versions:
        newest = next((tag for tag in tags if tag[0][:2] == key(version["name"])), None)
        if newest and newest[0] > key(version["patch"]):
            version["patch"], version["date"] = ".".join(map(str, newest[0])), newest[1]
    save(versions)
    print(", ".join(f"{v['name']}: {v['patch']}" for v in versions))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    c = commands.add_parser("cut")
    c.add_argument("release")
    c.add_argument("--date", default=datetime.date.today().isoformat())
    c.add_argument("--from", dest="ref")
    c.add_argument("--docs", action="store_true")
    commands.add_parser("config")
    commands.add_parser("check")
    commands.add_parser("labels")
    args = parser.parse_args()
    if args.command == "cut":
        cut(args)
    elif args.command == "config":
        write_config(load())
    elif args.command == "check":
        check()
    else:
        labels()


if __name__ == "__main__":
    main()
