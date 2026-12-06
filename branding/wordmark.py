"""The two-tone wordmark and the lockup (mark + wordmark).

The names stay lowercase everywhere they are typed. The wordmark shows the family instead: the shared prefix "poc"
in the muted text colour, the app's own suffix ("k8s", "tos") in the accent colour. Text is converted to outlines
from the app's Atkinson Hyperlegible Next Bold, so the SVGs render the same without the font installed (GitHub,
browsers, image viewers).

    uv run --no-project --with fonttools==4.62.1 python3 wordmark.py --suffix tos --mark poctos-mark.svg --out .

Writes <name>-wordmark.svg and <name>-lockup.svg for light backgrounds, and -dark variants for dark ones.
"""

import argparse
import re
from pathlib import Path

from fontTools.pens.boundsPen import BoundsPen
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

PREFIX = "poc"
FONT = Path(__file__).parent / "../ui-kit/src/commonMain/composeResources/font/atkinson_next_bold.ttf"

# The app's theme (ui-kit PoctosColors, the same as pock8s): textMuted and accent, light and dark.
THEMES = {
    "light": {"muted": "#52606A", "accent": "#5B3FD0"},
    "dark": {"muted": "#97A5AF", "accent": "#B9A4FF"},
}

EM = 100.0  # wordmark font size in SVG units
TRACKING = -1.5  # tighter than the font's text spacing: a wordmark, not body text
MARK_GAP = 0.22  # gap between mark and wordmark, in em
MARK_SCALE = 1.0  # mark height relative to the em


def outlines(font, text, x0):
    """SVG path data of [text] set from [x0] on the baseline y = 0 (SVG y down), and the x after the last glyph."""
    glyphs = font.getGlyphSet()
    cmap = font.getBestCmap()
    scale = EM / font["head"].unitsPerEm
    x = x0
    parts = []
    for ch in text:
        name = cmap[ord(ch)]
        pen = SVGPathPen(glyphs)
        glyphs[name].draw(TransformPen(pen, (scale, 0, 0, -scale, x, 0)))
        parts.append(pen.getCommands())
        x += glyphs[name].width * scale + TRACKING
    return " ".join(parts), x - TRACKING


def ink_bounds(font, text):
    """Top and bottom of the drawn glyphs of [text] (SVG y down), so the box fits the letters, not the font's line."""
    glyphs = font.getGlyphSet()
    cmap = font.getBestCmap()
    scale = EM / font["head"].unitsPerEm
    top, bottom = 0.0, 0.0
    for ch in text:
        pen = BoundsPen(glyphs)
        glyphs[cmap[ord(ch)]].draw(pen)
        if pen.bounds:
            _, y_min, _, y_max = pen.bounds
            top, bottom = min(top, -y_max * scale), max(bottom, -y_min * scale)
    return top, bottom


def wordmark_paths(font, suffix, colors, x0=0.0):
    prefix_d, x = outlines(font, PREFIX, x0)
    suffix_d, end = outlines(font, suffix, x + TRACKING)
    return (
        f'<path fill="{colors["muted"]}" d="{prefix_d}"/>'
        f'<path fill="{colors["accent"]}" d="{suffix_d}"/>'
    ), end


def svg(name, width, top, height, body):
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 {top:.1f} {width:.1f} {height:.1f}" '
        f'width="{width * 2:.0f}" height="{height * 2:.0f}"><title>{name}</title>{body}</svg>\n'
    )


def nested_mark(mark_svg, x, y, size):
    """The mark file as a nested <svg>, so its own viewBox, gradients and strokes stay untouched."""
    text = Path(mark_svg).read_text()
    view_box = re.search(r'viewBox="([^"]+)"', text).group(1)
    inner = re.search(r"<svg[^>]*>(.*)</svg>", text, re.S).group(1)
    inner = re.sub(r"<title>.*?</title>", "", inner, flags=re.S)
    return f'<svg x="{x:.1f}" y="{y:.1f}" width="{size:.1f}" height="{size:.1f}" viewBox="{view_box}">{inner}</svg>'


def main():
    args = argparse.ArgumentParser()
    args.add_argument("--suffix", required=True, help='the app\'s own part of the name, for example "k8s"')
    args.add_argument("--mark", required=True, help="the transparent, cropped mark SVG")
    args.add_argument("--out", default=".")
    args.add_argument("--font", default=str(FONT))
    args.add_argument("--accent-light", help="accent on light backgrounds, if not pock8s's")
    args.add_argument("--accent-dark", help="accent on dark backgrounds, if not pock8s's")
    opts = args.parse_args()

    themes = {k: dict(v) for k, v in THEMES.items()}
    if opts.accent_light:
        themes["light"]["accent"] = opts.accent_light
    if opts.accent_dark:
        themes["dark"]["accent"] = opts.accent_dark

    font = TTFont(opts.font)
    name = PREFIX + opts.suffix
    pad = 0.06 * EM
    ink_top, ink_bottom = ink_bounds(font, name)
    top, bottom = ink_top - pad, ink_bottom + pad

    for theme, colors in themes.items():
        suffix = "" if theme == "light" else "-dark"

        body, end = wordmark_paths(font, opts.suffix, colors, x0=pad)
        out = Path(opts.out) / f"{name}-wordmark{suffix}.svg"
        out.write_text(svg(name, end + pad, top, bottom - top, body))
        print("wrote", out)

        size = EM * MARK_SCALE
        # Centred between the tops of the tall letters and the baseline, where the eye reads the word.
        mark_y = ink_top / 2 - size / 2
        text_x = pad + size + MARK_GAP * EM
        body, end = wordmark_paths(font, opts.suffix, colors, x0=text_x)
        mark = nested_mark(opts.mark, pad, mark_y, size)
        lock_top = min(top, mark_y - pad)
        lock_bottom = max(bottom, mark_y + size + pad)
        out = Path(opts.out) / f"{name}-lockup{suffix}.svg"
        out.write_text(svg(name, end + pad, lock_top, lock_bottom - lock_top, mark + body))
        print("wrote", out)


if __name__ == "__main__":
    main()
