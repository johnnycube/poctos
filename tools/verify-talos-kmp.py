#!/usr/bin/env python3
"""Checks that the sums of talos-kmp in gradle/verification-metadata.xml are those of files its maintainer signed.

  verify-talos-kmp.py

Gradle checks every file against its sum, but the sums of a new talos-kmp version are written from what was downloaded
first. This closes that gap for the library of this project (docs/RELEASING.md, "Release steps"):

- it reads the talos-kmp version of gradle/libs.versions.toml and every talos-kmp file of that version in the metadata,
- downloads each file and its .asc from Maven Central (repo1.maven.org),
- checks that the file has the sum of the metadata, and that gpg says the .asc is a good signature by the key below.

The key is fetched into a GnuPG home of its own, which is deleted afterwards; your own keyring is not touched. It needs
Python 3, gpg and the network.

Exit code: 0 every file is signed and has its sum, 1 something is not, 2 the check could not be made.
"""
import hashlib
import re
import subprocess
import sys
import tempfile
import urllib.request
import xml.etree.ElementTree as ElementTree
from pathlib import Path

SIGNER = "F9C3E2329C2034ED0D2C4FFA398C902D77F63509"
KEYSERVER = "hkps://keyserver.ubuntu.com"
GROUP = "io.github.johnnycube"
REPOSITORY = "https://repo1.maven.org/maven2"
CATALOG = "gradle/libs.versions.toml"
METADATA = "gradle/verification-metadata.xml"
NAMESPACE = "{https://schema.gradle.org/dependency-verification}"


class CannotCheck(Exception):
    pass


def version(catalog):
    found = re.findall(r'^talos-kmp = "([^"]*)"', catalog, re.MULTILINE)
    if len(found) != 1:
        raise CannotCheck(f"{CATALOG} has no one line talos-kmp = \"<version>\".")
    return found[0]


def artifacts(metadata, wanted):
    """(module, file name, sha256) of every talos-kmp file of version [wanted] in the metadata."""
    found = []
    for component in ElementTree.fromstring(metadata).iter(f"{NAMESPACE}component"):
        group, name, at = component.get("group"), component.get("name"), component.get("version")
        if group != GROUP or not name.startswith("talos-kmp-") or at != wanted:
            continue
        for artifact in component.iter(f"{NAMESPACE}artifact"):
            sums = [it.get("value") for it in artifact.iter(f"{NAMESPACE}sha256")]
            found.append((name, artifact.get("name"), sums))
    return found


def url(module, at, name):
    """Where Maven Central has the file. Gradle names the common jar of a multiplatform module `<module>-metadata-<v>.jar`."""
    return f"{REPOSITORY}/{GROUP.replace('.', '/')}/{module}/{at}/{name.replace(f'{module}-metadata-', f'{module}-')}"


def signed_by(status, key):
    """True when gpg's --status-fd output holds a good signature whose key or primary key is [key]."""
    for line in status.splitlines():
        words = line.split()
        if words[:2] == ["[GNUPG:]", "VALIDSIG"] and key in (words[2], words[-1]):
            return True
    return False


def problems(found, at, fetch, verify):
    """One sentence per file that is not signed or has another sum; [fetch] gets a URL, [verify] gives gpg's status."""
    if not found:
        return [f"{METADATA} has no talos-kmp file of version {at}: write the sums first (CONTRIBUTING.md, \"Dependencies\")."]
    wrong = []
    for module, name, sums in found:
        address = url(module, at, name)
        data, signature = fetch(address), fetch(address + ".asc")
        if hashlib.sha256(data).hexdigest() not in sums:
            wrong.append(f"{name}: the file on Maven Central does not have the sum of {METADATA}.")
        if not signed_by(verify(data, signature), SIGNER):
            wrong.append(f"{name}: no good signature by {SIGNER}.")
    return wrong


def fetch(address):
    try:
        with urllib.request.urlopen(address, timeout=60) as response:
            return response.read()
    except OSError as error:
        raise CannotCheck(f"{address}: {error}") from error


def main():
    repo = Path(__file__).resolve().parent.parent
    try:
        at = version((repo / CATALOG).read_text(encoding="utf-8"))
        found = artifacts((repo / METADATA).read_text(encoding="utf-8"), at)
        with tempfile.TemporaryDirectory() as home:
            gpg = ["gpg", "--homedir", home, "--batch", "--quiet"]
            done = subprocess.run([*gpg, "--keyserver", KEYSERVER, "--recv-keys", SIGNER], capture_output=True, text=True, check=False)
            if done.returncode != 0:
                raise CannotCheck(f"gpg could not fetch {SIGNER}: {done.stderr.strip()}")

            def verify(data, signature):
                with tempfile.TemporaryDirectory() as folder:
                    (Path(folder) / "file").write_bytes(data)
                    (Path(folder) / "file.asc").write_bytes(signature)
                    run = [*gpg, "--status-fd", "1", "--verify", f"{folder}/file.asc", f"{folder}/file"]
                    return subprocess.run(run, capture_output=True, text=True, check=False).stdout

            try:
                wrong = problems(found, at, fetch, verify)
            finally:
                subprocess.run(["gpgconf", "--homedir", home, "--kill", "all"], capture_output=True, check=False)
    except CannotCheck as error:
        print(f"CANNOT CHECK: {error}", file=sys.stderr)
        return 2
    for line in wrong:
        print(f"WRONG: {line}")
    if not wrong:
        print(f"OK: {len(found)} files of talos-kmp {at} are signed by {SIGNER} and have their sums.")
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main())
