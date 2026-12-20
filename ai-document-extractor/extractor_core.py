"""Trích xuất nội dung tệp cho Nexora AI.

Nguyên tắc:
  * Chỉ nhận định dạng trong formats.py; nội dung phải đúng định dạng (thư viện mở được).
  * Trang PDF đã có chữ thì không OCR; chỉ trang (gần như) không có chữ mới OCR.
  * Ảnh: xoay theo EXIF, thử phát hiện hướng xoay bằng Tesseract OSD, giới hạn số điểm ảnh.
  * DOC/XLS/PPT: chuyển bằng LibreOffice trong thư mục tạm riêng, hồ sơ người dùng riêng, có thời hạn;
    LibreOffice chạy headless không thực thi macro khi chuyển đổi.
  * Mọi giới hạn (số trang, số trang OCR, số ô bảng tính, số ký tự) đều có, kết quả báo rõ phần bị cắt.

Thư viện nặng được import khi cần để phần còn lại vẫn chạy (và test được) khi thiếu một thư viện.
"""

import io
import os
import shutil
import subprocess
import tempfile
import time

import formats


class ExtractionError(Exception):
    """Lỗi người dùng hiểu được; status là mã HTTP trả về."""

    def __init__(self, message, status=422, code="EXTRACT_FAILED"):
        super().__init__(message)
        self.status = status
        self.code = code


class Limits:
    def __init__(self, max_pages=300, max_ocr_pages=60, max_chars=2_000_000, max_cells=200_000,
                 max_image_pixels=60_000_000, ocr_dpi=200, min_text_chars=25, libreoffice_timeout=120,
                 ocr_seconds_budget=240):
        self.max_pages = max_pages
        self.max_ocr_pages = max_ocr_pages
        self.max_chars = max_chars
        self.max_cells = max_cells
        self.max_image_pixels = max_image_pixels
        self.ocr_dpi = ocr_dpi
        self.min_text_chars = min_text_chars
        self.libreoffice_timeout = libreoffice_timeout
        self.ocr_seconds_budget = ocr_seconds_budget

    @staticmethod
    def from_env():
        def number(name, default):
            try:
                return int(os.environ.get(name, default))
            except ValueError:
                return default
        return Limits(
            max_pages=number("EXTRACTOR_MAX_PAGES", 300),
            max_ocr_pages=number("EXTRACTOR_MAX_OCR_PAGES", 60),
            max_chars=number("EXTRACTOR_MAX_CHARS", 2_000_000),
            max_cells=number("EXTRACTOR_MAX_CELLS", 200_000),
            max_image_pixels=number("EXTRACTOR_MAX_IMAGE_PIXELS", 60_000_000),
            ocr_dpi=number("EXTRACTOR_OCR_DPI", 200),
            libreoffice_timeout=number("EXTRACTOR_LIBREOFFICE_TIMEOUT", 120),
            ocr_seconds_budget=number("EXTRACTOR_OCR_SECONDS", 240),
        )


class Ocr:
    """OCR bằng Tesseract. available=False nếu chưa cài tesseract/pytesseract."""

    def __init__(self, languages=None):
        self.languages = languages or os.environ.get("EXTRACTOR_OCR_LANGUAGES", "vie+eng")
        self._module = None
        self._installed = None

    def _tesseract(self):
        if self._module is None:
            import pytesseract  # noqa: import khi cần
            self._module = pytesseract
        return self._module

    def installed_languages(self):
        try:
            return sorted(lang for lang in self._tesseract().get_languages(config="") if lang != "osd")
        except Exception:  # thiếu pytesseract hoặc binary tesseract
            return []

    @property
    def available(self):
        if self._installed is None:
            wanted = [lang for lang in self.languages.split("+") if lang]
            installed = self.installed_languages()
            self._installed = bool(installed) and all(lang in installed for lang in wanted)
        return self._installed

    def read(self, image):
        return self._tesseract().image_to_string(image, lang=self.languages)

    def rotation(self, image):
        """Góc cần xoay (0/90/180/270) theo OSD; 0 nếu không xác định được."""
        try:
            info = self._tesseract().image_to_osd(image, output_type=self._tesseract().Output.DICT)
            return int(info.get("rotate", 0)) % 360
        except Exception:
            return 0


