"""
Builds the README images in docs/images from raw screenshots.

    1. Phone screens:  gradlew :app:testDebugUnitTest --tests "*ScreenshotsTest*"   (writes android/app/build/screenshots)
       The renderer needs Linux, macOS or Windows x64 (Robolectric native graphics).
    2. Server window:  python server/VibeCouchpadServer.pyw --demo, capture it as android/app/build/screenshots/server.png
    3. python tools/make_readme_images.py      (needs Pillow; uses Windows' Segoe UI fonts)
"""
import importlib.machinery
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RAW = os.path.join(ROOT, "android", "app", "build", "screenshots")
OUT = os.path.join(ROOT, "docs", "images")
FONTS = os.path.join(os.environ.get("WINDIR", r"C:\Windows"), "Fonts")

BG = (20, 18, 28)
FG = (237, 234, 247)
DIM = (160, 155, 180)
ACCENT = (124, 92, 255)
BEZEL = (36, 33, 48)


def font(name, size):
    return ImageFont.truetype(os.path.join(FONTS, name), size)


def rounded_mask(size, radius, ss=4):
    w, h = size
    m = Image.new("L", (w * ss, h * ss), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, w * ss - 1, h * ss - 1), radius * ss, fill=255)
    return m.resize(size, Image.LANCZOS)


def with_shadow(img, pad=70, blur=34, offset=22, alpha=150):
    w, h = img.size
    canvas = Image.new("RGBA", (w + pad * 2, h + pad * 2), (0, 0, 0, 0))
    shadow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    a = img.getchannel("A").point(lambda v: v * alpha // 255)
    shadow.paste((8, 6, 16, 255), (pad, pad + offset), a)
    shadow = shadow.filter(ImageFilter.GaussianBlur(blur))
    canvas.alpha_composite(shadow)
    canvas.alpha_composite(img, (pad, pad))
    return canvas


def status_bar(width, height=56):
    bar = Image.new("RGBA", (width, height), BG + (255,))
    d = ImageDraw.Draw(bar)
    d.text((44, height // 2), "20:24", font=font("seguisb.ttf", 26), fill=FG, anchor="lm")
    x, cy = width - 44, height // 2
    d.rounded_rectangle((x - 44, cy - 12, x - 4, cy + 12), 5, outline=FG, width=3)   # battery
    d.rounded_rectangle((x - 39, cy - 7, x - 14, cy + 7), 2, fill=FG)
    d.rectangle((x - 3, cy - 5, x, cy + 5), fill=FG)
    wx = x - 82                                                                      # Wi-Fi
    for i, r in enumerate((24, 16, 8)):
        d.pieslice((wx - r, cy + 10 - r, wx + r, cy + 10 + r), 225, 315, fill=FG if i else FG)
        if r > 8:
            rr = r - 4
            d.pieslice((wx - rr, cy + 10 - rr, wx + rr, cy + 10 + rr), 225, 315, fill=BG)
    return bar


def phone(name, status=True):
    shot = Image.open(os.path.join(RAW, name)).convert("RGBA")
    if status:
        sb = status_bar(shot.width)
        full = Image.new("RGBA", (shot.width, shot.height + sb.height), BG + (255,))
        full.paste(sb, (0, 0))
        full.paste(shot, (0, sb.height))
        shot = full
    radius, bez = 70, 18
    screen = Image.new("RGBA", shot.size, (0, 0, 0, 0))
    screen.paste(shot, (0, 0), rounded_mask(shot.size, radius))
    w, h = shot.width + bez * 2, shot.height + bez * 2
    ss = 4
    big = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    ImageDraw.Draw(big).rounded_rectangle((0, 0, w * ss - 1, h * ss - 1), (radius + bez) * ss,
                                          fill=BEZEL + (255,), outline=(70, 64, 92, 255), width=3 * ss)
    body = big.resize((w, h), Image.LANCZOS)
    body.alpha_composite(screen, (bez, bez))
    return body


def window(name):
    shot = Image.open(os.path.join(RAW, name)).convert("RGBA")
    out = Image.new("RGBA", shot.size, (0, 0, 0, 0))
    out.paste(shot, (0, 0), rounded_mask(shot.size, 16))
    return out


def save(img, name, width=None):
    if width and img.width != width:
        img = img.resize((width, round(img.height * width / img.width)), Image.LANCZOS)
    img.save(os.path.join(OUT, name), optimize=True)
    print("wrote docs/images/" + name, img.size)


def logo(size):
    import importlib.util
    import io
    loader = importlib.machinery.SourceFileLoader("cpv_server", os.path.join(ROOT, "server", "VibeCouchpadServer.pyw"))
    spec = importlib.util.spec_from_loader("cpv_server", loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return Image.open(io.BytesIO(mod.icon_png(size))).convert("RGBA")


def hero(touchpad, keyboard):
    W, H = 2000, 900
    img = Image.new("RGBA", (W, H), BG + (255,))
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse((1050, -250, 2250, 950), fill=(124, 92, 255, 90))
    gd.ellipse((-400, 500, 700, 1300), fill=(80, 210, 140, 28))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(160)))
    d = ImageDraw.Draw(img)

    lg = logo(128)
    img.alpha_composite(lg, (110, 150))
    title = font("segoeuib.ttf", 128)
    d.text((102, 300), "Vibe", font=title, fill=ACCENT)
    d.text((102 + d.textlength("Vibe", font=title), 300), "Couchpad", font=title, fill=FG)
    sub = font("segoeui.ttf", 38)
    d.text((112, 488), "Your Android phone becomes a keyboard and", font=sub, fill=DIM)
    d.text((112, 538), "touchpad for your Windows PC, over Wi-Fi.", font=sub, fill=DIM)

    pill_font = font("seguisb.ttf", 26)
    x, y = 112, 650
    for label in ("Touchpad gestures", "Full PC keyboard", "Free & open source"):
        w = d.textlength(label, font=pill_font) + 48
        d.rounded_rectangle((x, y, x + w, y + 58), 29, fill=(36, 33, 48), outline=(64, 58, 86), width=2)
        d.text((x + w / 2, y + 29), label, font=pill_font, fill=FG, anchor="mm")
        x += w + 14

    def scaled(im, f):
        return with_shadow(im.resize((round(im.width * f), round(im.height * f)), Image.LANCZOS), pad=50, blur=26)
    kb, tp = scaled(keyboard, 0.43), scaled(touchpad, 0.405)
    img.alpha_composite(kb, (W - kb.width + 30, H - kb.height + 30))
    img.alpha_composite(tp, (W - kb.width - 20, -10))
    return img


def main():
    os.makedirs(OUT, exist_ok=True)
    tp = phone("touchpad.png")
    kb = phone("keyboard-landscape.png", status=False)
    save(with_shadow(tp), "touchpad.png", 520)
    save(with_shadow(phone("connect.png")), "connect.png", 520)
    save(with_shadow(phone("settings.png")), "settings.png", 520)
    save(with_shadow(kb), "keyboard-landscape.png", 1100)
    save(with_shadow(window("server.png"), pad=50, blur=26), "server.png", 620)
    save(hero(tp, kb), "hero.png", 1600)
    save(logo(256), "logo.png")


if __name__ == "__main__":
    main()
