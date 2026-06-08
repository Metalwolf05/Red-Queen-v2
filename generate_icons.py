"""Generate launcher icon PNGs for all Android mipmap density buckets.
Creates a Red Queen-themed hexagon icon: dark background, red outer hex, black inner hex, white "RQ" text."""

import math
import struct
import zlib
import os

def create_png(width, height, pixels):
    """Create a PNG file from raw RGBA pixel data."""
    def make_chunk(chunk_type, data):
        chunk = chunk_type + data
        return struct.pack('>I', len(data)) + chunk + struct.pack('>I', zlib.crc32(chunk) & 0xffffffff)

    # PNG signature
    sig = b'\x89PNG\r\n\x1a\n'
    # IHDR
    ihdr_data = struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0)  # 8-bit RGBA
    ihdr = make_chunk(b'IHDR', ihdr_data)

    # IDAT - raw pixel data with filter byte 0 per row
    raw = b''
    for y in range(height):
        raw += b'\x00'  # filter: none
        for x in range(width):
            r, g, b, a = pixels[y * width + x]
            raw += struct.pack('BBBB', r, g, b, a)
    idat = make_chunk(b'IDAT', zlib.compress(raw))

    # IEND
    iend = make_chunk(b'IEND', b'')

    return sig + ihdr + idat + iend


def blend_over(fg, bg):
    """Alpha-blend fg (RGBA) over bg (RGBA). Returns RGBA."""
    fa = fg[3] / 255.0
    ba = bg[3] / 255.0
    ao = fa + ba * (1 - fa)
    if ao == 0:
        return (0, 0, 0, 0)
    ro = int((fg[0] * fa + bg[0] * ba * (1 - fa)) / ao)
    go = int((fg[1] * fa + bg[1] * ba * (1 - fa)) / ao)
    bo = int((fg[2] * fa + bg[2] * ba * (1 - fa)) / ao)
    return (ro, go, bo, int(ao * 255))


def draw_hexagon(cx, cy, r):
    """Return list of (x, y) points for a flat-top hexagon centered at (cx, cy) with radius r."""
    points = []
    for i in range(6):
        angle = math.pi / 6 + i * math.pi / 3  # start at 30° for flat-top
        x = cx + r * math.cos(angle)
        y = cy + r * math.sin(angle)
        points.append((x, y))
    return points


def point_in_polygon(px, py, poly):
    """Ray casting algorithm to check if point is inside polygon."""
    n = len(poly)
    inside = False
    j = n - 1
    for i in range(n):
        xi, yi = poly[i]
        xj, yj = poly[j]
        if ((yi > py) != (yj > py)) and (px < (xj - xi) * (py - yi) / (yj - yi) + xi):
            inside = not inside
        j = i
    return inside


def draw_line(pixels, w, x0, y0, x1, y1, color, thickness=1):
    """Bresenham line with thickness."""
    from math import hypot
    dx = x1 - x0
    dy = y1 - y0
    length = hypot(dx, dy)
    if length < 0.5:
        return
    dx /= length
    dy /= length
    perp_x = -dy
    perp_y = dx
    
    half = (thickness - 1) / 2.0
    for t in range(int(length) + 1):
        px, py = x0 + dx * t, y0 + dy * t
        for s_offset in range(-int(half * 2), int(half * 2) + 1):
            spx = int(px + perp_x * s_offset * 0.5)
            spy = int(py + perp_y * s_offset * 0.5)
            if 0 <= spx < w and 0 <= spy < len(pixels) // w:
                idx = spy * w + spx
                if idx < len(pixels):
                    pixels[idx] = blend_over((*color, 255), pixels[idx])


