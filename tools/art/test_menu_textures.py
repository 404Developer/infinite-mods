"""Compare authored Infinite menu pixels with the actual assembled jars."""

from io import BytesIO
from pathlib import Path
import unittest
from zipfile import ZipFile

import numpy as np
from PIL import Image


ROOT = Path(__file__).resolve().parents[2]
PAGES = "Common/UI/Custom/Pages/Infinite"


def pixels(file):
    with Image.open(file) as image:
        return np.asarray(image.convert("RGBA"))


class MenuTextureTest(unittest.TestCase):
    def test_packed_densities(self):
        compacted = retained = 0
        for project in sorted((ROOT / "mods").iterdir()):
            resources = project / "src/main/resources"
            pages = resources / PAGES
            sources = sorted(pages.rglob("*@2x.png"))
            if not sources:
                continue
            jars = list((project / "build/libs").glob("Infinite-*-[0-9]*.jar"))
            self.assertTrue(jars, f"Build :{project.name}:jar first")
            with ZipFile(max(jars, key=lambda path: path.stat().st_mtime)) as jar:
                paths = set(jar.namelist())
                for source in sources:
                    name = source.relative_to(resources).as_posix()
                    normal = name.removesuffix("@2x.png") + ".png"
                    with self.subTest(image=name):
                        original = pixels(source)
                        h, w, _ = original.shape
                        if (resources / normal).exists():
                            self.assertEqual(jar.read(normal), (resources / normal).read_bytes())
                        elif h % 2 == 0 and w % 2 == 0:
                            # Compare RGBA at all four subpixels, including transparent areas.
                            first = original[::2, ::2]
                            if all(np.array_equal(first, original[y::2, x::2])
                                   for y, x in ((0, 1), (1, 0), (1, 1))):
                                self.assertNotIn(name, paths)
                                self.assertIn(normal, paths)
                                self.assertTrue(np.array_equal(first, pixels(BytesIO(jar.read(normal)))))
                                compacted += 1
                                continue
                            self.assertNotIn(normal, paths)
                        self.assertEqual(jar.read(name), source.read_bytes())
                        retained += 1
        self.assertGreater(compacted, 0)
        self.assertGreater(retained, 0)


if __name__ == "__main__":
    unittest.main()
