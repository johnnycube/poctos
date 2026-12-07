"""Builds the bundled monospace fonts from JetBrains Mono Nerd Font Mono (SIL OFL 1.1).

Run, from the repository root:
  uv run --no-project --with-requirements ui-kit/tools/requirements.txt python -I ui-kit/tools/mono_font.py \
    <dir with JetBrainsMonoNerdFontMono-*.ttf> ui-kit/src/commonMain/composeResources/font

The inputs are pinned: the two TTF files of the JetBrains Mono Nerd Font Mono archive of Nerd Fonts release v3.4.0
(JetBrainsMono.zip), checked by SHA-256, and fontTools at the version in requirements.txt, checked when the script
starts. The script refuses anything else, and fails when its output is not the recorded build, so a rebuild either
gives the same bytes as the files in the repository or says why not. A newer Nerd Fonts release or fontTools means new
pins here, in requirements.txt, in ui-kit/licenses/JetBrainsMonoNerdFont-NOTICE.txt and in BundledGlyphsTest.

What it changes, and why it is done in the file instead of in every text style:
- No ligatures. `->`, `!=`, `>=` and `===` in a log line or a command are what the machine wrote; the font must not
  redraw them. All substitution features except composition and localised forms are dropped, so no text style and no
  platform can turn them back on.
- The slashed zero is the default zero, as in Atkinson Hyperlegible Mono before: `0` and `O` stay apart at 12 sp.
- Every Nerd Font glyph is kept (box drawing, blocks, powerline, the icon sets), so a prompt or a TUI in a log or a
  terminal draws without missing-glyph boxes. Hinting is dropped: Android does not use it.
"""
import gzip
import hashlib
import os
import sys

import fontTools
from fontTools import subset
from fontTools.ttLib import TTFont

NERD_FONTS_RELEASE = "3.4.0"
JETBRAINS_MONO_VERSION = "2.304"
FONTTOOLS_VERSION = "4.62.1"

# weight: (source file, its SHA-256, bundled file, its SHA-256)
WEIGHTS = {
    "Regular": (
        "JetBrainsMonoNerdFontMono-Regular.ttf",
        "f01031f40e48dc29e1112e6b0b0450a2c6cd097f3f35cfff05c55cb311f8034c",
        "jetbrains_mono_nf_regular.ttf",
        "369c3ff3fd70b84dfe9f7f6b908cfe5f1e62d0298c885967adecaebf9bd974ce",
    ),
    "SemiBold": (
        "JetBrainsMonoNerdFontMono-SemiBold.ttf",
        "dab3a592048fc1a678dbb25434e4e2bb2a6358296dcfccb162cb8e0b8893e69a",
        "jetbrains_mono_nf_semibold.ttf",
        "9a393e7f2fd3fa6305e3791044caf975eb34caed277e52be1ee4a2d537a5a2a6",
    ),
}
KEPT_FEATURES = ["ccmp", "locl", "mark", "mkmk"]


def zero_mapping(font):
    gsub = font["GSUB"].table
    mapping = {}
    for record in gsub.FeatureList.FeatureRecord:
        if record.FeatureTag != "zero":
            continue
        for index in record.Feature.LookupListIndex:
            for sub in gsub.LookupList.Lookup[index].SubTable:
                sub = getattr(sub, "ExtSubTable", sub)
                mapping.update(sub.mapping)
    return mapping


def sha256(path):
    with open(path, "rb") as file:
        return hashlib.sha256(file.read()).hexdigest()


def check_source(path, expected):
    if not os.path.exists(path):
        sys.exit(f"{path} is missing: take it from JetBrainsMono.zip of Nerd Fonts v{NERD_FONTS_RELEASE}")
    actual = sha256(path)
    if actual != expected:
        sys.exit(f"{path} has SHA-256 {actual}, not {expected} of Nerd Fonts v{NERD_FONTS_RELEASE}")
    version = str(TTFont(path, lazy=True)["name"].getName(5, 3, 1, 0x409))
    assert f"Version {JETBRAINS_MONO_VERSION}" in version and f"Nerd Fonts {NERD_FONTS_RELEASE}" in version, version


def build(source, target, unicodes=None):
    # The source's own timestamps, so the same input always gives the same bytes.
    font = TTFont(source, recalcTimestamp=False)
    zeros = zero_mapping(font)
    assert zeros.get("zero"), "the font has no slashed zero feature"
    for table in font["cmap"].tables:
        for code, glyph in list(table.cmap.items()):
            if glyph in zeros:
                table.cmap[code] = zeros[glyph]
    options = subset.Options()
    options.layout_features = KEPT_FEATURES
    options.name_IDs = ["*"]
    options.notdef_outline = True
    options.hinting = False
    options.glyph_names = False
    options.drop_tables += ["PfEd"]
    subsetter = subset.Subsetter(options)
    subsetter.populate(unicodes=unicodes if unicodes is not None else set(font.getBestCmap()))
    subsetter.subset(font)
    features = sorted({r.FeatureTag for r in font["GSUB"].table.FeatureList.FeatureRecord}) if "GSUB" in font else []
    assert not set(features) & {"calt", "liga", "dlig", "clig", "rlig"}, features
    font.save(target)
    data = open(target, "rb").read()
    return len(font.getBestCmap()), len(data), len(gzip.compress(data, 9)), features


if __name__ == "__main__":
    if fontTools.version != FONTTOOLS_VERSION:
        sys.exit(f"fontTools {fontTools.version} is not the pinned {FONTTOOLS_VERSION}; see requirements.txt")
    source_dir, target_dir = sys.argv[1], sys.argv[2]
    for weight, (source_name, source_sha, name, built_sha) in WEIGHTS.items():
        source = os.path.join(source_dir, source_name)
        check_source(source, source_sha)
        target = os.path.join(target_dir, name)
        count, size, deflated, features = build(source, target)
        print(f"{name}: {count} characters, {size / 1024:.0f} KiB, {deflated / 1024:.0f} KiB deflated, features {features}")
        actual = sha256(target)
        if actual != built_sha:
            sys.exit(f"{name} has SHA-256 {actual}, not the recorded {built_sha}: the build is not the bundled one")
