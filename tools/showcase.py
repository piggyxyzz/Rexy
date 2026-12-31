#!/usr/bin/env python3
"""Frame one full-display Android PNG at native resolution. Requires Pillow."""

import argparse
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageOps
from PIL.PngImagePlugin import PngInfo


SS = 8


def ramp(length, stops):
    values = bytearray()
    for (_, a), (end, b) in zip(stops, stops[1:]):
        count = round(length * end / stops[-1][0]) - len(values)
        for i in range(count):
            t = (i + 0.5) / count
            values.append(round(a + (b - a) * t * t * (3 - 2 * t)))
    return bytes(values)


def strip(size, stops, vertical=False):
    w, h = size
    line = (1, h) if vertical else (w, 1)
    return Image.frombytes("L", line, ramp(max(line), stops)).resize(size, Image.Resampling.NEAREST)


def rounded(size, radius, profile=(255,)):
    # Only the corner needs supersampling. Its tangents give the same edge
    # profile on all four sides without allocating an 8x full-screen bitmap.
    w, h = size
    r = radius
    result = Image.new("L", size, profile[-1])
    if not r:
        return result
    n = r * SS
    corner = Image.new("L", (n, n))
    draw = ImageDraw.Draw(corner)
    for i, value in enumerate(profile):
        draw.ellipse((i, i, 2 * n - 1 - i, 2 * n - 1 - i), fill=value)
    corner = corner.resize((r, r), Image.Resampling.LANCZOS)
    if len(profile) > 1:
        edge = corner.crop((r - 1, 0, r, r))
        top = edge.resize((w - 2 * r, r))
        left = edge.transpose(Image.Transpose.TRANSPOSE).resize((r, h - 2 * r))
        result.paste(top, (r, 0))
        result.paste(ImageOps.flip(top), (r, h - r))
        result.paste(left, (0, r))
        result.paste(ImageOps.mirror(left), (w - r, r))
    result.paste(corner, (0, 0))
    result.paste(ImageOps.mirror(corner), (w - r, 0))
    result.paste(ImageOps.flip(corner), (0, h - r))
    result.paste(corner.transpose(Image.Transpose.ROTATE_180), (w - r, h - r))
    return result


def graphite(profile, light):
    tone = ImageChops.multiply(profile, light)
    return ImageOps.colorize(tone, (3, 4, 5), (247, 249, 255), mid=(119, 124, 132))


def chassis(size, radius, unit):
    w, h = size
    # Distance from the outside edge across the rolled lip, satin rail,
    # gasket and beveled cover glass, in units of a 1080-wide display.
    profile = ramp(round(16 * unit * SS), [
        (0, 15), (0.8, 47), (1.8, 216), (3.1, 132), (5, 89), (7.5, 76),
        (8.8, 151), (9.6, 65), (10.4, 8), (11.5, 4), (12.2, 62), (13.5, 25), (16, 0),
    ])
    rim = rounded(size, radius, profile)
    light = Image.new("L", size)
    light.paste(strip((w, radius), [
        (0, 100), (2, 100), (4, 245), (7, 128), (13, 194), (40, 151),
        (70, 103), (88, 162), (94, 90), (97, 214), (99, 82), (100, 82),
    ]))
    light.paste(strip((w, radius), [
        (0, 77), (2, 77), (5, 160), (8, 70), (17, 120), (52, 72),
        (84, 120), (92, 72), (96, 207), (99, 92), (100, 92),
    ]), (0, h - radius))
    side = (radius, h - 2 * radius)
    light.paste(strip(side, [
        (0, 100), (6, 179), (18, 147), (43, 89), (70, 136), (90, 106), (100, 77),
    ], vertical=True), (0, radius))
    light.paste(strip(side, [
        (0, 82), (7, 131), (28, 85), (60, 112), (88, 161), (100, 92),
    ], vertical=True), (w - radius, radius))

    draw = ImageDraw.Draw(light)
    for x in (0, w - round(10 * unit)):
        for y in (round(0.11 * h), round(0.89 * h)):
            draw.rectangle((x, y, x + round(10 * unit) - 1, y + round(14 * unit)), fill=48)
    body = graphite(rim, light)
    body.putalpha(rounded(size, radius))
    return body


def button(height, unit):
    size = round(14 * unit), height
    face = strip(size, [(0, 8), (26, 12), (40, 74), (72, 128), (83, 218), (100, 20)])
    light = strip(size, [
        (0, 49), (2, 237), (5, 153), (30, 124), (82, 85), (96, 120), (99, 52), (100, 15),
    ], vertical=True)
    key = graphite(face, light)
    key.putalpha(rounded(size, round(5 * unit)))
    return key