def draw_letter(pixels, w, h, letter, cx, cy, size, color):
    """Draw a stylized letter at center position."""
    from math import hypot
    # Simple geometric letter drawing
    s = size
    
    if letter == 'R':
        # Vertical stem
        draw_line(pixels, w, cx - s, cy - s, cx - s, cy + s, color, max(1, s // 5))
        # Top bar
        draw_line(pixels, w, cx - s, cy - s, cx + s * 0.6, cy - s, color, max(1, s // 5))
        # Top-right diagonal
        draw_line(pixels, w, cx - s, cy, cx + s * 0.5, cy, color, max(1, s // 6))
        # Diagonal leg
        draw_line(pixels, w, cx - s, cy, cx + s * 0.7, cy + s, color, max(1, s // 5))
        # Right vertical
        draw_line(pixels, w, cx + s * 0.6, cy - s, cx + s * 0.6, cy, color, max(1, s // 6))
        # Bowl curve (approximated)
        draw_line(pixels, w, cx + s * 0.5, cy, cx + s * 0.6, cy, color, max(1, s // 6))
        draw_line(pixels, w, cx - s, cy, cx + s * 0.5, cy, color, max(1, s // 6))
    
    elif letter == 'Q':
        # Circle (approximated with octagon)
        r = s * 0.9
        for angle in range(0, 360, 5):
            rad = math.radians(angle)
            x1 = cx + r * math.cos(rad)
            y1 = cy + r * math.sin(rad) * 0.45  # slightly flattened
            rad2 = math.radians(angle + 5)
            x2 = cx + r * math.cos(rad2)
            y2 = cy + r * math.sin(rad2) * 0.45
            # Draw connected dots along circle
            xi, yi = int(x1), int(y1)
            if 0 <= xi < w and 0 <= yi < h:
                idx = yi * w + xi
                if idx < len(pixels):
                    for dx_ in range(-1, 2):
                        for dy_ in range(-1, 2):
                            ni = (yi + dy_) * w + (xi + dx_)
                            if 0 <= ni < len(pixels):
                                pixels[ni] = blend_over((*color, 255), pixels[ni])
        # Tail
        draw_line(pixels, w, cx + r * 0.7, cy + r * 0.3, cx + r * 0.55, cy + r * 0.5, color, max(1, s // 6))


def generate_icon(size):
    """Generate a Red Queen icon of given size (square)."""
    w, h = size, size
    pixels = [(5, 5, 5, 255)] * (w * h)  # dark background
    
    cx, cy = w / 2, h / 2
    outer_r = size * 0.45
    inner_r = outer_r * 0.72
    
    # Colors
    red = (204, 0, 0)        # #CC0000
    dark = (10, 0, 0)        # #0A0000
    white = (255, 255, 255)  # white for letters
    
    # Outer hexagon
    outer_hex = draw_hexagon(cx, cy, outer_r)
    for y in range(h):
        for x in range(w):
            if point_in_polygon(x, y, outer_hex):
                idx = y * w + x
                pixels[idx] = blend_over(red + (255,), pixels[idx])
    
    # Inner hexagon (dark)
    inner_hex = draw_hexagon(cx, cy, inner_r)
    for y in range(h):
        for x in range(w):
            if point_in_polygon(x, y, inner_hex):
                idx = y * w + x
                pixels[idx] = blend_over(dark + (255,), pixels[idx])
    
    # Draw "RQ" letters
    letter_size = size * 0.18
    draw_letter(pixels, w, h, 'R', cx - letter_size * 1.1, cy, letter_size, white)
    draw_letter(pixels, w, h, 'Q', cx + letter_size * 1.1, cy, letter_size, white)
    
    return pixels


def main():
    base = r'C:\Users\MrAug\Downloads\RedQueenApp\app\src\main\res'
    
    densities = {
        'mipmap-mdpi': 48,
        'mipmap-hdpi': 72,
        'mipmap-xhdpi': 96,
        'mipmap-xxhdpi': 144,
        'mipmap-xxxhdpi': 192,
    }
    
    for folder, size in densities.items():
        dir_path = os.path.join(base, folder)
        os.makedirs(dir_path, exist_ok=True)
        
        pixels = generate_icon(size)
        png_data = create_png(size, size, pixels)
        
        # Write ic_launcher.png
        path = os.path.join(dir_path, 'ic_launcher.png')
        with open(path, 'wb') as f:
            f.write(png_data)
        
        # Also write ic_launcher_round.png (same icon for simplicity)
        round_path = os.path.join(dir_path, 'ic_launcher_round.png')
        with open(round_path, 'wb') as f:
            f.write(png_data)
        
        print(f'Generated {size}x{size}: {path} ({len(png_data)} bytes)')

if __name__ == '__main__':
    main()
