import io
import os
import sys
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

import extractor_core  # noqa: E402
from extractor_core import ExtractionError, Limits  # noqa: E402


def has(module):
    try:
        __import__(module)
        return True
    except ImportError:
        return False


class FakeOcr:
    """OCR giả: ghi lại số lần gọi, trả về chữ cố định."""

    def __init__(self, available=True, text="Chu nhan dang tu anh", rotation=0):
        self.available = available
        self.languages = "vie+eng"
        self.calls = 0
        self.text = text
        self._rotation = rotation

    def installed_languages(self):
        return ["eng", "vie"] if self.available else []

    def read(self, image):
        self.calls += 1
        return self.text

    def rotation(self, image):
        return self._rotation


@unittest.skipUnless(has("fitz") and has("PIL"), "cần PyMuPDF và Pillow")
class PdfTest(unittest.TestCase):
    def make_pdf(self, pages):
        import fitz
        document = fitz.open()
        for text in pages:
            page = document.new_page()
            if text:
                page.insert_text((72, 72), text)
        data = document.tobytes()
        document.close()
        return data

    def test_ocr_runs_only_on_pages_without_text(self):
        data = self.make_pdf(["Chuong 1: Ngan xep va hang doi trong cau truc du lieu", "", "Chuong 3: Do thi va cay khung nho nhat"])
        ocr = FakeOcr()
        result = extractor_core.extract("giao-trinh.pdf", data, Limits(), ocr)
        self.assertEqual(1, ocr.calls, "Chỉ trang 2 (không có chữ) được OCR")
        self.assertEqual([1, 2, 3], [page["page"] for page in result["pages"]])
        self.assertEqual([False, True, False], [page["ocr"] for page in result["pages"]])
        self.assertEqual(1, result["ocrPages"])
        self.assertEqual("OCR", result["analysis"])
        self.assertIn("Ngan xep", result["text"])

    def test_without_ocr_scanned_pages_are_reported_not_invented(self):
        data = self.make_pdf([""])
        with self.assertRaises(ExtractionError) as raised:
            extractor_core.extract("scan.pdf", data, Limits(), FakeOcr(available=False))
        self.assertEqual("NO_TEXT", raised.exception.code)
        self.assertIn("chưa cài OCR", str(raised.exception))

    def test_mixed_pdf_without_ocr_warns_about_unread_scanned_pages(self):
        data = self.make_pdf(["", "Trang co chu day du de khong can OCR nua"])
        result = extractor_core.extract("tron.pdf", data, Limits(), FakeOcr(available=False))
        self.assertTrue(result["truncated"])
        self.assertTrue(any("chưa cài OCR" in warning for warning in result["warnings"]), result["warnings"])

    def test_page_and_ocr_limits(self):
        data = self.make_pdf(["", "", "", "Trang co chu day du de khong can OCR nua"])
        ocr = FakeOcr()
        result = extractor_core.extract("x.pdf", data, Limits(max_pages=3, max_ocr_pages=2), ocr)
        self.assertEqual(2, ocr.calls)
        self.assertEqual(3, len(result["pages"]))
        self.assertEqual(4, result["pageCount"])
        self.assertTrue(result["truncated"])
        self.assertTrue(any("trang" in warning for warning in result["warnings"]))

    def test_broken_pdf(self):
        with self.assertRaises(ExtractionError):
            extractor_core.extract("hong.pdf", b"%PDF-1.4 not really", Limits(), FakeOcr())


@unittest.skipUnless(has("pptx"), "cần python-pptx")
class PptxTest(unittest.TestCase):
    def test_slides_become_pages_with_notes(self):
        from pptx import Presentation
        from pptx.util import Inches
        presentation = Presentation()
        for index in range(2):
            slide = presentation.slides.add_slide(presentation.slide_layouts[5])
            slide.shapes.title.text = "Slide %d: Hang doi" % (index + 1)
            slide.notes_slide.notes_text_frame.text = "Ghi chu slide %d" % (index + 1)
            table = slide.shapes.add_table(2, 2, Inches(1), Inches(2), Inches(4), Inches(1)).table
            table.cell(0, 0).text = "Thao tac"
            table.cell(0, 1).text = "Do phuc tap"
        buffer = io.BytesIO()
        presentation.save(buffer)
        result = extractor_core.extract("slide.pptx", buffer.getvalue(), Limits(), FakeOcr())
        self.assertEqual([1, 2], [page["page"] for page in result["pages"]])
        self.assertIn("Slide 2: Hang doi", result["pages"][1]["text"])
        self.assertIn("Ghi chú: Ghi chu slide 1", result["pages"][0]["text"])
        self.assertIn("Thao tac | Do phuc tap", result["text"])


