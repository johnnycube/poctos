#!/usr/bin/env python3
"""Checks who made the talos-kmp that the build takes from Maven Central (docs/RELEASING.md, "Release steps").

  check-library-signatures.py

Gradle compares each file with its sum in gradle/verification-metadata.xml, but the sums are those of whatever was downloaded when
they were written. Its own check of signatures is one switch for all libraries, though keys are trusted one by one, and it is off
here. So this downloads each talos-kmp file that has a sum there, with its signature, and says no unless

- the file has that sum, and SHA-256 is the only kind of sum given for it,
- the signature is good and by the key FINGERPRINT. The public key is gradle/talos-kmp.asc; it is held against the fingerprint here,
  which talos-kmp's SECURITY.md publishes. A signature stays good when the key has expired since, not when the file revokes it,
- Gradle does compare the sums: verify-metadata is true, and no <trust> entry can let a file of talos-kmp through without one.

It stops at the first file that Maven Central does not answer for. Exit code: 0 every file fits, 1 something does not or could not
be downloaded. Python 3 and gpg are enough; it uses a GnuPG home of
its own, not yours.
"""
import hashlib
import http.client
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ElementTree
from pathlib import Path

GROUP = "io.github.johnnycube"
FINGERPRINT = "F9C3E2329C2034ED0D2C4FFA398C902D77F63509"
CENTRAL = "https://repo1.maven.org/maven2"
SUMS = "gradle/verification-metadata.xml"
KEY = "gradle/talos-kmp.asc"
SPACE = "{https://schema.gradle.org/dependency-verification}"
# What may become a part of an address: no slash, and no name that starts with a dot.
PLAIN = re.compile(r"[A-Za-z0-9_][A-Za-z0-9._-]*")
# The <trust> entries for what an IDE downloads and no build uses. Any other one has to name the group it is for.
TRUSTED_FILES = {".*-sources[.]jar", ".*-javadoc[.]jar"}


class Unreachable(Exception):
    """The server or the network fails, so asking for the next file is of no use."""


def download(address, attempts=4):
    """The bytes at the address. Tries again when the server or the network fails, not when the file is not there."""
    for attempt in range(1, attempts + 1):
        try:
            with urllib.request.urlopen(address, timeout=60) as answer:
                return answer.read()
        except (OSError, http.client.HTTPException) as failure:  # URLError and HTTPError are among the first
            if isinstance(failure, urllib.error.HTTPError) and failure.code in (403, 404):
                raise
            if attempt == attempts:
                raise Unreachable(f"Maven Central cannot be reached, after {attempts} attempts at {address}: {failure}") from failure
            time.sleep(2 ** attempt)


def components(text):
    """(module, version, {name of the file: its sums as (kind, value)}) for each talos-kmp module of the sums."""
    for component in ElementTree.fromstring(text).iter(f"{SPACE}component"):
        if component.get("group") == GROUP:
            files = {}
            for artifact in component.iter(f"{SPACE}artifact"):
                sums = [(each.tag.removeprefix(SPACE), each.get("value")) for each in artifact]
                sums += [("sha256", also.get("value")) for also in artifact.iter(f"{SPACE}also-trust")]
                files[artifact.get("name")] = sums
            yield component.get("name"), component.get("version"), files


def configuration_problems(text):
    """What in the configuration lets Gradle take a file of talos-kmp without comparing its sum."""
    root = ElementTree.fromstring(text)
    wrong = [f"{SUMS} has verify-metadata {each.text!r}, not 'true': Gradle would compare no sums."
             for each in root.iter(f"{SPACE}verify-metadata") if each.text != "true"]
    for entry in root.iter(f"{SPACE}trust"):
        group = entry.get("group")
        if group is None:
            covers = True
        elif entry.get("regex") == "true":
            try:
                covers = re.fullmatch(group, GROUP) is not None
            except re.error:
                covers = True
        else:
            covers = group == GROUP
        if covers and entry.get("file") not in TRUSTED_FILES:
            wrong.append(f"{SUMS} has a <trust> entry {entry.attrib} that can let files of {GROUP} through without a sum; "
                         "name another group in it.")
    return wrong


