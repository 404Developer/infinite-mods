"""Item filter drawer and the moving scanner above its nameplate."""

from . import machine_screen as machine, pixel as px
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import box, clear, paste, relief, save, well


def scanner(frame):
    img = clear(300, 20)
    part = machine._piece
    part(img, 65, 14, 170, 6, FRAME)
    for i in range(20):
        x = 72 + 8 * i
        px.rect(img, PEARL, 0, x, 16, x + 3, 17)
    if frame:
        # Two parcels cross the inspection gate in succession. The end housings mask their entry.
        for start in (77, 141):
            x = start + round(64 * (frame - 1) / machine.TOP_FRAMES)
            part(img, x, 4, 14, 10, AMBER, seed=927)
            px.rect(img, PEARL, 3, x + 5, 5, x + 7, 11)
            px.rect(img, FRAME, 1, x + 9, 9, x + 11, 10)
    for x in (64, 206):
        part(img, x, 2, 30, 18, PEARL, 3, 2)
        part(img, x + 4, 6, 22, 10, DEEP_TEAL, 1)
        for j in range(3):
            col = x + 8 + j * 5
            px.rect(img, EMERALD, 3 if frame and (frame // 2) % 3 == j else 1, col, 8, col + 2, 12)
    part(img, 140, 0, 20, 20, FRAME, 2, 2)
    part(img, 144, 2, 12, 18, DEEP_TEAL)
    for i in range(4):
        px.rect(img, EMERALD, 3 if frame and (frame - i) % 4 < 2 else 1, 146, 5 + i * 4, 153, 6 + i * 4)
    return img[:, 22:-22]


def save_all(folder):
    img = machine.front(None, lambda img: None)
    paste(img, machine._plate(232, 128, 911), 34, 55)
    paste(img, well(220, 92, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4)), 40, 59)
    for x in (46, 250):
        for j in range(6):
            px.rect(img, DEEP_TEAL, 2 if j in (1, 4) else 1, x, 74 + j * 10, x + 3, 79 + j * 10)
    save(img, folder / "Front@2x.png")
    save(machine.slot(28, machine=True), folder / "Sample@2x.png")
    for suffix, tone in (("", 2), ("Hovered", 3), ("Pressed", 1)):
        save(relief(box(54, 22, 2), DEEP_TEAL, tone, light=4, dark=0, rim=(FRAME, 0)),
             folder / f"Key{suffix}@2x.png")
    for i in range(machine.TOP_FRAMES + 1):
        save(scanner(i), folder / f"Top{i or 'Idle'}@2x.png")
