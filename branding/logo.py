"""Generates every poctos logo asset from one geometry, so the app icon, the site and the repository never drift.

The mark: a rounded shield holding a stack of three slabs, the layers of a machine from the kernel up, with an orbit
around its foot that passes behind the stack. Shield and orbit are a nod to Talos, the bronze guardian who walked around
Crete three times a day; no Talos or Sidero artwork is copied. On the orbit sits a green dot, a node in the app's own
"healthy" colour, the signature that poctos shares with pock8s.

Run from this directory: python3 logo.py <out-dir> <android-res-dir> <android-debug-res-dir>
"""
import math
import os
import sys

# ---- geometry, in a 1024 x 1024 design space ------------------------------------------------------------------------
CX = 512.0                       # vertical axis of the mark
SHIELD_TOP, SHIELD_HW = 246.0, 300.0  # top edge and half width of the shield, before rounding
SHIELD_SHOULDER, SHIELD_TIP = 540.0, 890.0  # where the straight sides end; the bottom point
SHIELD_BELLY = 170.0, 170.0, 110.0  # handles of the lower sides: down from the shoulder, out from and up from the tip
SHIELD_ROUND = 80.0              # the outline stroke that rounds the corners
SLAB_Y, SLAB_HW, SLAB_HH = 424.0, 146.0, 82.0  # centre, half width and half height of the top slab, a flat rhombus
SLAB_STEP = 68.0                 # vertical distance between the slabs
SLAB_ROUND, EDGE = 36.0, 44.0    # rounding of the top slab; stroke of the two lower slabs, seen edge on
ORBIT_DY, ORBIT_RX, ORBIT_RY, ORBIT_TILT = 186.0, 262.0, 114.0, -10.0  # centre below the top slab, radii, tilt (deg)
ORBIT_W, GAP = 50.0, 24.0        # orbit width; clearance where it disappears behind the stack
DOT_AT, DOT_R, DOT_RING = 58.0, 44.0, 18.0  # position on the orbit in degrees, from its right end towards the front

PETROL_TOP, PETROL_BOTTOM = "#86D7E5", "#0B7D91"
AMBER_TOP, AMBER_BOTTOM = "#F6D58E", "#D9922B"  # debug builds
INK, POD = "#141A24", "#4FC48C"
BG_CENTER, BG_EDGE = "#252E3E", "#0F131A"


def f(p):
    return f"{p[0]:.2f},{p[1]:.2f}"


def shield():
    hx, t, s, tip = SHIELD_HW, SHIELD_TOP, SHIELD_SHOULDER, SHIELD_TIP
    down, out, up = SHIELD_BELLY
    return (f"M{f((CX - hx, t))} L{f((CX + hx, t))} L{f((CX + hx, s))} "
            f"C{f((CX + hx, s + down))} {f((CX + out, tip - up))} {f((CX, tip))} "
            f"C{f((CX - out, tip - up))} {f((CX - hx, s + down))} {f((CX - hx, s))} Z")


# The slabs: the top one a filled rhombus, the two below it seen edge on as chevrons.
SLAB = (f"M{f((CX, SLAB_Y - SLAB_HH))} L{f((CX + SLAB_HW, SLAB_Y))} L{f((CX, SLAB_Y + SLAB_HH))} "
        f"L{f((CX - SLAB_HW, SLAB_Y))} Z")
CHEVRONS = "".join(f"M{f((CX - SLAB_HW, SLAB_Y + i * SLAB_STEP))} L{f((CX, SLAB_Y + SLAB_HH + i * SLAB_STEP))} "
                   f"L{f((CX + SLAB_HW, SLAB_Y + i * SLAB_STEP))} " for i in (1, 2)).strip()

# The silhouette of the stack, for hiding the orbit behind it: the hull of the slabs, grown by the edge stroke.
HULL = [(CX, SLAB_Y - SLAB_HH), (CX + SLAB_HW, SLAB_Y), (CX + SLAB_HW, SLAB_Y + 2 * SLAB_STEP),
        (CX, SLAB_Y + SLAB_HH + 2 * SLAB_STEP), (CX - SLAB_HW, SLAB_Y + 2 * SLAB_STEP), (CX - SLAB_HW, SLAB_Y)]
HULL_GROW = max(SLAB_ROUND, EDGE) / 2

OCX, OCY = CX, SLAB_Y + ORBIT_DY
PHI = math.radians(ORBIT_TILT)


