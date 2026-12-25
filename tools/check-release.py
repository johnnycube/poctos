#!/usr/bin/env python3
"""Checks the commit that is to become a release, before its tag is made (docs/RELEASING.md, "Release steps").

  check-release.py v1.0.0

It reads the commit HEAD, not the working tree, since that is what the tag will name:

- the tag looks like v1.2.3 and does not exist yet,
- docs/releases/<tag>.md holds the release notes,
- versionName in app-android/build.gradle.kts is the tag's version,
- versionCode is higher than in every release tag of this clone: Android installs no lower one over a higher one,
- fastlane/metadata/android/en-US/changelogs/<versionCode>.txt holds what the stores show of the release:
  written, at most 500 characters, and no longer the placeholder,
- the listing beside it fits Google Play, which allows the least: a title of at most 30 characters, a short text of 80, a full
  text of 4000, and a feature graphic of 1024 x 500 pixels,
- F-Droid's build server deletes no line of a tracked build.gradle(.kts) outside a signingConfigs block. It deletes the lines
  that look like signing before it builds (remove_signing_keys of fdroidserver), whatever else they do,
- gradle/libs.versions.toml names a release of talos-kmp, as 1.2.3, which the build takes from Maven Central,
- gradle.properties does not set taloskmp.local, which takes talos-kmp from a checkout. The build itself refuses releaseApk
  and playBundle with it, from wherever it comes.

Exit code: 0 everything fits, 1 something does not. Python 3 and git are enough.
"""
import re
import struct
import subprocess
import sys
from pathlib import Path

TAG = re.compile(r"v(\d+)\.(\d+)\.(\d+)")
BUILD_FILE = "app-android/build.gradle.kts"
CATALOG = "gradle/libs.versions.toml"
# The key as a properties file reads it: '=', ':' or blanks after it, or nothing at all.
LOCAL = re.compile(r"^[ \t\f]*taloskmp\.local(?:[ \t\f=:]|$)", re.MULTILINE)
LISTING = "fastlane/metadata/android/en-US"
CHANGELOGS = f"{LISTING}/changelogs"
# The characters each text of the listing may have.
TEXTS = {"title.txt": 30, "short_description.txt": 80, "full_description.txt": 4000}
FEATURE_GRAPHIC = f"{LISTING}/images/featureGraphic.png"
FEATURE_GRAPHIC_SIZE = (1024, 500)
# fdroidserver/common.py, remove_signing_keys: a signingConfigs block goes whole, and so does each line like these.
FDROID_BLOCK = re.compile(r"^[\t ]*signingConfigs[ \t]*{[ \t]*$")
FDROID_LINES = (
    re.compile(r"^[\t ]*signingConfig\s*[= ]\s*[^ ]*$"),
    re.compile(r".*android\.signingConfigs\.[^{]*$"),
    re.compile(r".*release\.signingConfig *= *"),
)
FDROID_COMMENT = re.compile(r"[ ]*//")
# fdroidserver also joins lines that end in a backslash first; the Kotlin DSL has no such lines, so they are not looked at.
BUILD_FILES = re.compile(r"(^|/)build\.gradle(\.kts)?$")


def git(repo, *arguments):
    """What git prints, or None when it fails."""
    done = subprocess.run(["git", "-C", str(repo), *arguments], capture_output=True, text=True, check=False)
    return done.stdout if done.returncode == 0 else None


def listing_problems(repo):
    """What of the listing in HEAD the stores would not take."""
    wrong = []
    for name, most in TEXTS.items():
        text = (git(repo, "show", f"HEAD:{LISTING}/{name}") or "").strip()
        if not text:
            wrong.append(f"{LISTING}/{name} is missing or empty in HEAD; the stores show it.")
        elif len(text) > most:
            wrong.append(f"{LISTING}/{name} has {len(text)} characters; the stores take {most}.")
    done = subprocess.run(["git", "-C", str(repo), "show", f"HEAD:{FEATURE_GRAPHIC}"], capture_output=True, check=False)
    # A PNG begins with its signature and the chunk IHDR, which begins with the width and the height.
    header = done.stdout[:24]
    if done.returncode != 0:
        wrong.append(f"{FEATURE_GRAPHIC} is missing in HEAD; Google Play asks for one.")
    elif len(header) < 24 or header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
        wrong.append(f"{FEATURE_GRAPHIC} is no PNG.")
    elif struct.unpack(">II", header[16:]) != FEATURE_GRAPHIC_SIZE:
        size, needed = (" x ".join(map(str, pair)) for pair in (struct.unpack(">II", header[16:]), FEATURE_GRAPHIC_SIZE))
        wrong.append(f"{FEATURE_GRAPHIC} is {size}, not {needed}.")
    return wrong


