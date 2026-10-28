"""Exercise the actual PDF dependency/rendering path without loading OCR models."""
import tempfile
import unittest
from pathlib import Path
import fitz
from worker import PaddleEngine


class PdfRenderingTests(unittest.TestCase):
    def test_pdf_page_selection_and_pixel_rendering(self):
        engine = PaddleEngine.__new__(PaddleEngine)
        rendered = []
        engine._markdown = lambda pixels: rendered.append(pixels.shape) or ["page"]
        with tempfile.TemporaryDirectory() as folder:
            path = str(Path(folder) / "synthetic.pdf")
            with fitz.open() as pdf:
                pdf.new_page()
                pdf.new_page()
                pdf.save(path)
            self.assertEqual(["page"], engine.predict(path, 2, 2))
            self.assertEqual(1, len(rendered))
            self.assertEqual(3, rendered[0][2])
            with self.assertRaisesRegex(ValueError, "INVALID_PAGE_RANGE"):
                engine.predict(path, 3, 3)
