#!/usr/bin/env python3
"""Repack VLW digit rasters so every digit shares one cap line and baseline.

Why this exists
---------------
The 120px big-speed font (`Fonts/DS-DIGIT_120px.vlw`, embedded into the build as
`include/DS_DIGIT_120px_vlw.h` by scripts/vlw_to_header.py) was rasterized with
an inconsistent vertical rhythm. Measured **solid** ink (alpha > 60, i.e. what
the eye actually sees) relative to the shared per-cell cursor the firmware uses
(src/ui.cpp gives every digit one cursor X per cell and one shared cursor Y, so
these are exactly what lands on screen):

    0 2 3 5 6 8 9   ink y-76..y-1
    1 4             ink y-73..y-3    <- cap 3px low, foot 2px high
    7               ink y-76..y-3    <- foot 2px high

The record bbox understates this: `4` and `1` also carry faint antialias rows
(peak alpha 22 / 52) above and below their strokes, so their records look only
2px / 1px short while the visible strokes are 3px / 2px short. Anchoring on the
solid band - not the record box - is what makes the caps line up.

Horizontally nothing is wrong: every digit's right edge lands on the same
column, so xOffset/xAdvance/width are never touched and no digit can shift
sideways. There is no .ttf source in this repository, so the asset itself is
the only place the fix can go.

What it does
------------
For each digit off the reference band, its solid block is resampled vertically
(linear interpolation over the 8-bit alpha) into exactly the reference band
height - solid top row -> y-76, solid foot row -> y-1 - and the record's
height/dY are rewritten to match. The blank and antialias rows above and below
the block are copied unchanged; stretching them instead would blend them with
the strokes and move the very cap line this script is trying to align.

The file is rewritten in place: a glyph whose bitmap grows shifts every bitmap
after it, because LovyanGFX computes bitmap offsets sequentially during
loadFont() (lgfx_fonts.cpp, `bitmapPtr += w * height`) rather than trusting the
offset field in the record. The offset fields are rewritten anyway, for any
other tool that reads them.

Idempotent: the reference band is measured from `0`, which is already exact, and
a glyph already on the band is skipped - so a second run stretches nothing.

Usage
-----
    python scripts/fix_vlw_digit_metrics.py            # report only
    python scripts/fix_vlw_digit_metrics.py --apply    # rewrite the font files

Both copies of the font are handled: `Fonts/` is what the build compiles in,
`data/Fonts/` is the LittleFS image copy; keeping them identical avoids a device
drawing from one while a build embeds the other.
"""

import os
import struct
import sys

REF_GLYPH = "0"      # the digit whose solid ink band defines the reference
TARGETS = "147"      # digits measured off that band (see the table above)
SOLID = 60           # alpha floor for "the eye sees this row"

NUMERIC = sorted("0123456789")
HEADER = 24
RECORD = 28


def parse(data):
    """Return (header, count, [[code, h, w, adv, dy, xoff, bitmap]])."""
    count = struct.unpack(">i", data[:4])[0]
    header = data[:HEADER]
    glyphs = []
    ptr = HEADER + count * RECORD
    for i in range(count):
        off = HEADER + i * RECORD
        code, h, w, adv, dy, xoff, _bmp = struct.unpack(">7i", data[off:off + RECORD])
        glyphs.append([code, h, w, adv, dy, xoff,
                       bytearray(data[ptr:ptr + w * h])])
        ptr += w * h
    if ptr != len(data):
        raise SystemExit("[vlw-metrics] %d bytes unaccounted for - not a plain "
                         "8-bit VLW, refusing to rewrite" % (len(data) - ptr))
    return header, count, glyphs


def solid_rows(bitmap, w, h):
    """First and last row carrying solid ink, or (None, None) if blank."""
    rows = [r for r in range(h)
            if any(bitmap[r * w + c] > SOLID for c in range(w))]
    return (rows[0], rows[-1]) if rows else (None, None)


