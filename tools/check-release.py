#!/usr/bin/env python3
"""Checks the commit that is to become a release, before its tag is made (docs/RELEASING.md, "Release steps").

  check-release.py v1.0.0

It reads the commit HEAD, not the working tree, since that is what the tag will name:

- the tag looks like v1.2.3 and does not exist yet,
- docs/releases/<tag>.md holds the release notes,
- versionName in app-android/build.gradle.kts is the tag's version,
- versionCode is higher than in every release tag of this clone: Android installs no lower one over a higher one,
- .github/talos-kmp-ref names one release tag of talos-kmp, ../talos-kmp stands at that tag, its version is the same, and so is
  the one in gradle/libs.versions.toml,
- there is no .github/talos-kmp-dev-ref: it names a library that is not released.

Exit code: 0 everything fits, 1 something does not. Python 3 and git are enough.
"""
import re
import subprocess
import sys
from pathlib import Path

TAG = re.compile(r"v(\d+)\.(\d+)\.(\d+)")
BUILD_FILE = "app-android/build.gradle.kts"


def git(repo, *arguments):
    """What git prints, or None when it fails."""
    done = subprocess.run(["git", "-C", str(repo), *arguments], capture_output=True, text=True, check=False)
    return done.stdout if done.returncode == 0 else None


def version_code(build_file):
    found = re.findall(r"^\s*versionCode = (\d+)\s*$", build_file or "", re.MULTILINE)
    return int(found[0]) if len(found) == 1 else None


def problems(repo, library, tag):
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

    if git(repo, "cat-file", "-e", "HEAD:.github/talos-kmp-dev-ref") is not None:
        wrong.append(".github/talos-kmp-dev-ref names an unreleased talos-kmp. Release the library, name its tag and delete the file.")
    lines = (git(repo, "show", "HEAD:.github/talos-kmp-ref") or "").splitlines()
    if len(lines) != 1 or not TAG.fullmatch(lines[0]):
        wrong.append(".github/talos-kmp-ref must hold one talos-kmp release tag like v1.2.3 and nothing else.")
        return wrong, found
    ref = lines[0]
    catalog = re.findall(r'^talos-kmp = "([^"]*)"', git(repo, "show", "HEAD:gradle/libs.versions.toml") or "", re.MULTILINE)
    if catalog != [ref[1:]]:
        wrong.append(f"talos-kmp in gradle/libs.versions.toml is {', '.join(catalog) or 'not there'}, not {ref[1:]}.")
    wanted, head = git(library, "rev-parse", f"refs/tags/{ref}^{{commit}}"), git(library, "rev-parse", "HEAD")
    if wanted is None or wanted != head:
        wrong.append(f"{library} does not stand at its tag {ref}.")
    elif f'version = "{ref[1:]}"' not in (git(library, "show", "HEAD:build.gradle.kts") or ""):
        wrong.append(f"build.gradle.kts of talos-kmp at {ref} does not say version {ref[1:]}.")
    else:
        found.append(f"talos-kmp stands at {ref}.")
    return wrong, found


def main(arguments):
    if len(arguments) != 1:
        print(__doc__, file=sys.stderr)
        return 1
    repo = Path(__file__).resolve().parent.parent
    wrong, found = problems(repo, repo.parent / "talos-kmp", arguments[0])
    for line in found:
        print(line)
    for line in wrong:
        print(f"WRONG: {line}")
    if not wrong:
        print(f"OK: HEAD can be tagged {arguments[0]}.")
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