def orbit_at(deg):
    t = math.radians(deg)
    x, y = ORBIT_RX * math.cos(t), ORBIT_RY * math.sin(t)
    return OCX + x * math.cos(PHI) - y * math.sin(PHI), OCY + x * math.sin(PHI) + y * math.cos(PHI)


def dist_to_hull(p):
    def seg(a, b):
        ax, ay, bx, by = *a, *b
        u = max(0.0, min(1.0, ((p[0] - ax) * (bx - ax) + (p[1] - ay) * (by - ay)) / ((bx - ax) ** 2 + (by - ay) ** 2)))
        return math.dist(p, (ax + u * (bx - ax), ay + u * (by - ay)))
    edges = list(zip(HULL, HULL[1:] + HULL[:1]))
    inside = all((b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) >= 0 for a, b in edges)
    return 0.0 if inside else min(seg(a, b) for a, b in edges) - HULL_GROW


def clear(deg):
    """True where the orbit, round cap included, keeps GAP away from the stack."""
    return dist_to_hull(orbit_at(deg)) >= ORBIT_W / 2 + GAP


def edge(lo, hi, ok=clear):
    """The angle between lo (ok) and hi (not ok) where the orbit meets a clearance."""
    for _ in range(60):
        mid = (lo + hi) / 2
        lo, hi = (mid, hi) if ok(mid) else (lo, mid)
    return lo


def orbit_arc(start, end):
    """The orbit from angle start forwards to angle end, as one SVG and VectorDrawable arc."""
    large = 1 if (end - start) % 360 > 180 else 0
    return f"M{f(orbit_at(start))} A{ORBIT_RX:.2f},{ORBIT_RY:.2f} {ORBIT_TILT:.2f} {large} 1 {f(orbit_at(end))}"


# The front half of the orbit (0..180 degrees) must pass in front of the stack without touching it; the back half
# disappears behind the stack between two angles found from the geometry.
assert all(clear(d) for d in range(0, 181)), "the orbit's front runs into the stack: lower it or widen it"
assert not clear(270), "the orbit's back must pass behind the stack"
HIDE_FROM, HIDE_TO = edge(180, 270), edge(360, 270)
ORBIT = orbit_arc(HIDE_TO, HIDE_FROM)
DOT = orbit_at(DOT_AT)

# A single tinted layer cannot draw the dark ring around the dot, so the monochrome icon breaks the orbit there instead.
_off_dot = lambda d: math.dist(orbit_at(d), DOT) >= DOT_R + DOT_RING / 2 + ORBIT_W / 2
ORBIT_BROKEN = orbit_arc(HIDE_TO, edge(DOT_AT - 90, DOT_AT, _off_dot)) + " " + \
    orbit_arc(edge(DOT_AT + 90, DOT_AT, _off_dot), HIDE_FROM)

# The circle that encloses the shield, rounding included: the mark's centre and extent for the crops and Android.
_corner = lambda c: math.hypot(SHIELD_HW, c - SHIELD_TOP)
_lo, _hi = SHIELD_TOP, SHIELD_TIP
for _ in range(60):
    _mid = (_lo + _hi) / 2
    _lo, _hi = (_mid, _hi) if _corner(_mid) < SHIELD_TIP - _mid else (_lo, _mid)
MCY = _lo
EXTENT = SHIELD_TIP - MCY + SHIELD_ROUND / 2


def circle(c, r):
    return f"M{c[0] - r:.2f},{c[1]:.2f} a{r:.2f},{r:.2f} 0 1 0 {2 * r:.2f},0 a{r:.2f},{r:.2f} 0 1 0 {-2 * r:.2f},0 Z"


# ---- SVG --------------------------------------------------------------------------------------------------------------
GRAD = (CX - 140, SHIELD_TOP - 80, CX + 150, SHIELD_TIP + 20)  # the shield's linear gradient, top left to bottom right


def crop():
    m = EXTENT + 4
    return f"{CX - m:.0f} {MCY - m:.0f} {2 * m:.0f} {2 * m:.0f}"


