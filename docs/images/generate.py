"""Generates the README illustrations (mockups, not screenshots). Needs Pillow.

    python3 docs/images/generate.py
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = Path(__file__).parent
S = 2  # supersampling factor
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

ACCENT = (61, 123, 247)
RED = (229, 72, 77)
KB_BG = (31, 35, 40)
KB_KEY = (53, 59, 67)
KB_TEXT = (232, 234, 237)
KB_DIM = (170, 176, 184)
WHITE = (255, 255, 255)


def f(size, bold=False):
    return ImageFont.truetype(BOLD if bold else FONT, int(size * S))


class Canvas:
    """Draws in logical pixels on a supersampled image."""

    def __init__(self, w, h, bg=(0, 0, 0)):
        self.w, self.h = w, h
        self.img = Image.new("RGBA" if len(bg) == 4 else "RGB", (w * S, h * S), bg)
        self.d = ImageDraw.Draw(self.img)

    def s(self, *v):
        return [x * S for x in v]

    def rect(self, x0, y0, x1, y1, fill, r=0, outline=None, width=0):
        self.d.rounded_rectangle(self.s(x0, y0, x1, y1), radius=r * S, fill=fill,
                                 outline=outline, width=int(width * S))

    def circle(self, cx, cy, r, fill):
        self.d.ellipse(self.s(cx - r, cy - r, cx + r, cy + r), fill=fill)

    def text(self, x, y, s, size, fill, bold=False, anchor="la"):
        self.d.text((x * S, y * S), s, font=f(size, bold), fill=fill, anchor=anchor)

    def line(self, pts, fill, width):
        self.d.line([p * S for xy in pts for p in xy], fill=fill, width=int(width * S), joint="curve")

    def mic(self, cx, cy, h, color):
        u = h / 24
        self.rect(cx - 3 * u, cy - 10 * u, cx + 3 * u, cy + 2 * u, color, r=3 * u)
        r = 6.3 * u
        self.d.arc(self.s(cx - r, cy - 1 * u - r, cx + r, cy - 1 * u + r), 0, 180,
                   fill=color, width=int(1.8 * u * S))
        self.rect(cx - 0.9 * u, cy + 5 * u, cx + 0.9 * u, cy + 9.5 * u, color)

    def shadow(self, box, r, blur=18, alpha=110, offset=6):
        x0, y0, x1, y1 = box
        layer = Image.new("L", self.img.size, 0)
        ImageDraw.Draw(layer).rounded_rectangle(self.s(x0, y0 + offset, x1, y1 + offset), radius=r * S, fill=alpha)
        layer = layer.filter(ImageFilter.GaussianBlur(blur * S))
        self.tint((0, 0, 0), layer)

    def tint(self, color, mask):
        """Blends a solid colour through a soft mask (also into transparent areas)."""
        if self.img.mode == "RGBA":
            color = tuple(color) + (255,)
        self.img.paste(color, (0, 0), mask)

    def gradient(self, top, bottom):
        w, h = self.img.size
        for y in range(h):
            t = y / (h - 1)
            c = tuple(int(a + (b - a) * t) for a, b in zip(top, bottom))
            self.d.line([(0, y), (w, y)], fill=c)

    def save(self, name):
        self.img.resize((self.w, self.h), Image.LANCZOS).save(OUT / name, optimize=True)
        print("wrote", OUT / name)


# ---------------------------------------------------------------- banner

def banner():
    c = Canvas(1280, 640)
    c.gradient((14, 18, 26), (24, 34, 54))
    # glow + mic bubble
    glow = Image.new("L", c.img.size, 0)
    ImageDraw.Draw(glow).ellipse(c.s(1000 - 170, 320 - 170, 1000 + 170, 320 + 170), fill=90)
    c.tint(ACCENT, glow.filter(ImageFilter.GaussianBlur(60 * S)))
    for i, r in enumerate((150, 190, 230)):
        a = 70 - i * 20
        col = tuple(int(x * a / 100 + y * (100 - a) / 100) for x, y in zip(ACCENT, (20, 28, 44)))
        c.d.ellipse(c.s(1000 - r, 320 - r, 1000 + r, 320 + r), outline=col, width=3 * S)
    c.circle(1000, 320, 110, ACCENT)
    c.mic(1000, 322, 120, WHITE)

    c.text(80, 170, "Voice Dictation", 72, WHITE, bold=True)
    c.text(80, 255, "Keyboard", 72, ACCENT, bold=True)
    c.text(80, 360, "Dictate into any app on Android.", 30, KB_TEXT)
    c.text(80, 402, "Your own API key. No account, no subscription.", 30, KB_DIM)

    x = 80
    for chip in ("Gemini", "OpenRouter", "Groq", "OpenAI", "Self-hosted"):
        w = c.d.textlength(chip, font=f(20)) / S + 32
        c.rect(x, 480, x + w, 520, (36, 46, 66), r=20, outline=(62, 78, 108), width=1.5)
        c.text(x + w / 2, 500, chip, 20, KB_TEXT, anchor="mm")
        x += w + 12
    c.save("banner.png")


# ---------------------------------------------------------------- pipeline

def pipeline():
    c = Canvas(1280, 300, (246, 248, 251))
    steps = [
        ("Speak", "tap the mic, talk,\nstop talking", ACCENT),
        ("Transcribe", "Whisper or Gemini\nat your provider", (124, 92, 230)),
        ("Clean up", "optional LLM: punctuation,\ncommands, formatting", (20, 160, 120)),
        ("Insert", "text lands at the\ncursor, in any app", (230, 140, 30)),
    ]
    w, gap, top = 284, 30, 60
    x = (1280 - (4 * w + 3 * gap)) / 2
    for i, (title, sub, col) in enumerate(steps):
        c.shadow((x, top, x + w, top + 180), 22, blur=10, alpha=40, offset=4)
        c.rect(x, top, x + w, top + 180, WHITE, r=22)
        c.circle(x + 46, top + 50, 24, col)
        c.text(x + 46, top + 51, str(i + 1), 22, WHITE, bold=True, anchor="mm")
        c.text(x + 84, top + 51, title, 26, (25, 30, 38), bold=True, anchor="lm")
        for j, ln in enumerate(sub.split("\n")):
            c.text(x + 24, top + 104 + j * 30, ln, 18, (90, 98, 110))
        if i < 3:
            ax = x + w + 5
            c.line([(ax, top + 90), (ax + gap - 18, top + 90)], (160, 168, 180), 4)
            c.d.polygon(c.s(ax + gap - 20, top + 81, ax + gap - 10, top + 90, ax + gap - 20, top + 99), fill=(160, 168, 180))
        x += w + gap
    c.save("how-it-works.png")


# ---------------------------------------------------------------- phones

PW, PH = 540, 1110


def phone_frame(c, light=True):
    """Returns the screen box after drawing the bezel and status bar."""
    c.shadow((20, 20, PW - 20, PH - 20), 64, blur=16, alpha=90, offset=10)
    c.rect(20, 20, PW - 20, PH - 20, (18, 20, 24), r=64)
    sx0, sy0, sx1, sy1 = 32, 32, PW - 32, PH - 32
    c.rect(sx0, sy0, sx1, sy1, (250, 250, 252) if light else (16, 18, 22), r=52)
    fg = (30, 30, 34) if light else KB_TEXT
    c.text(sx0 + 44, sy0 + 34, "9:41", 20, fg, bold=True, anchor="lm")
    c.circle((sx0 + sx1) / 2, sy0 + 34, 11, (10, 10, 12))
    for i in range(4):
        h = 6 + i * 3
        c.rect(sx1 - 104 + i * 9, sy0 + 42 - h, sx1 - 98 + i * 9, sy0 + 42, fg, r=1)
    c.rect(sx1 - 64, sy0 + 26, sx1 - 32, sy0 + 42, None, r=4, outline=fg, width=2)
    c.rect(sx1 - 61, sy0 + 29, sx1 - 40, sy0 + 39, fg, r=2)
    return sx0, sy0, sx1, sy1


def nav_bar(c, sx0, sx1, y, dark):
    """Gesture bar with the system's hide-keyboard and switcher buttons (shown while an IME is up)."""
    fg = (200, 204, 210) if dark else (70, 74, 80)
    c.rect((sx0 + sx1) / 2 - 60, y - 3, (sx0 + sx1) / 2 + 60, y + 3, fg, r=3)
    c.line([(sx0 + 40, y - 6), (sx0 + 50, y + 4), (sx0 + 60, y - 6)], fg, 3)
    c.text(sx1 - 50, y, "⌨", 22, fg, anchor="mm")


