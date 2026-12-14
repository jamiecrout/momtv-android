#!/usr/bin/env python3
"""Generates the MomTV launcher icon and Android TV banner (PNG) with cairo.

Run from the repo root:  python3 tools/make_icons.py
Needs: pip install cairocffi  and the Poppins font installed.
"""
import math
import os
import cairocffi as cairo

RES = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res")


def rrect(c, x, y, w, h, r):
    c.new_sub_path()
    c.arc(x + w - r, y + r, r, -math.pi / 2, 0)
    c.arc(x + w - r, y + h - r, r, 0, math.pi / 2)
    c.arc(x + r, y + h - r, r, math.pi / 2, math.pi)
    c.arc(x + r, y + r, r, math.pi, 1.5 * math.pi)
    c.close_path()


def heart(c, cx, cy, s):
    """Heart centred on (cx, cy), roughly s wide."""
    c.new_path()
    c.move_to(cx, cy + 0.42 * s)
    c.curve_to(cx - 0.70 * s, cy - 0.02 * s, cx - 0.52 * s, cy - 0.50 * s, cx - 0.25 * s, cy - 0.50 * s)
    c.curve_to(cx - 0.10 * s, cy - 0.50 * s, cx, cy - 0.40 * s, cx, cy - 0.28 * s)
    c.curve_to(cx, cy - 0.40 * s, cx + 0.10 * s, cy - 0.50 * s, cx + 0.25 * s, cy - 0.50 * s)
    c.curve_to(cx + 0.52 * s, cy - 0.50 * s, cx + 0.70 * s, cy - 0.02 * s, cx, cy + 0.42 * s)
    c.close_path()


def draw_tv(c, x, y, w):
    """Retro TV set whose bounding box is w wide (antennas included), top-left at (x, y)."""
    h = w * 0.86
    u = w / 100.0

    # antennas
    c.set_line_cap(cairo.LINE_CAP_ROUND)
    c.set_source_rgb(0.96, 0.88, 0.72)
    c.set_line_width(2.6 * u)
    c.move_to(x + 50 * u, y + 27 * u)
    c.line_to(x + 30 * u, y + 4 * u)
    c.move_to(x + 50 * u, y + 27 * u)
    c.line_to(x + 70 * u, y + 4 * u)
    c.stroke()
    for ax in (30, 70):
        c.arc(x + ax * u, y + 4 * u, 3.0 * u, 0, 2 * math.pi)
        c.fill()

    # feet
    c.set_source_rgb(0.45, 0.27, 0.20)
    for fx in (22, 70):
        rrect(c, x + fx * u, y + 84 * u, 8 * u, 6 * u, 2 * u)
        c.fill()

    # cabinet (warm wood) with soft shadow
    top = 26 * u
    cab_h = 62 * u
    c.set_source_rgba(0, 0, 0, 0.28)
    rrect(c, x + 2 * u, y + top + 2.5 * u, 96 * u, cab_h, 12 * u)
    c.fill()
    g = cairo.LinearGradient(0, y + top, 0, y + top + cab_h)
    g.add_color_stop_rgb(0, 0.90, 0.67, 0.42)
    g.add_color_stop_rgb(1, 0.72, 0.46, 0.28)
    c.set_source(g)
    rrect(c, x + 2 * u, y + top, 96 * u, cab_h, 12 * u)
    c.fill()

    # screen bezel + glowing screen
    sx, sy, sw, sh = x + 9 * u, y + top + 7 * u, 64 * u, 48 * u
    c.set_source_rgb(0.20, 0.12, 0.10)
    rrect(c, sx - 2.5 * u, sy - 2.5 * u, sw + 5 * u, sh + 5 * u, 11 * u)
    c.fill()
    rg = cairo.RadialGradient(sx + sw / 2, sy + sh / 2, 2 * u, sx + sw / 2, sy + sh / 2, sw * 0.62)
    rg.add_color_stop_rgb(0, 1.00, 0.96, 0.82)
    rg.add_color_stop_rgb(0.65, 1.00, 0.86, 0.58)
    rg.add_color_stop_rgb(1, 0.96, 0.70, 0.38)
    c.set_source(rg)
    rrect(c, sx, sy, sw, sh, 9 * u)
    c.fill()
    # glass highlight
    c.save()
    rrect(c, sx, sy, sw, sh, 9 * u)
    c.clip()
    c.set_source_rgba(1, 1, 1, 0.22)
    c.move_to(sx, sy)
    c.line_to(sx + sw * 0.55, sy)
    c.line_to(sx, sy + sh * 0.55)
    c.close_path()
    c.fill()
    c.restore()

    # heart on screen
    heart(c, sx + sw / 2, sy + sh / 2 + 1.5 * u, 30 * u)
    hg = cairo.LinearGradient(0, sy + 8 * u, 0, sy + sh - 6 * u)
    hg.add_color_stop_rgb(0, 0.93, 0.36, 0.38)
    hg.add_color_stop_rgb(1, 0.80, 0.22, 0.30)
    c.set_source(hg)
    c.fill()

    # control panel: two knobs + speaker slots
    px = x + 80 * u
    c.set_source_rgb(0.22, 0.13, 0.11)
    for ky in (top + 13 * u, top + 25 * u):
        c.arc(px + 7 * u, y + ky + 4 * u, 4.2 * u, 0, 2 * math.pi)
        c.fill()
    c.set_source_rgba(0.22, 0.13, 0.11, 0.9)
    c.set_line_width(1.6 * u)
    for i in range(4):
        c.move_to(px + 2 * u, y + top + (36 + i * 4.2) * u)
        c.line_to(px + 12 * u, y + top + (36 + i * 4.2) * u)
    c.stroke()


