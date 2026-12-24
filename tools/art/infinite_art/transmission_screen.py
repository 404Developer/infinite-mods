"""Network reserve, delivery rate and span selector for pole and terminal."""
from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .drone_screen import key
from .field_screen import button
from .instrument_screen import PAGES, WORDS, write_page
from .model import save_png
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import paste, save
from .service_screen import AQUA, GOLD, GREEN, base, beacon, caption, chase, essentials, painted
from .solar_screen import glass, plate

NAME = "Circuitry_Transmission_Pole"


def header(frame):
    img = base()
    for x in (29, 157):
        paste(img, plate(16, 23, DEEP_TEAL, cut=3), x+1, 17)
        paste(img, plate(10, 23, PEARL, cut=3), x+4, 16)
        for y in (20, 26, 32):
            paste(img, plate(16, 4, FRAME, cut=1), x+1, y)
        paste(img, plate(38, 7, FRAME, cut=2), x-10, 12)
        for dx in (-7, 13):
            paste(img, plate(12, 5, AMBER, cut=2), x+dx, 8)
            beacon(img, x+dx, 4, EMERALD, frame and (frame + x//14) % 8 < 4)
    for offset in (0, 8):
        for step in range(109):
            y = 11 + offset + round(9*step*(108-step)/2916)
            x = 48 + step
            highlight = frame and (step - 7*frame + 4*offset) % 112 < 9
            px.rect(img, EMERALD if highlight else FRAME, 3 if highlight else 2, x, y, x, y+1)
    chase(img, frame, bool(frame))
    return painted(img)


def panel(img):
    paste(img, glass(107, 68), 34, 55)
    px.rect(img, DEEP_TEAL, 2, 42, 99, 133, 99)


def save_all(pages):
    folder = pages / NAME
    body = machine.front(None, panel, display_at=(145, 55, 265, 122))
    paste(body, glass(288, 19), 6, 185)
    controls = []
    for i in range(7):
        x = machine.digit_x(i, 7, 154)
        controls.append(f"$M.@Digit #Digit{i+1} {{ @Left = {x*2}; }}")
        if i in (1, 4):
            comma = "Comma2" if i == 1 else "Comma"
            controls.append(f"$M.@Comma #{comma} {{ @Left = {(x-5)*2}; }}")
    for row in essentials():
        if "@Digit" not in row and "@Comma" not in row:
            controls.append(row.replace(WORDS+"machine.in", WORDS+"line.sites").replace(
                WORDS+"machine.used", WORDS+"line.spans"))
    controls.extend([
        caption("Reserve", "line.charge", 38, 59, 99, AQUA),
        label("Total", 38, 73, 99, 12, 17, GREEN),
        label("Limit", 38, 85, 99, 12, 14, AQUA),
        caption("Delivery", "line.sent", 38, 104, 35, GOLD),
        label("Sent", 75, 104, 62, 12, 14, GOLD),
        label("Peer", 34, 189, 119, 12, 14, AQUA),
        caption("Hint", "line.zipline", 179, 189, 110, GOLD, 11),
    ])
    for field, x, step in (("Previous", 11, -1), ("Next", 155, 1)):
        for look in machine.LOOKS:
            save(key(20, look, step), folder / f"{field}{look}@2x.png")
        controls.append(button(NAME, field, (x, 186, 20, 17), []))
    # The layout magnifies each painted pixel twice. Store the source resolution in the shared atlas.
    write_page(pages, NAME, "line", header, body, controls, save_frame=save_png)


if __name__ == "__main__":
    save_all(PAGES)
