#!/usr/bin/env python3
"""Writes one secret of OpenBao into a folder, for scripts/lib/secrets.sh.

  bao kv get -mount=kv -format=json <path> | unpack_secret.py release|upload|account <folder>

The secret comes from standard input and goes into files for the user alone: it is in no argument, no variable of the shell and no message.

release, upload: a signing key, into key.p12 and key.p12.password. It prints the alias. It stops, and says why, unless the key in the keystore
has the certificate that the entry names, and is the one that this repository names: EXPECTED_SIGNER_SHA256 of tools/sign-release.py, or
UPLOAD_SIGNER_SHA256 of tools/sign-bundle.py. While the latter is empty, tools/sign-bundle.py asks before it signs.

account: the service account for Google Play, the JSON file of Google in the field "json", into account.json.
"""
import base64
import binascii
import importlib.util
import json
import os
import re
import sys
from pathlib import Path

sys.dont_write_bytecode = True
SPEC = importlib.util.spec_from_file_location("sign_bundle", Path(__file__).resolve().parents[2] / "tools" / "sign-bundle.py")
bundle = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(bundle)
release, need = bundle.release, bundle.need

FIELDS = ("keystore_p12_base64", "keystore_password", "keystore_type", "key_alias", "certificate_sha256")


def write(file, content):
    with os.fdopen(os.open(file, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as out:
        out.write(content)


def read_entry(text, fields):
    try:
        entry = json.loads(text)["data"]["data"]
    except (ValueError, KeyError, TypeError):
        entry = None
    # Never what was read: a message must not hold a part of it.
    need(isinstance(entry, dict), "OpenBao gave no entry of a KV version 2 mount.")
    missing = [name for name in fields if not isinstance(entry.get(name), str) or not entry[name].strip()]
    need(not missing, f"The entry lacks {', '.join(missing)}.")
    return entry


def unpack_account(folder, text):
    try:
        account = json.loads(read_entry(text, ("json",))["json"])
    except ValueError:
        account = None
    need(isinstance(account, dict) and account.get("type") == "service_account" and account.get("private_key"),
         'The field "json" of the entry is not the JSON file of a service account.')
    write(folder / "account.json", json.dumps(account).encode())
    return "account.json"


def unpack_key(use, folder, text):
    entry = read_entry(text, FIELDS)
    need(entry["keystore_type"].strip().upper() == "PKCS12", "The keystore of the entry is not PKCS12.")
    alias = entry["key_alias"].strip()
    need(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", alias), "The alias of the entry is no plain name.")
    try:
        keystore = base64.b64decode("".join(entry["keystore_p12_base64"].split()), validate=True)
    except (binascii.Error, ValueError):
        keystore = b""
    need(keystore, "The keystore of the entry is no base64.")
    file = folder / "key.p12"
    write(file, keystore)
    write(folder / "key.p12.password", entry["keystore_password"].rstrip("\r\n").encode() + b"\n")

    settings = {"KEY_KEYSTORE": str(file), "JAVA_HOME": os.environ.get("JAVA_HOME")}
    certificate = release.Keystore(folder, settings, "KEY", alias).certificate()
    need(certificate == bundle.plain(entry["certificate_sha256"].strip()), "The key in the entry does not have the certificate that the entry names.")
    pinned = {"release": release.EXPECTED_SIGNER_SHA256, "upload": bundle.UPLOAD_SIGNER_SHA256}[use]
    need(not pinned or certificate == bundle.plain(pinned),
         f"The key in the entry is not the {use} key that this repository names: its certificate is {bundle.colons(certificate)}.")
    return alias


def main(arguments):
    if len(arguments) != 2 or arguments[0] not in ("release", "upload", "account"):
        print(__doc__, file=sys.stderr)
        return 1
    try:
        use, folder, text = arguments[0], Path(arguments[1]), sys.stdin.buffer.read()
        print(unpack_account(folder, text) if use == "account" else unpack_key(use, folder, text))
    except release.Stop as stop:
        print(f"STOPPED: {stop}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
