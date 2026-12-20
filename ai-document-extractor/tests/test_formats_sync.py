"""formats.py phải khớp AiFormats.java (Server và Client dùng bảng đó để nhận tệp)."""
import os
import re
import sys
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

import formats  # noqa: E402

JAVA = os.path.join(ROOT, "..", "common", "src", "main", "java", "com", "studyconnect", "common", "util",
                    "AiFormats.java")


def java_formats():
    with open(JAVA, encoding="utf-8") as handle:
        source = handle.read()
    table = {}
    for group, extension, mime in re.findall(r'add\(GROUP_(\w+), "(\w+)", "([^"]+)"\)', source):
        table[extension] = (group, mime)
    loop = re.search(r'for \(String code : List\.of\(([^)]*)\)\)', source)
    if loop:
        for code in re.findall(r'"(\w+)"', loop.group(1)):
            table[code] = ("CODE", "text/plain")
    return table


class FormatsSyncTest(unittest.TestCase):
    def test_python_and_java_tables_are_identical(self):
        java = java_formats()
        self.assertGreater(len(java), 30, "Không đọc được bảng định dạng trong AiFormats.java")
        self.assertEqual(java, dict(formats.FORMATS))

    def test_extension_helpers(self):
        self.assertEqual("pdf", formats.extension_of("Bai Giang.PDF"))
        self.assertEqual("", formats.extension_of("README"))
        self.assertTrue(formats.is_plain_text("java"))
        self.assertFalse(formats.is_plain_text("png"))


if __name__ == "__main__":
    unittest.main()