class Signatures:
    """gpg with a home that holds the one public key."""

    def __init__(self, home, key):
        self.home = Path(home)
        done = self.gpg("--import", str(key))
        listed = self.gpg("--with-colons", "--list-keys").stdout.splitlines()
        # The first fingerprint after a line "pub" is that of a primary key.
        primary = [listed[at + 1].split(":")[9] for at, line in enumerate(listed) if line.startswith("pub:")]
        self.problem = None if done.returncode == 0 and primary == [FINGERPRINT] else (
            f"{KEY} holds {', '.join(primary) or 'no key'}, not {FINGERPRINT} alone.")

    def gpg(self, *arguments):
        return subprocess.run(
            ["gpg", "--homedir", str(self.home), "--batch", "--no-autostart", "--no-auto-key-retrieve", "--status-fd", "1", *arguments],
            capture_output=True, text=True, errors="replace", check=False)

    def good(self, content, signature):
        file, beside = self.home / "file", self.home / "file.asc"
        file.write_bytes(content)
        beside.write_bytes(signature)
        done = self.gpg("--verify", str(beside), str(file))
        said = [line.split()[1:] for line in done.stdout.splitlines() if line.startswith("[GNUPG:] ")]
        kinds = {words[0] for words in said}
        # The last word of VALIDSIG is the fingerprint of the primary key, also when a subkey signed.
        by = [words[-1] for words in said if words[0] == "VALIDSIG"]
        return done.returncode == 0 and by == [FINGERPRINT] and bool(kinds & {"GOODSIG", "EXPKEYSIG"}) and "REVKEYSIG" not in kinds


def addresses(module):
    """The names Gradle gives files in its sums, with their names on the server, from the content of a .module file."""
    return {file["name"]: file["url"] for variant in json.loads(module).get("variants", []) for file in variant.get("files", [])}


def problems(sums, key, fetch=download):
    """(what is wrong, how many files fit)"""
    wrong, fit = configuration_problems(sums), 0
    with tempfile.TemporaryDirectory() as home:
        signatures = Signatures(home, key)
        if signatures.problem:
            return wrong + [signatures.problem], 0
        for name, version, files in components(sums):
            served = {}
            # The .module file first: it says under which name the server has the others.
            for file in sorted(files, key=lambda it: (not it.endswith(".module"), it)):
                address = served.get(file, file)
                if not all(PLAIN.fullmatch(part or "") for part in (name, version, file, address)):
                    wrong.append(f"{name} {version}: {file} is no plain name of a file.")
                    continue
                url = f"{CENTRAL}/{GROUP.replace('.', '/')}/{name}/{version}/{address}"
                try:
                    content, signature = fetch(url), fetch(f"{url}.asc")
                except Unreachable as failure:
                    return wrong + [f"{failure}. The check stopped there, with {fit} files checked; run it again later."], fit
                except OSError as failure:
                    wrong.append(f"{file} or its signature cannot be downloaded from {url}: {failure}")
                    continue
                if not signatures.good(content, signature):
                    wrong.append(f"{file} has no good signature by {FINGERPRINT}.")
                elif set(files[file]) != {("sha256", hashlib.sha256(content).hexdigest())}:
                    wrong.append(f"{file} on Maven Central does not have the one SHA-256 sum that {SUMS} gives.")
                else:
                    fit += 1
                    if file.endswith(".module"):
                        served = addresses(content)
    if not wrong and not fit:
        wrong.append(f"{SUMS} has no sum of a file of {GROUP}.")
    return wrong, fit


def main(repo=Path(__file__).resolve().parent.parent):
    wrong, fit = problems((repo / SUMS).read_text(encoding="utf-8"), repo / KEY)
    for line in wrong:
        print(f"WRONG: {line}")
        if os.environ.get("GITHUB_ACTIONS"):
            print("::error::" + line.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A"))
    if not wrong:
        print(f"OK: {fit} files of talos-kmp on Maven Central have their sums and a good signature by {FINGERPRINT}.")
    return 1 if wrong else 0


if __name__ == "__main__":
    if len(sys.argv) != 1:
        sys.exit(__doc__)
    sys.exit(main())