def libreoffice_binary():
    for name in ("soffice", "libreoffice"):
        path = shutil.which(name)
        if path:
            return path
    return None


class Result:
    def __init__(self, file_name, extension):
        self.file_name = file_name
        self.extension = extension
        self.pages = []
        self.ocr_pages = 0
        self.total_pages = 0
        self.truncated = False
        self.warnings = []
        self.analysis = "FILE"
        self._chars = 0

    def add_page(self, number, text, ocr=False):
        text = (text or "").replace("\x00", "").strip()
        if ocr:
            self.ocr_pages += 1
        self.pages.append({"page": number, "text": text, "ocr": ocr})
        self._chars += len(text)

    def characters(self):
        return self._chars

    def to_json(self):
        text = "\n\n".join(page["text"] for page in self.pages if page["text"])
        return {
            "success": True,
            "fileName": self.file_name,
            "extension": self.extension,
            "group": formats.group_of(self.extension),
            "analysis": self.analysis,
            "text": text,
            "characters": len(text),
            "pages": self.pages,
            "pageCount": self.total_pages or len(self.pages),
            "ocrPages": self.ocr_pages,
            "truncated": self.truncated,
            "warnings": self.warnings,
        }


def extract(file_name, data, limits=None, ocr=None, libreoffice=None):
    """Trích xuất nội dung; trả về dict JSON. Ném ExtractionError khi không đọc được."""
    limits = limits or Limits()
    ocr = ocr or Ocr()
    extension = formats.extension_of(file_name)
    group = formats.group_of(extension)
    if group is None:
        raise ExtractionError("Chưa hỗ trợ định dạng ." + extension if extension else "Tệp không có phần mở rộng",
                              status=415, code="UNSUPPORTED_FORMAT")
    if not data:
        raise ExtractionError("Tệp không có dữ liệu", status=400, code="EMPTY_FILE")
    result = Result(file_name, extension)
    if extension == "pdf":
        _pdf(data, result, limits, ocr)
    elif extension == "docx":
        _docx(data, result, limits)
    elif extension == "pptx":
        _pptx(data, result, limits)
    elif extension == "xlsx":
        _xlsx(data, result, limits)
    elif group == formats.GROUP_LEGACY_OFFICE:
        _legacy(file_name, data, result, limits, ocr, libreoffice)
    elif group == formats.GROUP_IMAGE:
        _image(data, result, limits, ocr)
    else:
        _text(data, result, limits)
    if result.characters() == 0:
        if group == formats.GROUP_IMAGE or extension == "pdf":
            raise ExtractionError("Không tìm thấy chữ trong tệp" + ("" if ocr.available
                                  else " (máy AI chưa cài OCR)"), code="NO_TEXT")
        raise ExtractionError("Tệp không có nội dung chữ", code="NO_TEXT")
    return result.to_json()


def _cap(result, text, limits):
    remaining = limits.max_chars - result.characters()
    if remaining <= 0:
        result.truncated = True
        return None
    if len(text) > remaining:
        result.truncated = True
        return text[:remaining]
    return text


def _pdf(data, result, limits, ocr):
    import fitz  # PyMuPDF
    try:
        document = fitz.open(stream=data, filetype="pdf")
    except Exception as error:
        raise ExtractionError("Không mở được tệp PDF") from error
    with document:
        if document.needs_pass:
            raise ExtractionError("PDF được đặt mật khẩu, không đọc được", code="ENCRYPTED")
        result.total_pages = document.page_count
        if document.page_count > limits.max_pages:
            result.truncated = True
            result.warnings.append("Chỉ đọc %d/%d trang đầu" % (limits.max_pages, document.page_count))
        deadline = time.monotonic() + limits.ocr_seconds_budget
        ocr_skipped = 0
        ocr_missing = 0
        for index in range(min(document.page_count, limits.max_pages)):
            page = document.load_page(index)
            text = page.get_text("text") or ""
            used_ocr = False
            if len(text.strip()) < limits.min_text_chars:
                if ocr.available and result.ocr_pages < limits.max_ocr_pages and time.monotonic() < deadline:
                    image = _pixmap_image(page, limits.ocr_dpi)
                    recognized = ocr.read(image)
                    if len(recognized.strip()) > len(text.strip()):
                        text, used_ocr = recognized, True
                elif ocr.available:
                    ocr_skipped += 1
                else:
                    ocr_missing += 1
            capped = _cap(result, text, limits)
            if capped is None:
                break
            result.add_page(index + 1, capped, ocr=used_ocr)
        if ocr_skipped:
            result.warnings.append("%d trang quét chưa được OCR do vượt giới hạn" % ocr_skipped)
            result.truncated = True
        if ocr_missing and result.pages:
            # PDF lẫn trang chữ và trang quét: báo rõ thay vì trả trang gần như rỗng mà không nói gì.
            result.warnings.append("%d trang quét không đọc được vì máy chưa cài OCR" % ocr_missing)
            result.truncated = True
        if result.ocr_pages:
            result.analysis = "OCR"