def earpiece(unit):
    size = round(196 * unit), round(7 * unit)
    w, h = (v * SS for v in size)
    slot = Image.new("RGBA", (w, h))
    draw = ImageDraw.Draw(slot)
    draw.rounded_rectangle((0, 0, w - 1, h - 1), h // 2, fill="#24262a")
    draw.rounded_rectangle((0, 0, w - 1, round(h * 0.86) - 1), h // 2, fill="#010204")
    for i in range(64):
        x = round((i + 1) * w / 65)
        draw.line((x, h // 3, x, h * 2 // 3), fill="#17191c", width=max(1, round(SS * unit)))
    return slot.resize(size, Image.Resampling.LANCZOS)


def camera(width, unit):
    side = 2 * round(27 * unit) + width % 2
    center = side * SS // 2
    lens = Image.new("RGBA", (side * SS, side * SS))
    draw = ImageDraw.Draw(lens)

    def circle(r, color, x=0, y=0):
        cx, cy = center + round(x * unit * SS), center + round(y * unit * SS)
        d = round(r * unit * SS)
        draw.ellipse((cx - d, cy - d, cx + d - 1, cy + d - 1), fill=color)

    circle(23, "#101114")
    circle(22, "#010103")
    circle(12, "#111319")
    circle(10.5, "#06070d")
    circle(7.8, "#101425")
    circle(6.5, "#050710", 0.6, 0.9)
    circle(2.2, "#252d46", -3.5, -4)
    circle(1.2, "#191e32", 3.7, 3)
    return lens.resize((side, side), Image.Resampling.LANCZOS)


def camera_position(screen, lens, unit):
    x = (screen.width - lens.width) // 2
    # The captures have a clear center at status-icon height. On shorter
    # status bars, try higher positions before risking an icon or label.
    for center in (62, 50, 38):
        y = round(center * unit) - lens.height // 2
        patch = screen.crop((x, y, x + lens.width, y + lens.height)).convert("L")
        detail = ImageChops.difference(patch, patch.filter(ImageFilter.GaussianBlur(2 * unit)))
        if ImageChops.multiply(detail, lens.getchannel("A")).getextrema()[1] < 24:
            return x, y
    raise ValueError("No clear area for a centered camera in this status bar")


def with_shadow(device, unit):
    result = Image.new("RGBA", device.size)
    for offset, blur, opacity in ((19, 26, 0.19), (6, 8, 0.24)):
        mask = Image.new("L", device.size)
        mask.paste(device.getchannel("A"), (0, round(offset * unit)))
        shadow = mask.filter(ImageFilter.GaussianBlur(blur * unit))
        result.putalpha(ImageChops.add(result.getchannel("A"), shadow.point(lambda p: p * opacity)))
    return Image.alpha_composite(result, device)


def showcase(screen):
    w, h = screen.size
    unit = w / 1080
    radius = round(130 * unit)
    bezel = round(33 * unit)
    margin = round(96 * unit)
    size = (w + 2 * bezel, h + 2 * bezel)
    lens = camera(w, unit)
    x, y = camera_position(screen, lens, unit)
    body = chassis(size, radius + bezel, unit)
    slot = earpiece(unit)
    body.alpha_composite(slot, ((body.width - slot.width) // 2, round(9 * unit)))

    # Keep every visible UI pixel on its original grid.
    body.paste(screen, (bezel, bezel), rounded(screen.size, radius))
    body.alpha_composite(lens, (bezel + x, bezel + y))

    canvas = Image.new("RGBA", (body.width + 2 * margin, body.height + 2 * margin))
    for top, length in ((0.278, 0.065), (0.388, 0.123)):
        key = button(round(body.height * length), unit)
        canvas.alpha_composite(key, (margin + body.width - round(4 * unit), margin + round(body.height * top)))
    canvas.alpha_composite(body, (margin, margin))
    return with_shadow(canvas, unit)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path, help="original portrait screenshot (PNG)")
    parser.add_argument("output", type=Path, help="framed transparent PNG")
    args = parser.parse_args()
    if args.output.suffix.lower() != ".png":
        parser.error("Output must be a PNG")
    try:
        if args.output.exists() and args.output.samefile(args.input):
            parser.error("Choose a different path to preserve the screenshot")
        with Image.open(args.input, formats=["PNG"]) as screen:
            if screen.height < screen.width or screen.width < 108:
                parser.error("Expected a portrait screenshot at least 108 pixels wide")
            info = PngInfo()
            if "srgb" in screen.info:
                info.add(b"sRGB", bytes([screen.info["srgb"]]))
            result = showcase(screen.convert("RGB"))
            args.output.parent.mkdir(parents=True, exist_ok=True)
            result.save(args.output, pnginfo=info, icc_profile=screen.info.get("icc_profile"))
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
