"""Each page's social preview (1200 x 630): its title on the site's dark ground, under the llama's light (D289)."""

from PIL import Image, ImageDraw, ImageFilter, ImageFont

from build import ROOT

W, H = 1200, 630
CANVAS = (11, 11, 12)
INK = (236, 236, 240)
MUTED = (156, 156, 161)
LIGHTS = [((123, 68, 246), (760, -80), 520, 0.75), ((247, 136, 63), (1040, 420), 380, 0.55),
          ((224, 80, 138), (560, 420), 300, 0.35), ((123, 68, 246), (-60, -200), 420, 0.35)]


def _font(name, size, weight):
    font = ImageFont.truetype(str(ROOT / f"demo/designsystem/src/main/res/font/{name}.ttf"), size)
    axes = font.get_variation_axes()
    font.set_variation_by_axes([weight if a.get("name") in (b"Weight", "Weight") else a["default"] for a in axes])
    return font


def _ground():
    small = Image.new("RGB", (W // 4, H // 4), CANVAS)
    for colour, (x, y), r, alpha in LIGHTS:
        layer = Image.new("RGB", small.size, CANVAS)
        ImageDraw.Draw(layer).ellipse([(x - r) / 4, (y - r * 0.85) / 4, (x + r) / 4, (y + r * 0.85) / 4], fill=colour)
        small = Image.blend(small, Image.composite(layer, small, layer.convert("L").point(lambda p: 255 if p > 20 else 0)),
                            alpha)
    return small.filter(ImageFilter.GaussianBlur(28)).resize((W, H), Image.LANCZOS)


def _wrap(draw, text, font, width):
    lines, line = [], ""
    for word in text.split():
        trial = f"{line} {word}".strip()
        if draw.textlength(trial, font=font) <= width or not line:
            line = trial
        else:
            lines.append(line)
            line = word
    lines.append(line)
    return lines


def write(site, out, name_of):
    folder = out / "og"
    folder.mkdir(parents=True, exist_ok=True)
    ground = _ground()
    logo = Image.open(ROOT / "demo/designsystem/src/main/res/drawable-nodpi/logo_llama_glow.webp").convert("RGBA")
    logo = logo.resize((150, 150), Image.LANCZOS)
    brand = _font("figtree", 34, 600)
    small = _font("figtree", 26, 500)
    for page in site.pages:
        img = ground.copy()
        img.paste(logo, (62, 40), logo)
        draw = ImageDraw.Draw(img)
        draw.text((196, 94), "Llama Bro", font=brand, fill=INK)
        size = 72
        while True:
            title = _font("source_serif_4", size, 500)
            lines = _wrap(draw, page.title, title, W - 160)
            if len(lines) <= 3 or size <= 48:
                break
            size -= 6
        y = 250 + (3 - len(lines)) * size * 0.55
        for line in lines[:3]:
            draw.text((80, y), line, font=title, fill=INK)
            y += size * 1.12
        draw.text((80, H - 74), f"Android SDK on llama.cpp  ·  {site.version}", font=small, fill=MUTED)
        img.save(folder / f"{name_of(page)}.png", optimize=True)