def _pixmap_image(page, dpi):
    from PIL import Image
    pixmap = page.get_pixmap(dpi=dpi, colorspace="gray")
    return Image.frombytes("L", (pixmap.width, pixmap.height), pixmap.samples)


def _docx(data, result, limits):
    try:
        import docx  # python-docx
    except ImportError as error:
        raise ExtractionError("Máy AI chưa cài python-docx", status=503, code="MISSING_LIBRARY") from error
    try:
        document = docx.Document(io.BytesIO(data))
    except Exception as error:
        raise ExtractionError("Không mở được tệp DOCX") from error
    parts = [paragraph.text for paragraph in document.paragraphs if paragraph.text.strip()]
    for table in document.tables:
        for row in table.rows:
            cells = [cell.text.strip() for cell in row.cells]
            if any(cells):
                parts.append(" | ".join(cells))
    text = _cap(result, "\n".join(parts), limits)
    result.add_page(1, text or "")


def _pptx(data, result, limits):
    from pptx import Presentation
    try:
        presentation = Presentation(io.BytesIO(data))
    except Exception as error:
        raise ExtractionError("Không mở được tệp PPTX") from error
    slides = list(presentation.slides)
    result.total_pages = len(slides)
    for number, slide in enumerate(slides[:limits.max_pages], start=1):
        parts = []
        for shape in slide.shapes:
            if getattr(shape, "has_text_frame", False) and shape.text_frame.text.strip():
                parts.append(shape.text_frame.text)
            if getattr(shape, "has_table", False):
                for row in shape.table.rows:
                    parts.append(" | ".join(cell.text.strip() for cell in row.cells))
        if slide.has_notes_slide and slide.notes_slide.notes_text_frame is not None:
            notes = slide.notes_slide.notes_text_frame.text.strip()
            if notes:
                parts.append("Ghi chú: " + notes)
        text = _cap(result, "\n".join(parts), limits)
        if text is None:
            break
        result.add_page(number, text)
    if len(slides) > limits.max_pages:
        result.truncated = True


def _xlsx(data, result, limits):
    from openpyxl import load_workbook
    try:
        workbook = load_workbook(io.BytesIO(data), read_only=True, data_only=True)
    except Exception as error:
        raise ExtractionError("Không mở được tệp XLSX") from error
    cells = 0
    try:
        sheets = workbook.worksheets
        result.total_pages = len(sheets)
        for number, sheet in enumerate(sheets, start=1):
            lines = []
            for row in sheet.iter_rows(values_only=True):
                values = ["" if value is None else str(value) for value in row]
                cells += len(values)
                if any(values):
                    lines.append(" | ".join(values).rstrip(" |"))
                if cells >= limits.max_cells:
                    result.truncated = True
                    break
            text = _cap(result, ("Trang tính: %s\n" % sheet.title) + "\n".join(lines), limits)
            if text is None:
                break
            result.add_page(number, text)
            if cells >= limits.max_cells:
                result.warnings.append("Bảng tính quá lớn, chỉ đọc %d ô đầu" % limits.max_cells)
                break
    finally:
        workbook.close()


