#!/usr/bin/env python3
"""Prints which talos-kmp this checkout builds against: a tag, or a commit while the app waits for a release of the library.

  git -C ../talos-kmp checkout --detach "$(tools/library-ref.py)"

- .github/talos-kmp-ref names the release tag that poctos ships with. gradle/libs.versions.toml says the same version.
- .github/talos-kmp-dev-ref is there only while the app needs a library change that has no release yet. It holds the full
  hash of a commit, never a branch, so that a commit of poctos always builds against the same library. It comes first here, and
  tools/check-release.py refuses it.

Exit code: 0 and the name on standard output, 1 and what is wrong on standard error. Python 3 is enough.
"""
import re
import sys
from pathlib import Path

TAG = re.compile(r"v\d+\.\d+\.\d+")
COMMIT = re.compile(r"[0-9a-f]{40}")
REF, DEV_REF, CATALOG = ".github/talos-kmp-ref", ".github/talos-kmp-dev-ref", "gradle/libs.versions.toml"


def one_line(file):
    lines = file.read_text(encoding="utf-8").splitlines() if file.is_file() else []
    return lines[0] if len(lines) == 1 else ""


def library_ref(repo):
    """(the name, None) or (None, what is wrong)."""
    tag = one_line(repo / REF)
    if not TAG.fullmatch(tag):
        return None, f"{REF} must hold one talos-kmp release tag like v1.2.3 and nothing else."
    catalog = re.findall(r'^talos-kmp = "([^"]*)"', (repo / CATALOG).read_text(encoding="utf-8"), re.MULTILINE)
    if catalog != [tag[1:]]:
        return None, f"talos-kmp in {CATALOG} is {', '.join(catalog) or 'not there'}, but {REF} names {tag}."
    if not (repo / DEV_REF).exists():
        return tag, None
    commit = one_line(repo / DEV_REF)
    if not COMMIT.fullmatch(commit):
        return None, f"{DEV_REF} must hold the full hash of one talos-kmp commit and nothing else. Delete it when nothing needs it."
    return commit, None


def main():
    ref, wrong = library_ref(Path(__file__).resolve().parent.parent)
    if wrong:
        print(f"WRONG: {wrong}", file=sys.stderr)
        return 1
    print(ref)
    return 0


if __name__ == "__main__":
    sys.exit(main())
