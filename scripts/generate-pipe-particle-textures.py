#!/usr/bin/env python3
"""Generate opaque terrain-particle swatches from original pipe artwork (requires Pillow)."""
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1] / 'source-shared/src/main/resources/assets/buildcrafttransport/textures'
for source in sorted((ROOT / 'pipes').rglob('*.png')):
    with Image.open(source) as image:
        image = image.convert('RGBA')
        pixels = image.load()
        opaque = [(x, y) for y in range(image.height) for x in range(image.width) if pixels[x, y][3] >= 128]
        if not opaque:
            opaque = [(x, y) for y in range(image.height) for x in range(image.width) if pixels[x, y][3] > 0]
        if not opaque:
            continue
        result = Image.new('RGB', image.size)
        for y in range(image.height):
            for x in range(image.width):
                point = (x, y) if pixels[x, y][3] >= 128 else min(opaque, key=lambda p: (p[0]-x)**2+(p[1]-y)**2)
                result.putpixel((x, y), pixels[point][:3])
        dest = ROOT / 'pipe_particles' / source.relative_to(ROOT / 'pipes')
        dest.parent.mkdir(parents=True, exist_ok=True)
        result.resize((16, 16), Image.Resampling.NEAREST).save(dest, optimize=True)