def svg_mark(top=PETROL_TOP, bottom=PETROL_BOTTOM, tile=False, size=1024):
    grad = (f'<linearGradient id="sh" gradientUnits="userSpaceOnUse" x1="{GRAD[0]:.0f}" y1="{GRAD[1]:.0f}" '
            f'x2="{GRAD[2]:.0f}" y2="{GRAD[3]:.0f}"><stop offset="0" stop-color="{top}"/>'
            f'<stop offset="1" stop-color="{bottom}"/></linearGradient>')
    bg = (f'<radialGradient id="bg" cx="50%" cy="35%" r="80%"><stop offset="0" stop-color="{BG_CENTER}"/>'
          f'<stop offset="1" stop-color="{BG_EDGE}"/></radialGradient>')
    body = []
    if tile:
        body.append('<rect width="1024" height="1024" rx="224" fill="url(#bg)"/>')
    body += [
        f'<path d="{shield()}" fill="url(#sh)" stroke="url(#sh)" stroke-width="{SHIELD_ROUND:.0f}" stroke-linejoin="round"/>',
        f'<path d="{ORBIT}" fill="none" stroke="{INK}" stroke-width="{ORBIT_W:.0f}" stroke-linecap="round"/>',
        f'<path d="{SLAB}" fill="{INK}" stroke="{INK}" stroke-width="{SLAB_ROUND:.0f}" stroke-linejoin="round"/>',
        f'<path d="{CHEVRONS}" fill="none" stroke="{INK}" stroke-width="{EDGE:.0f}" stroke-linejoin="round" '
        'stroke-linecap="round"/>',
        f'<circle cx="{DOT[0]:.2f}" cy="{DOT[1]:.2f}" r="{DOT_R:.0f}" fill="{POD}" stroke="{INK}" stroke-width="{DOT_RING:.0f}"/>',
    ]
    # Without the tile, crop the view to the shield so the mark fills its box on a page.
    vb = "0 0 1024 1024" if tile else crop()
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}" width="{size}" height="{size}">'
            f'<title>poctos</title><defs>{grad}{bg}</defs>' + "".join(body) + "</svg>\n")


def svg_mono():
    """One colour (currentColor): the shield with the stack, the orbit and the dot cut out, for monochrome places."""
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{crop()}"><title>poctos</title><defs><mask id="m">'
            f'<path d="{shield()}" fill="#fff" stroke="#fff" stroke-width="{SHIELD_ROUND:.0f}" stroke-linejoin="round"/>'
            f'<path d="{ORBIT}" fill="none" stroke="#000" stroke-width="{ORBIT_W:.0f}" stroke-linecap="round"/>'
            f'<path d="{SLAB}" fill="#000" stroke="#000" stroke-width="{SLAB_ROUND:.0f}" stroke-linejoin="round"/>'
            f'<path d="{CHEVRONS}" fill="none" stroke="#000" stroke-width="{EDGE:.0f}" stroke-linejoin="round" '
            'stroke-linecap="round"/>'
            f'<circle cx="{DOT[0]:.2f}" cy="{DOT[1]:.2f}" r="{DOT_R + DOT_RING / 2:.0f}" fill="#000"/>'
            f'<circle cx="{DOT[0]:.2f}" cy="{DOT[1]:.2f}" r="{DOT_R - DOT_RING / 2:.0f}" fill="#fff"/>'
            f'</mask></defs><rect x="0" y="0" width="1024" height="1024" fill="currentColor" mask="url(#m)"/></svg>\n')


# ---- Android adaptive icon (108 x 108 dp, safe zone a 66 dp circle) --------------------------------------------------
# The circle enclosing the shield is scaled to 28.5 dp around the centre, leaving a ring of the dark tile inside the
# launcher mask. The shield fills less of its circle than a heptagon does, so it gets a little more than pock8s's 27.5.
SCALE = 28.5 / EXTENT
TX, TY = 54 - CX * SCALE, 54 - MCY * SCALE
VD_HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n'
           '<!-- Generated by branding/logo.py. Do not edit by hand. -->\n'
           '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"\n'
           '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n')


def vd_gradient(attr, top, bottom):
    return (f'        <aapt:attr name="{attr}">\n'
            f'            <gradient android:type="linear" android:startX="{GRAD[0]:.0f}" android:startY="{GRAD[1]:.0f}" '
            f'android:endX="{GRAD[2]:.0f}" android:endY="{GRAD[3]:.0f}">\n'
            f'                <item android:offset="0" android:color="{top}"/>\n'
            f'                <item android:offset="1" android:color="{bottom}"/>\n'
            f'            </gradient>\n        </aapt:attr>\n')


