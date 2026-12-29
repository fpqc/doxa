"""Export Doxa's SVG artwork. Requires Pillow and ImageMagick 7 on PATH."""
import argparse
import io
import json
import shutil
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
BRAND = ROOT / "tools/app-icon"
PNG = BRAND / "png"
ANDROID = ROOT / "app/src/main/res"
DESKTOP = ROOT / "modules/desktopApp/src/desktopMain/resources"
IOS = ROOT / "modules/iosApp/Reader/Assets.xcassets/AppIcon.appiconset"
STORE = ROOT / "fastlane/metadata/android/en-US/images"
SHARED = ROOT / "modules/shared/src/commonMain/kotlin/shared/ui"
INK = "#261C19"
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(data + "\n", encoding="utf-8", newline="\n")


def render(svg, size):
    result = subprocess.run(["magick", "-background", "none", "-size", size, str(svg), "PNG32:-"], check=True, stdout=subprocess.PIPE)
    with Image.open(io.BytesIO(result.stdout)) as image:
        return image.convert("RGBA")


def export(image, size, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    image.resize((size, size), Image.Resampling.LANCZOS).save(path)


def legacy(master, rounded):
    image = master.convert("RGBA")
    side = image.width
    mask = Image.new("L", image.size)
    draw = ImageDraw.Draw(mask)
    if rounded:
        draw.ellipse((0, 0, side - 1, side - 1), fill=255)
    else:
        draw.rounded_rectangle((0, 0, side - 1, side - 1), radius=side // 5, fill=255)
    image.putalpha(mask)
    return image


def generate(deploy):
    source = ET.parse(BRAND / "source/doxa.svg").getroot()
    paths = [(p.attrib["d"], p.attrib["fill"]) for p in source.findall("{*}path")]
    mark = "\n".join(f'<path d="{d}" fill="{colour}"/>' for d, colour in paths)

    def svg(width, height, body):
        return f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}">{body}</svg>'

    def field(width, height):
        return f'<rect width="{width}" height="{height}" fill="{INK}"/>'

    write(BRAND / "doxa-icon.svg", svg(224, 224, field(224, 224) + f'<g transform="translate(30 34)">{mark}</g>'))
    # 164 x 156 at 0.28 scale fits the 33dp adaptive safe radius.
    transform = 'translate(31.04 32.16) scale(0.28)'
    fg = BRAND / "doxa-icon-android-foreground.svg"
    write(fg, svg(108, 108, f'<g transform="{transform}">{mark}</g>'))
    banner = BRAND / "doxa-wordmark.svg"
    write(banner, svg(1024, 500, field(1024, 500) +
        f'<g transform="translate(98 125) scale(1.6)">{mark}</g>' +
        '<text x="406" y="278" font-family="Georgia, serif" font-size="154" fill="#FFCE94">Doxa</text>' +
        '<text x="413" y="344" font-family="Georgia, serif" font-size="38" fill="#F9E7CF">An opinionated reader.</text>'))

    vector = ('<vector xmlns:android="http://schemas.android.com/apk/res/android" '
              'android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">')
    write(BRAND / "ic_launcher_background.xml", vector + f'\n    <path android:pathData="M0,0 H108 V108 H0 Z" android:fillColor="{INK}"/>\n</vector>')
    glyph = " ".join(d for d, _ in paths)
    write(BRAND / "ic_launcher_monochrome.xml", vector +
          '\n    <group android:translateX="31.04" android:translateY="32.16" android:scaleX="0.28" android:scaleY="0.28">' +
          f'\n        <path android:pathData="{glyph}" android:fillColor="#FFFFFFFF"/>\n    </group>\n</vector>')
    layers = "\n".join(f'        "{d}" to Color(0xFF{colour[1:]}),' for d, colour in paths)
    write(BRAND / "AppIconArtwork.kt", 'package io.github.fpqc.doxa.shared.ui\n\nimport androidx.compose.ui.graphics.Color\n\n'
          '// Generated from tools/app-icon/source/doxa.svg.\ninternal object AppIconArtwork {\n'
          '    const val viewportWidth = 164f\n    const val viewportHeight = 156f\n'
          f'    val layers = listOf(\n{layers}\n    )\n}}')

    master = render(BRAND / "doxa-icon.svg", "2048x2048").convert("RGB")
    foreground = render(fg, "1728x1728")
    for density, factor in DENSITIES.items():
        folder = Path(f"mipmap-{density}")
        for name, image in [("ic_launcher", legacy(master, False)), ("ic_launcher_round", legacy(master, True))]:
            export(image, round(48 * factor), PNG / "android" / folder / (name + ".png"))
        export(foreground, round(108 * factor), PNG / "android/adaptive" / folder / "ic_launcher_foreground.png")
    for family, sizes in [("branding", [16, 32, 64, 128, 256, 512]), ("desktop", [16, 24, 32, 48, 64, 128, 256, 512, 1024])]:
        for size in sizes:
            prefix = "icon" if family == "branding" else "doxa"
            export(master, size, PNG / family / f"{prefix}-{size}.png")
    master.save(PNG / "desktop/doxa.ico", sizes=[(s, s) for s in (16, 24, 32, 48, 64, 128, 256)])
    master.resize((1024, 1024), Image.Resampling.LANCZOS).save(PNG / "desktop/doxa.icns")
    for name, size in [("play-store-512", 512), ("app-store-1024", 1024)]:
        export(master, size, PNG / "store" / (name + ".png"))
    for slot in json.loads((IOS / "Contents.json").read_text())["images"]:
        if "filename" in slot:
            size = float(slot["size"].split("x")[0]) * int(slot["scale"].rstrip("x"))
            export(master, round(size), PNG / "ios" / slot["filename"])

    if deploy:
        for path in (PNG / "android").rglob("*.png"):
            shutil.copyfile(path, ANDROID / path.parent.name / path.name)
        for path in (PNG / "ios").glob("*.png"):
            shutil.copyfile(path, IOS / path.name)
        for name in ("ic_launcher_background.xml", "ic_launcher_monochrome.xml"):
            shutil.copyfile(BRAND / name, ANDROID / "drawable" / name)
        shutil.copyfile(BRAND / "AppIconArtwork.kt", SHARED / "AppIconArtwork.kt")
        for name in ("doxa.ico", "doxa.icns", "doxa-512.png"):
            shutil.copyfile(PNG / "desktop" / name, DESKTOP / name)
        for target in (STORE / "icon.png", ROOT / "app/src/main/ic_launcher-playstore.png"):
            shutil.copyfile(PNG / "store/play-store-512.png", target)
        render(banner, "1024x500").convert("RGB").save(STORE / "featureGraphic.png")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deploy", action="store_true", help="also update platform resources")
    generate(parser.parse_args().deploy)