def _text(data, result, limits):
    try:
        text = data.decode("utf-8-sig")
    except UnicodeDecodeError as error:
        raise ExtractionError("Tệp văn bản phải dùng mã hóa UTF-8", code="NOT_UTF8") from error
    if "\x00" in text:
        raise ExtractionError("Tệp văn bản chứa dữ liệu nhị phân", code="NOT_TEXT")
    result.add_page(1, _cap(result, text, limits) or "")


def _image(data, result, limits, ocr):
    from PIL import Image, ImageOps
    Image.MAX_IMAGE_PIXELS = limits.max_image_pixels
    try:
        image = Image.open(io.BytesIO(data))
        image.load()
    except Image.DecompressionBombError as error:
        raise ExtractionError("Ảnh quá lớn", status=413, code="IMAGE_TOO_LARGE") from error
    except Exception as error:
        raise ExtractionError("Không mở được ảnh") from error
    if not ocr.available:
        raise ExtractionError("Máy AI chưa cài OCR nên chưa đọc được chữ trong ảnh", status=503,
                              code="OCR_UNAVAILABLE")
    frames = getattr(image, "n_frames", 1)
    result.total_pages = frames
    for frame in range(min(frames, limits.max_ocr_pages)):
        if frames > 1:
            image.seek(frame)
        page = ImageOps.exif_transpose(image).convert("L")
        if max(page.size) < 1000:
            factor = 1000 / max(page.size)
            page = page.resize((int(page.width * factor), int(page.height * factor)))
        angle = ocr.rotation(page)
        if angle:
            page = page.rotate(-angle, expand=True)
            result.warnings.append("Trang %d được xoay %d độ trước khi OCR" % (frame + 1, angle))
        text = _cap(result, ocr.read(page), limits)
        if text is None:
            break
        result.add_page(frame + 1, text, ocr=True)
    if frames > limits.max_ocr_pages:
        result.truncated = True
    result.analysis = "OCR"


def _legacy(file_name, data, result, limits, ocr, libreoffice):
    binary = libreoffice if libreoffice is not None else libreoffice_binary()
    if not binary:
        raise ExtractionError("Máy AI chưa cài LibreOffice nên chưa đọc được tệp ." + result.extension,
                              status=503, code="LIBREOFFICE_UNAVAILABLE")
    target = {"doc": "docx", "xls": "xlsx", "ppt": "pptx"}[result.extension]
    with tempfile.TemporaryDirectory(prefix="sc-extract-") as work:
        source = os.path.join(work, "input." + result.extension)
        with open(source, "wb") as handle:
            handle.write(data)
        profile = os.path.join(work, "profile")
        command = [binary, "-env:UserInstallation=file:///" + profile.replace("\\", "/").lstrip("/"),
                   "--headless", "--norestore", "--nolockcheck", "--nodefault", "--nofirststartwizard",
                   "--convert-to", target, "--outdir", work, source]
        try:
            completed = subprocess.run(command, cwd=work, capture_output=True, timeout=limits.libreoffice_timeout,
                                       check=False, env={**os.environ, "HOME": work})
        except subprocess.TimeoutExpired as error:
            raise ExtractionError("Chuyển đổi tệp quá lâu", code="CONVERT_TIMEOUT") from error
        converted = os.path.join(work, "input." + target)
        if completed.returncode != 0 or not os.path.isfile(converted):
            raise ExtractionError("Không chuyển đổi được tệp ." + result.extension, code="CONVERT_FAILED")
        with open(converted, "rb") as handle:
            converted_data = handle.read()
    inner = {"docx": _docx, "xlsx": _xlsx, "pptx": _pptx}[target]
    inner(converted_data, result, limits)
    result.warnings.append("Đã chuyển .%s sang .%s bằng LibreOffice" % (result.extension, target))


def capabilities(ocr=None):
    ocr = ocr or Ocr()
    languages = ocr.installed_languages()
    office = libreoffice_binary()
    supported = []
    for extension, (group, _mime) in formats.FORMATS.items():
        if group == formats.GROUP_IMAGE and not ocr.available:
            continue
        if group == formats.GROUP_LEGACY_OFFICE and not office:
            continue
        supported.append(extension)
    return {
        "ocr": {"available": ocr.available, "languages": languages, "configured": ocr.languages},
        "libreoffice": {"available": bool(office)},
        "formats": supported,
    }