def vd_glyph(color, orbit=ORBIT):
    return (f'        <path android:pathData="{orbit}" android:strokeColor="{color}" android:strokeWidth="{ORBIT_W:.0f}" '
            'android:strokeLineCap="round"/>\n'
            f'        <path android:pathData="{SLAB}" android:fillColor="{color}" android:strokeColor="{color}" '
            f'android:strokeWidth="{SLAB_ROUND:.0f}" android:strokeLineJoin="round"/>\n'
            f'        <path android:pathData="{CHEVRONS}" android:strokeColor="{color}" android:strokeWidth="{EDGE:.0f}" '
            'android:strokeLineJoin="round" android:strokeLineCap="round"/>\n')


def vd_foreground(top, bottom):
    g = f'    <group android:scaleX="{SCALE:.6f}" android:scaleY="{SCALE:.6f}" android:translateX="{TX:.4f}" android:translateY="{TY:.4f}">\n'
    return (VD_HEAD + g +
            f'        <path android:pathData="{shield()}" android:strokeWidth="{SHIELD_ROUND:.0f}" android:strokeLineJoin="round">\n'
            + vd_gradient("android:fillColor", top, bottom) + vd_gradient("android:strokeColor", top, bottom) + '        </path>\n'
            + vd_glyph(INK) +
            f'        <path android:pathData="{circle(DOT, DOT_R)}" android:fillColor="{POD}" android:strokeColor="{INK}" '
            f'android:strokeWidth="{DOT_RING:.0f}"/>\n'
            '    </group>\n</vector>\n')


# Themed icons (Android 13+) tint one alpha layer: the stack, the orbit and the dot only, the shield would turn into a
# blob. Without the shield the glyph may use more of the safe zone; it is centred on its own middle.
GLYPH_TOP = SLAB_Y - SLAB_HH - SLAB_ROUND / 2
GLYPH_BOTTOM = max(orbit_at(d)[1] for d in range(360)) + ORBIT_W / 2
MONO_SCALE = SCALE * 1.3


def vd_monochrome():
    s = MONO_SCALE
    tx, ty = 54 - CX * s, 54 - (GLYPH_TOP + GLYPH_BOTTOM) / 2 * s
    return (VD_HEAD + f'    <group android:scaleX="{s:.6f}" android:scaleY="{s:.6f}" android:translateX="{tx:.4f}" android:translateY="{ty:.4f}">\n'
            + vd_glyph("#FFFFFFFF", ORBIT_BROKEN) +
            f'        <path android:pathData="{circle(DOT, DOT_R)}" android:fillColor="#FFFFFFFF"/>\n'
            '    </group>\n</vector>\n')


def vd_background():
    return (VD_HEAD +
            '    <path android:pathData="M0,0 L108,0 L108,108 L0,108 Z">\n'
            '        <aapt:attr name="android:fillColor">\n'
            '            <gradient android:type="radial" android:centerX="54" android:centerY="38" android:gradientRadius="86">\n'
            f'                <item android:offset="0" android:color="{BG_CENTER}"/>\n'
            f'                <item android:offset="1" android:color="{BG_EDGE}"/>\n'
            '            </gradient>\n        </aapt:attr>\n    </path>\n</vector>\n')


ADAPTIVE = ('<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated by branding/logo.py. Do not edit by hand. -->\n'
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@drawable/ic_launcher_background"/>\n'
            '    <foreground android:drawable="@drawable/ic_launcher_foreground"/>\n'
            '    <monochrome android:drawable="@drawable/ic_launcher_monochrome"/>\n'
            '</adaptive-icon>\n')


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as fh:
        fh.write(text)


if __name__ == "__main__":
    out, res, debug_res = sys.argv[1], sys.argv[2], sys.argv[3]
    write(f"{out}/poctos-icon.svg", svg_mark(tile=True))
    write(f"{out}/poctos-mark.svg", svg_mark(size=512))
    write(f"{out}/poctos-mark-mono.svg", svg_mono())
    write(f"{out}/poctos-icon-debug.svg", svg_mark(AMBER_TOP, AMBER_BOTTOM, tile=True))
    write(f"{res}/drawable/ic_launcher_foreground.xml", vd_foreground(PETROL_TOP, PETROL_BOTTOM))
    write(f"{res}/drawable/ic_launcher_background.xml", vd_background())
    write(f"{res}/drawable/ic_launcher_monochrome.xml", vd_monochrome())
    write(f"{res}/mipmap-anydpi/ic_launcher.xml", ADAPTIVE)
    write(f"{res}/mipmap-anydpi/ic_launcher_round.xml", ADAPTIVE)
    write(f"{debug_res}/drawable/ic_launcher_foreground.xml", vd_foreground(AMBER_TOP, AMBER_BOTTOM))