def chat_header(c, sx0, sy0, sx1, name):
    c.rect(sx0, sy0 + 62, sx1, sy0 + 136, (255, 255, 255))
    c.d.line(c.s(sx0, sy0 + 136, sx1, sy0 + 136), fill=(228, 230, 235), width=S)
    c.line([(sx0 + 34, sy0 + 99), (sx0 + 22, sy0 + 99)], (60, 64, 70), 3)
    c.line([(sx0 + 30, sy0 + 91), (sx0 + 22, sy0 + 99), (sx0 + 30, sy0 + 107)], (60, 64, 70), 3)
    c.circle(sx0 + 72, sy0 + 99, 22, (255, 196, 120))
    c.text(sx0 + 72, sy0 + 100, name[0], 20, (120, 70, 10), bold=True, anchor="mm")
    c.text(sx0 + 106, sy0 + 90, name, 22, (25, 28, 34), bold=True, anchor="lm")
    c.text(sx0 + 106, sy0 + 114, "online", 15, (120, 126, 136), anchor="lm")


def bubble(c, x0, y, text_lines, incoming, sx1):
    fnt = f(19)
    w = max(c.d.textlength(t, font=fnt) for t in text_lines) / S + 36
    h = 22 + 28 * len(text_lines)
    if incoming:
        bx0, fill, fg = x0, (236, 238, 242), (30, 32, 38)
    else:
        bx0, fill, fg = sx1 - 20 - w, ACCENT, WHITE
    c.rect(bx0, y, bx0 + w, y + h, fill, r=20)
    for i, t in enumerate(text_lines):
        c.text(bx0 + 18, y + 14 + i * 28, t, 19, fg)
    return y + h + 14