def version_code(build_file):
    found = re.findall(r"^\s*versionCode = (\d+)\s*$", build_file or "", re.MULTILINE)
    return int(found[0]) if len(found) == 1 else None


def fdroid_deletes(build_file):
    """The numbers of the lines outside the signingConfigs block that F-Droid's build server deletes."""
    deleted, opened = [], 0
    for number, line in enumerate(build_file.splitlines(keepends=True), 1):
        if FDROID_COMMENT.match(line):
            continue
        if opened > 0:
            opened += line.count("{") - line.count("}")
        elif FDROID_BLOCK.match(line):
            opened = 1
        elif any(pattern.match(line) for pattern in FDROID_LINES):
            deleted.append(number)
    return deleted


def problems(repo, tag):
    """(what is wrong, what was found) as two lists of sentences."""
    if not TAG.fullmatch(tag):
        return [f"A release tag looks like v1.2.3, not {tag!r}."], []
    wrong, found = [], []
    version = tag[1:]
    if git(repo, "rev-parse", "--verify", "--quiet", f"refs/tags/{tag}") is not None:
        wrong.append(f"The tag {tag} exists already; a tag is never moved.")

    notes = f"docs/releases/{tag}.md"
    if not (git(repo, "show", f"HEAD:{notes}") or "").strip():
        wrong.append(f"{notes} is missing or empty in HEAD; it holds the release notes.")

    build_file = git(repo, "show", f"HEAD:{BUILD_FILE}") or ""
    names = re.findall(r'^\s*versionName = "([^"]*)"\s*$', build_file, re.MULTILINE)
    if names != [version]:
        wrong.append(f"versionName in {BUILD_FILE} is {', '.join(names) or 'not there'}, not {version}.")

    code = version_code(build_file)
    codes = []
    for name in (git(repo, "tag", "--list", "v*") or "").split():
        if TAG.fullmatch(name) and name != tag:
            earlier = version_code(git(repo, "show", f"refs/tags/{name}:{BUILD_FILE}"))
            if earlier is None:
                wrong.append(f"The versionCode of {name} cannot be read.")
            else:
                codes.append((earlier, name))
    if code is None:
        wrong.append(f"{BUILD_FILE} has no one line 'versionCode = <number>'.")
    elif not codes:
        found.append(f"versionCode {code}, compared with nothing: no release tag in this clone (git fetch --tags).")
    elif code <= max(codes)[0]:
        wrong.append(f"versionCode {code} is not higher than {max(codes)[0]}, the one of {max(codes)[1]}.")
    else:
        found.append(f"versionCode {code}, after {max(codes)[0]} of {max(codes)[1]}.")

    # The changelog is named by the code, so it is looked for only once the code is right.
    if code is not None and not (codes and code <= max(codes)[0]):
        changelog = f"{CHANGELOGS}/{code}.txt"
        text = (git(repo, "show", f"HEAD:{changelog}") or "").strip()
        if not text:
            wrong.append(f"{changelog} is missing or empty in HEAD; the stores show it.")
        elif "PLACEHOLDER" in text:
            wrong.append(f"{changelog} is still the placeholder; write what the release changes.")
        elif len(text) > 500:
            wrong.append(f"{changelog} has {len(text)} characters; the stores show 500.")

    wrong += listing_problems(repo)

    # remove_signing_keys walks the whole tree, so every build file counts, not only the app's.
    for path in (git(repo, "ls-tree", "-r", "--name-only", "HEAD") or "").splitlines():
        if not BUILD_FILES.search(path):
            continue
        deleted = fdroid_deletes(git(repo, "show", f"HEAD:{path}") or "")
        if deleted:
            lines = ", ".join(map(str, deleted))
            wrong.append(f"F-Droid's build server deletes line {lines} of {path}, as it looks like signing; write it so "
                         "that it stays.")

    catalog = re.findall(r'^talos-kmp = "([^"]*)"', git(repo, "show", f"HEAD:{CATALOG}") or "", re.MULTILINE)
    if len(catalog) != 1 or not TAG.fullmatch(f"v{catalog[0]}"):
        wrong.append(f"talos-kmp in {CATALOG} is {', '.join(catalog) or 'not there'}, not one release like 1.2.3.")
    else:
        found.append(f"talos-kmp {catalog[0]} from Maven Central.")
    if LOCAL.search(git(repo, "show", "HEAD:gradle.properties") or ""):
        wrong.append("gradle.properties sets taloskmp.local: a release takes talos-kmp from Maven Central.")
    return wrong, found


def main(arguments):
    if len(arguments) != 1:
        print(__doc__, file=sys.stderr)
        return 1
    repo = Path(__file__).resolve().parent.parent
    wrong, found = problems(repo, arguments[0])
    for line in found:
        print(line)
    for line in wrong:
        print(f"WRONG: {line}")
    if not wrong:
        print(f"OK: HEAD can be tagged {arguments[0]}.")
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