def resample(bitmap, w, h, lo, hi, s_top, s_bot):
    """Rebuild a glyph so its solid rows lo..hi land on heights s_top..s_bot.

    Heights are measured above the cursor, the way LovyanGFX places a glyph: a
    pixel at height Y ends up at record row `dY - Y`. Only the solid block
    rows[lo..hi] is resampled, into exactly the reference band height; the blank
    and antialias rows around it are copied unchanged, because blending them
    with the strokes would move the cap line they are supposed to sit outside
    of. With the block anchored, dy_new = s_top + pad_top puts its top row at
    height s_top exactly - no rounding, no extrapolated tail. Width untouched.
    """
    band_new = s_top - s_bot + 1                 # rows the solid band must span
    pad_top, pad_bot = lo, h - 1 - hi
    h_new = pad_top + band_new + pad_bot
    out = bytearray(w * h_new)
    out[:pad_top * w] = bitmap[:pad_top * w]     # keep the AA/blank head
    tail = (pad_top + band_new) * w
    out[tail:] = bitmap[(hi + 1) * w:]           # ... and the AA/blank foot
    src_band = hi - lo + 1
    den = band_new - 1 if band_new > 1 else 1
    for t in range(band_new):
        num = t * (src_band - 1)
        r0 = num // den
        r1 = min(r0 + 1, src_band - 1)
        frac = num - r0 * den
        sa, sb, d = (lo + r0) * w, (lo + r1) * w, (pad_top + t) * w
        for c in range(w):
            out[d + c] = (bitmap[sa + c] * (den - frac)
                          + bitmap[sb + c] * frac) // den
    return out, s_top + pad_top


def fix_font(path, apply_changes):
    with open(path, "rb") as f:
        data = f.read()
    header, count, glyphs = parse(data)

    ref = next(g for g in glyphs if chr(g[0]) == REF_GLYPH)
    ref_lo, ref_hi = solid_rows(ref[6], ref[2], ref[1])
    if ref_lo is None:
        raise SystemExit("[vlw-metrics] reference glyph '%s' is blank" % REF_GLYPH)
    s_top, s_bot = ref[4] - ref_lo, ref[4] - ref_hi

    changed = 0
    for g in glyphs:
        code, h, w, adv, dy, xoff, bitmap = g
        ch = chr(code)
        if ch not in NUMERIC:
            continue
        lo, hi = solid_rows(bitmap, w, h)
        if lo is None:
            continue
        top, bot = dy - lo, dy - hi
        if (top, bot) == (s_top, s_bot):
            print("  '%s'  solid ink y-%d..y-%d  OK" % (ch, top, bot))
            continue
        if ch not in TARGETS:
            print("  '%s'  solid ink y-%d..y-%d  off band, left alone "
                  "(not in TARGETS)" % (ch, top, bot))
            continue
        new, dy_new = resample(bitmap, w, h, lo, hi, s_top, s_bot)
        n_lo, n_hi = solid_rows(new, w, len(new) // w)
        print("  '%s'  solid ink y-%d..y-%d -> y-%d..y-%d  (h %d -> %d, "
              "dY %d -> %d)" % (ch, top, bot, dy_new - n_lo, dy_new - n_hi,
                                h, len(new) // w, dy, dy_new))
        g[1] = len(new) // w
        g[4] = dy_new
        g[6] = new
        changed += 1

    if not changed:
        print("[vlw-metrics] %s: every digit already on the solid y-%d..y-%d band"
              % (os.path.basename(path), s_top, s_bot))
        return
    if not apply_changes:
        print("[vlw-metrics] %s: %d glyph(s) would change - dry run, nothing "
              "written (add --apply)" % (os.path.basename(path), changed))
        return

    # Rebuild: all records first (a bitmap offset is only knowable once every
    # height is final), then the bitmaps back to back in record order.
    out = bytearray(header)
    ptr = HEADER + count * RECORD
    for code, h, w, adv, dy, xoff, bitmap in glyphs:
        out += struct.pack(">7i", code, h, w, adv, dy, xoff, ptr)
        ptr += w * h
    for code, h, w, adv, dy, xoff, bitmap in glyphs:
        out += bitmap

    tmp = path + ".new"
    with open(tmp, "wb") as f:
        f.write(bytes(out))
    os.replace(tmp, path)
    print("[vlw-metrics] %s: rewrote %d glyph(s), %d -> %d bytes"
          % (os.path.basename(path), changed, len(data), len(out)))


def main():
    apply_changes = "--apply" in sys.argv
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    for folder in ("Fonts", os.path.join("data", "Fonts")):
        path = os.path.join(root, folder, "DS-DIGIT_120px.vlw")
        if not os.path.exists(path):
            print("[vlw-metrics] %s not found, skipping" % path)
            continue
        print("[vlw-metrics] %s" % path)
        fix_font(path, apply_changes)


if __name__ == "__main__":
    main()