def keyboard_phone():
    c = Canvas(PW, PH, (0, 0, 0, 0))
    sx0, sy0, sx1, sy1 = phone_frame(c)
    chat_header(c, sx0, sy0, sx1, "Sam")
    y = sy0 + 160
    y = bubble(c, sx0 + 20, y, ["Are we still on for Friday?"], True, sx1)
    y = bubble(c, sx0 + 20, y, ["Yes! Friday works."], False, sx1)
    y = bubble(c, sx0 + 20, y, ["Great, can you bring the", "budget numbers?"], True, sx1)

    kb_top = sy1 - 300
    # compose field
    fy = kb_top - 92
    c.rect(sx0 + 16, fy, sx1 - 76, fy + 74, (240, 242, 246), r=24)
    c.text(sx0 + 34, fy + 22, "Sure. I'll bring the slides and", 18, (30, 32, 38))
    c.text(sx0 + 34, fy + 46, "the budget, see you then.", 18, (30, 32, 38))
    cx = sx0 + 34 + c.d.textlength("the budget, see you then.", font=f(18)) / S + 3
    c.rect(cx, fy + 44, cx + 2, fy + 68, ACCENT)
    c.circle(sx1 - 44, fy + 37, 26, ACCENT)
    c.d.polygon(c.s(sx1 - 54, fy + 25, sx1 - 32, fy + 37, sx1 - 54, fy + 49), fill=WHITE)

    # our keyboard
    c.d.rounded_rectangle(c.s(sx0, kb_top, sx1, sy1), radius=52 * S, fill=KB_BG, corners=(False, False, True, True))
    c.text(sx0 + 26, kb_top + 34, "Listening… tap to stop", 17, KB_DIM, anchor="lm")
    c.text(sx1 - 92, kb_top + 34, "Clean up", 17, KB_TEXT, anchor="rm")
    c.rect(sx1 - 78, kb_top + 22, sx1 - 30, kb_top + 46, (120, 160, 250), r=12)
    c.circle(sx1 - 42, kb_top + 34, 14, ACCENT)

    ky = kb_top + 120
    keys = [(sx0 + 22, "⌨"), (sx0 + 92, "⚙"), (sx1 - 152, "⌫"), (sx1 - 82, "↵")]
    for kx, glyph in keys:
        c.rect(kx, ky - 30, kx + 60, ky + 30, KB_KEY, r=14)
        c.text(kx + 30, ky + 1, glyph, 24, KB_TEXT, anchor="mm")
    mx = (sx0 + sx1) / 2
    glow = Image.new("L", c.img.size, 0)
    ImageDraw.Draw(glow).ellipse(c.s(mx - 62, ky - 62, mx + 62, ky + 62), fill=110)
    c.tint(RED, glow.filter(ImageFilter.GaussianBlur(14 * S)))
    c.circle(mx, ky, 44, RED)
    c.rect(mx - 13, ky - 13, mx + 13, ky + 13, WHITE, r=4)
    nav_bar(c, sx0, sx1, sy1 - 40, dark=True)
    c.save("keyboard.png")


