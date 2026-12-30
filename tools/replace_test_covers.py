#!/usr/bin/env python3
"""Embed geometric test covers in the existing Rexy instrumentation fixtures."""

from io import BytesIO
from pathlib import Path

from mutagen.flac import FLAC
from mutagen.id3 import ID3
from mutagen.mp4 import MP4, MP4Cover
from PIL import Image, ImageDraw

ASSETS = Path(__file__).resolve().parents[1] / "app/src/androidTest/assets"


def render_cover(width, height, format_name):
    image = Image.new("RGB", (width, height), "#19324a")
    draw = ImageDraw.Draw(image)
    draw.rectangle((width // 2, 0, width - 1, height - 1), fill="#e59d45")
    draw.polygon(
        [(width // 4, height // 2), (width // 2, height // 5),
         (3 * width // 4, height // 2), (width // 2, 4 * height // 5)],
        fill="#60c6ab",
    )
    with BytesIO() as buffer:
        image.save(buffer, format=format_name)
        return buffer.getvalue()


def replace_id3_cover(path, image):
    tags = ID3(path, translate=False)
    picture, = tags.getall("APIC")
    picture.data = image
    tags.save(path, v2_version=tags.version[1])


def main():
    png = render_cover(640, 320, "PNG")
    jpeg = render_cover(32, 32, "JPEG")
    replace_id3_cover(ASSETS / "artwork/with-cover.mp3", png)
    replace_id3_cover(ASSETS / "tag-editor/fixture.mp3", jpeg)

    flac = FLAC(ASSETS / "tag-editor/fixture.flac")
    picture, = flac.pictures
    picture.data = jpeg
    flac.save()

    m4a = MP4(ASSETS / "tag-editor/fixture.m4a")
    m4a["covr"] = [MP4Cover(jpeg, imageformat=MP4Cover.FORMAT_JPEG)]
    m4a.save()


if __name__ == "__main__":
    main()