@unittest.skipUnless(has("openpyxl"), "cần openpyxl")
class XlsxTest(unittest.TestCase):
    def test_sheets_and_cell_limit(self):
        from openpyxl import Workbook
        workbook = Workbook()
        sheet = workbook.active
        sheet.title = "Diem"
        for row in range(1, 101):
            sheet.append(["SV%03d" % row, row % 10])
        workbook.create_sheet("Trong")
        buffer = io.BytesIO()
        workbook.save(buffer)
        result = extractor_core.extract("diem.xlsx", buffer.getvalue(), Limits(), FakeOcr())
        self.assertIn("Trang tính: Diem", result["text"])
        self.assertIn("SV100 | 0", result["text"])
        limited = extractor_core.extract("diem.xlsx", buffer.getvalue(), Limits(max_cells=20), FakeOcr())
        self.assertTrue(limited["truncated"])
        self.assertNotIn("SV050", limited["text"])


@unittest.skipUnless(has("PIL"), "cần Pillow")
class ImageTest(unittest.TestCase):
    def png(self, size=(400, 200)):
        from PIL import Image
        buffer = io.BytesIO()
        Image.new("RGB", size, "white").save(buffer, format="PNG")
        return buffer.getvalue()

    def test_image_ocr_with_rotation(self):
        ocr = FakeOcr(rotation=90)
        result = extractor_core.extract("bai-tap.png", self.png(), Limits(), ocr)
        self.assertEqual(1, ocr.calls)
        self.assertEqual("OCR", result["analysis"])
        self.assertTrue(result["pages"][0]["ocr"])
        self.assertTrue(any("xoay 90" in warning for warning in result["warnings"]))

    def test_image_needs_ocr_and_size_is_bounded(self):
        with self.assertRaises(ExtractionError) as raised:
            extractor_core.extract("a.png", self.png(), Limits(), FakeOcr(available=False))
        self.assertEqual("OCR_UNAVAILABLE", raised.exception.code)
        self.assertEqual(503, raised.exception.status)
        with self.assertRaises(ExtractionError) as big:
            extractor_core.extract("a.png", self.png((3000, 3000)), Limits(max_image_pixels=1_000_000), FakeOcr())
        self.assertEqual("IMAGE_TOO_LARGE", big.exception.code)

    def test_fake_image(self):
        with self.assertRaises(ExtractionError):
            extractor_core.extract("a.jpg", b"not an image", Limits(), FakeOcr())


class TextAndFormatTest(unittest.TestCase):
    def test_utf8_text_and_code(self):
        result = extractor_core.extract("Main.java", "\ufeffclass Main { /* Xin chào */ }".encode("utf-8"),
                                        Limits(), FakeOcr())
        self.assertIn("Xin chào", result["text"])
        self.assertEqual("CODE", result["group"])
        self.assertEqual("FILE", result["analysis"])

    def test_rejects_non_utf8_binary_and_unknown(self):
        for name, data, code in [("a.txt", b"caf\xe9", "NOT_UTF8"), ("a.csv", b"a\x00b", "NOT_TEXT"),
                                 ("a.exe", b"MZ", "UNSUPPORTED_FORMAT"), ("a.txt", b"", "EMPTY_FILE"),
                                 ("a.md", b"   \n ", "NO_TEXT")]:
            with self.assertRaises(ExtractionError, msg=name) as raised:
                extractor_core.extract(name, data, Limits(), FakeOcr())
            self.assertEqual(code, raised.exception.code, name)

    def test_character_limit(self):
        result = extractor_core.extract("a.txt", ("x" * 5000).encode(), Limits(max_chars=1000), FakeOcr())
        self.assertEqual(1000, result["characters"])
        self.assertTrue(result["truncated"])

    def test_legacy_office_without_libreoffice(self):
        with self.assertRaises(ExtractionError) as raised:
            extractor_core.extract("cu.doc", b"\xd0\xcf\x11\xe0", Limits(), FakeOcr(), libreoffice="")
        self.assertEqual("LIBREOFFICE_UNAVAILABLE", raised.exception.code)

    def test_capabilities_only_list_readable_formats(self):
        caps = extractor_core.capabilities(FakeOcr(available=False))
        self.assertFalse(caps["ocr"]["available"])
        self.assertNotIn("png", caps["formats"])
        self.assertIn("pdf", caps["formats"])
        caps = extractor_core.capabilities(FakeOcr(available=True))
        self.assertIn("png", caps["formats"])
        self.assertEqual(["eng", "vie"], caps["ocr"]["languages"])


if __name__ == "__main__":
    unittest.main()