def floating_phone():
    c = Canvas(PW, PH, (0, 0, 0, 0))
    sx0, sy0, sx1, sy1 = phone_frame(c)
    # email compose
    c.text(sx0 + 24, sy0 + 96, "New message", 24, (25, 28, 34), bold=True, anchor="lm")
    rows = [("To", "team@example.com"), ("Subject", "Trip notes")]
    y = sy0 + 140
    for k, v in rows:
        c.text(sx0 + 24, y, k, 18, (120, 126, 136), anchor="lm")
        c.text(sx0 + 120, y, v, 18, (30, 32, 38), anchor="lm")
        c.d.line(c.s(sx0 + 20, y + 26, sx1 - 20, y + 26), fill=(230, 232, 236), width=S)
        y += 54
    body = ["Hi all,", "", "Flights are booked for the 14th.", "Bring your passport and a", "charger. "]
    y += 8
    for ln in body:
        c.text(sx0 + 24, y, ln, 18, (30, 32, 38))
        y += 30
    cx = sx0 + 24 + c.d.textlength("charger. ", font=f(18)) / S
    c.rect(cx, y - 32, cx + 2, y - 6, ACCENT)

    # a regular (third-party) keyboard
    kb_top = sy1 - 330
    c.d.rounded_rectangle(c.s(sx0, kb_top, sx1, sy1), radius=52 * S, fill=(232, 234, 238), corners=(False, False, True, True))
    rows = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
    kw, kh, gx = 40.5, 50, 6
    ky = kb_top + 22
    for i, row in enumerate(rows):
        total = len(row) * kw + (len(row) - 1) * gx
        x = (sx0 + sx1) / 2 - total / 2
        for ch in row:
            c.rect(x, ky, x + kw, ky + kh, WHITE, r=8)
            c.text(x + kw / 2, ky + kh / 2, ch, 20, (40, 42, 48), anchor="mm")
            x += kw + gx
        ky += kh + 12
    c.rect(sx0 + 70, ky, sx1 - 70, ky + kh, WHITE, r=8)
    c.rect(sx0 + 12, ky, sx0 + 62, ky + kh, (200, 204, 212), r=8)
    c.text(sx0 + 37, ky + kh / 2, "?123", 14, (40, 42, 48), anchor="mm")
    c.rect(sx1 - 62, ky, sx1 - 12, ky + kh, (200, 204, 212), r=8)
    c.text(sx1 - 37, ky + kh / 2, "↵", 20, (40, 42, 48), anchor="mm")
    nav_bar(c, sx0, sx1, sy1 - 22, dark=False)

    # the floating mic bubble
    bx, by, br = sx1 - 52, kb_top - 42, 30
    c.shadow((bx - br, by - br, bx + br, by + br), br, blur=8, alpha=120, offset=4)
    c.circle(bx, by, br, ACCENT)
    c.mic(bx, by + 1, 32, WHITE)
    # callout
    tx1 = bx - br - 14
    c.rect(tx1 - 196, by - 22, tx1, by + 22, (25, 28, 34), r=22)
    c.text(tx1 - 98, by, "Tap to dictate", 17, WHITE, anchor="mm")
    c.d.polygon(c.s(tx1, by - 7, tx1 + 9, by, tx1, by + 7), fill=(25, 28, 34))
    c.save("floating-mic.png")


if __name__ == "__main__":
    banner()
    pipeline()
    keyboard_phone()
    floating_phone()