def background(c, w, h, r):
    g = cairo.LinearGradient(0, 0, w, h)
    g.add_color_stop_rgb(0, 0.22, 0.13, 0.30)   # dusky plum
    g.add_color_stop_rgb(1, 0.55, 0.25, 0.28)   # warm rose-brown
    c.set_source(g)
    rrect(c, 0, 0, w, h, r)
    c.fill()
    # soft warm glow
    rg = cairo.RadialGradient(w * 0.32, h * 0.55, 0, w * 0.32, h * 0.55, max(w, h) * 0.7)
    rg.add_color_stop_rgba(0, 1.0, 0.78, 0.45, 0.30)
    rg.add_color_stop_rgba(1, 1.0, 0.78, 0.45, 0.0)
    c.set_source(rg)
    rrect(c, 0, 0, w, h, r)
    c.fill()


def icon(px):
    s = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px)
    c = cairo.Context(s)
    background(c, px, px, px * 0.22)
    tv_w = px * 0.74
    draw_tv(c, (px - tv_w) / 2, px * 0.11, tv_w)
    return s


def banner(w, h):
    s = cairo.ImageSurface(cairo.FORMAT_ARGB32, w, h)
    c = cairo.Context(s)
    background(c, w, h, 0)
    tv_w = h * 0.62
    draw_tv(c, w * 0.075, h * 0.16, tv_w)
    # wordmark
    c.select_font_face("Poppins", cairo.FONT_SLANT_NORMAL, cairo.FONT_WEIGHT_BOLD)
    tx = w * 0.075 + tv_w + w * 0.05
    c.set_font_size(100)
    adv100 = c.text_extents("MomTV")[4]
    fs = min(h * 0.30, (w - tx - w * 0.07) / adv100 * 100)  # fit to the space right of the TV
    c.set_font_size(fs)
    ty = h * 0.60
    c.set_source_rgba(0, 0, 0, 0.30)
    c.move_to(tx + h * 0.012, ty + h * 0.014)
    c.show_text("MomTV")
    c.set_source_rgb(1.0, 0.94, 0.80)
    c.move_to(tx, ty)
    c.show_text("MomTV")
    return s


def save(surface, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    surface.write_to_png(path)
    print("wrote", os.path.relpath(path))


if __name__ == "__main__":
    for dpi, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        save(icon(px), os.path.join(RES, "mipmap-%s" % dpi, "ic_launcher.png"))
    save(banner(640, 360), os.path.join(RES, "drawable-xhdpi", "banner.png"))
    # large preview for reviewing the artwork (not part of the app)
    save(icon(512), os.path.join(os.path.dirname(__file__), "icon_512.png"))
    save(banner(1280, 720), os.path.join(os.path.dirname(__file__), "banner_preview.png"))
