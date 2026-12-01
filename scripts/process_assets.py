#!/usr/bin/env python3
"""Process LibTV raw textures for TuyaOS Launcher (P26 1440x1440)."""
import os
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
RAW = ROOT / "assets/raw"
OUT = ROOT / "assets/processed"
OUT.mkdir(parents=True, exist_ok=True)


def process_wallpaper(src_name: str, dst_name: str):
    p = RAW / src_name
    if not p.exists():
        return
    im = Image.open(p).convert("RGB")
    im = im.resize((1440, 1440), Image.Resampling.LANCZOS)
    im.save(OUT / dst_name, format="WEBP", quality=92, method=6)
    print(f"wallpaper: {dst_name} -> {im.size}")


def process_icon(src_name: str, dst_name: str, size: int = 256, pad_ratio: float = 0.06):
    p = RAW / src_name
    if not p.exists():
        return
    im = Image.open(p).convert("RGBA")
    bbox = im.getbbox()
    if bbox:
        im = im.crop(bbox)
    w, h = im.size
    inner = int(round(size * (1.0 - 2 * pad_ratio)))
    scale = min(inner / w, inner / h)
    nw, nh = max(1, int(round(w * scale))), max(1, int(round(h * scale)))
    im = im.resize((nw, nh), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ox = (size - nw) // 2
    oy = (size - nh) // 2
    canvas.paste(im, (ox, oy), im)
    canvas.save(OUT / dst_name, format="PNG", optimize=True)
    print(f"icon: {dst_name} -> {canvas.size}, bbox={bbox}")


def process_cursor(src_name: str, dst_name: str, size: int = 96):
    """Crop tightly so the top-left arrow tip aligns precisely to hotspot (0, 0)."""
    p = RAW / src_name
    if not p.exists():
        return
    im = Image.open(p).convert("RGBA")
    bbox = im.getbbox()
    if bbox:
        im = im.crop(bbox)
    # Find the pixel closest to top-left corner (minimize x + y among opaque pixels)
    w, h = im.size
    px = im.load()
    best_score = 10**9
    tip_x, tip_y = 0, 0
    for y in range(min(h, h // 2)):
        for x in range(min(w, w // 2)):
            if px[x, y][3] > 128:
                score = x + y
                if score < best_score:
                    best_score = score
                    tip_x, tip_y = x, y
    # Crop from tip so hotspot is at (2, 2) before scaling
    im = im.crop((max(0, tip_x), max(0, tip_y), w, h))
    cw, ch = im.size
    scale = min((size - 2) / cw, (size - 2) / ch)
    nw, nh = max(1, int(round(cw * scale))), max(1, int(round(ch * scale)))
    im = im.resize((nw, nh), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.paste(im, (0, 0), im)
    canvas.save(OUT / dst_name, format="PNG", optimize=True)
    print(f"cursor: {dst_name} -> {canvas.size}, tip=({tip_x},{tip_y}) aligned to (0,0)")


if __name__ == "__main__":
    process_wallpaper("wallpaper_light.png", "wallpaper_light.webp")
    if (RAW / "wallpaper_dark_v2.png").exists():
        process_wallpaper("wallpaper_dark_v2.png", "wallpaper_dark.webp")
    else:
        process_wallpaper("wallpaper_dark.png", "wallpaper_dark.webp")
    process_icon("icon_apps.png", "ic_tuya_apps.png", 256, 0.05)
    process_icon("icon_finder.png", "ic_tuya_finder.png", 256, 0.05)
    process_icon("icon_folder.png", "ic_tuya_folder.png", 256, 0.06)
    process_icon("icon_settings.png", "ic_tuya_settings.png", 256, 0.05)
    process_icon("icon_file.png", "ic_tuya_file.png", 256, 0.06)
    process_cursor("icon_cursor.png", "ic_tuya_cursor.png", 96)
