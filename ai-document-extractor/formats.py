"""Định dạng tệp Nexora AI nhận.

PHẢI khớp với common/src/main/java/com/studyconnect/common/util/AiFormats.java
(kiểm tra bằng tests/test_formats_sync.py).
"""

GROUP_OFFICE = "OFFICE"
GROUP_LEGACY_OFFICE = "LEGACY_OFFICE"
GROUP_TEXT = "TEXT"
GROUP_IMAGE = "IMAGE"
GROUP_CODE = "CODE"

FORMATS = {
    "pdf": (GROUP_OFFICE, "application/pdf"),
    "docx": (GROUP_OFFICE, "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    "xlsx": (GROUP_OFFICE, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    "pptx": (GROUP_OFFICE, "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    "doc": (GROUP_LEGACY_OFFICE, "application/msword"),
    "xls": (GROUP_LEGACY_OFFICE, "application/vnd.ms-excel"),
    "ppt": (GROUP_LEGACY_OFFICE, "application/vnd.ms-powerpoint"),
    "txt": (GROUP_TEXT, "text/plain"),
    "md": (GROUP_TEXT, "text/markdown"),
    "csv": (GROUP_TEXT, "text/csv"),
    "json": (GROUP_TEXT, "application/json"),
    "xml": (GROUP_TEXT, "application/xml"),
    "html": (GROUP_TEXT, "text/html"),
    "yaml": (GROUP_TEXT, "application/yaml"),
    "yml": (GROUP_TEXT, "application/yaml"),
    "tex": (GROUP_TEXT, "application/x-tex"),
    "jpg": (GROUP_IMAGE, "image/jpeg"),
    "jpeg": (GROUP_IMAGE, "image/jpeg"),
    "png": (GROUP_IMAGE, "image/png"),
    "webp": (GROUP_IMAGE, "image/webp"),
    "bmp": (GROUP_IMAGE, "image/bmp"),
    "tiff": (GROUP_IMAGE, "image/tiff"),
    "tif": (GROUP_IMAGE, "image/tiff"),
}
for _code in ("java", "py", "c", "cpp", "h", "hpp", "js", "ts", "sql", "css", "sh", "ps1",
              "php", "go", "rs", "kt"):
    FORMATS[_code] = (GROUP_CODE, "text/plain")


def extension_of(file_name):
    """Phần mở rộng viết thường (không có dấu chấm), hoặc "" nếu không có."""
    if not file_name or "." not in file_name:
        return ""
    return file_name.rsplit(".", 1)[1].strip().lower()


def group_of(extension):
    entry = FORMATS.get(extension)
    return entry[0] if entry else None


def is_plain_text(extension):
    return group_of(extension) in (GROUP_TEXT, GROUP_CODE)
