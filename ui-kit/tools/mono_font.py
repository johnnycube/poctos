"""Builds the bundled monospace fonts from JetBrains Mono Nerd Font Mono (SIL OFL 1.1).

Run: python3 mono_font.py <dir with JetBrainsMonoNerdFontMono-*.ttf> <ui-kit/src/commonMain/composeResources/font>
Needs fontTools (pip install fonttools).

What it changes, and why it is done in the file instead of in every text style:
- No ligatures. `->`, `!=`, `>=` and `===` in a log line or a command are what the machine wrote; the font must not
  redraw them. All substitution features except composition and localised forms are dropped, so no text style and no
  platform can turn them back on.
- The slashed zero is the default zero, as in Atkinson Hyperlegible Mono before: `0` and `O` stay apart at 12 sp.
- Every Nerd Font glyph is kept (box drawing, blocks, powerline, the icon sets), so a prompt or a TUI in a log or a
  terminal draws without missing-glyph boxes. Hinting is dropped: Android does not use it.
"""
import gzip
import os
import sys

from fontTools import subset
from fontTools.ttLib import TTFont

WEIGHTS = {"Regular": "jetbrains_mono_nf_regular.ttf", "SemiBold": "jetbrains_mono_nf_semibold.ttf"}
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
    source_dir, target_dir = sys.argv[1], sys.argv[2]
    for weight, name in WEIGHTS.items():
        count, size, deflated, features = build(
            os.path.join(source_dir, f"JetBrainsMonoNerdFontMono-{weight}.ttf"), os.path.join(target_dir, name),
        )
        print(f"{name}: {count} characters, {size / 1024:.0f} KiB, {deflated / 1024:.0f} KiB deflated, features {features}")
