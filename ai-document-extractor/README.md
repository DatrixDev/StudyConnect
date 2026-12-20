# ai-document-extractor

Dịch vụ nội bộ đọc nội dung tệp cho Nexora AI. n8n gọi dịch vụ này; Server StudyConnect chỉ dò `/health` và
`/capabilities` để hiện trạng thái. **Không mở cổng dịch vụ ra Internet.**

| Endpoint | Ý nghĩa |
|---|---|
| `GET /health` | `{"status":"healthy"}` |
| `GET /capabilities` | `{"ocr":{"available","languages","configured"},"libreoffice":{"available"},"formats":[…],"maxBytes"}` |
| `POST /extract` (multipart `file`) | `{"success":true,"text","pages":[{"page","text","ocr"}],"pageCount","ocrPages","characters","analysis":"FILE"\|"OCR","truncated","warnings"}` |

Lỗi trả `{"success":false,"error":{"code","message"}}`: `415` định dạng chưa hỗ trợ, `413` tệp/ảnh quá lớn,
`422` tệp hỏng, không có chữ, mã hóa không phải UTF-8, `503` máy chưa cài OCR/LibreOffice cho định dạng đó.

## Định dạng

Danh sách nằm trong `formats.py` và **phải khớp** `common/.../util/AiFormats.java` (test `tests/test_formats_sync.py` kiểm tra).

| Nhóm | Định dạng | Cách đọc |
|---|---|---|
| Văn phòng | pdf, docx, xlsx, pptx | PyMuPDF (từng trang), python-docx (đoạn + bảng), openpyxl (từng sheet, giới hạn số ô), python-pptx (từng slide + ghi chú) |
| Văn phòng cũ | doc, xls, ppt | LibreOffice headless chuyển sang docx/xlsx/pptx trong thư mục tạm riêng, hồ sơ người dùng riêng, có thời hạn |
| Văn bản / mã | txt, md, csv, json, xml, html, yaml, yml, tex, java, py, c, cpp, h, hpp, js, ts, sql, css, sh, ps1, php, go, rs, kt | Chỉ nhận UTF-8 (cho phép BOM), từ chối dữ liệu nhị phân |
| Ảnh | jpg, jpeg, png, webp, bmp, tiff, tif | Tesseract OCR: xoay theo EXIF, phát hiện hướng bằng OSD, phóng ảnh nhỏ, giới hạn số điểm ảnh |

**OCR chỉ chạy khi cần**: trang PDF đã có chữ (≥ 25 ký tự) không OCR; chỉ trang quét/ảnh mới OCR, tối đa
`EXTRACTOR_MAX_OCR_PAGES` trang và `EXTRACTOR_OCR_SECONDS` giây mỗi tệp. Trang không OCR được do vượt giới hạn được
ghi vào `warnings` và `truncated=true` – dịch vụ không tự bịa nội dung.

## Biến môi trường

| Biến | Mặc định | Ý nghĩa |
|---|---|---|
| `EXTRACTOR_MAX_MB` | `25` | Dung lượng tệp tối đa |
| `EXTRACTOR_API_KEY` | (trống) | Nếu đặt, `/extract` cần header `X-Extractor-Key` |
| `EXTRACTOR_OCR_LANGUAGES` | `vie+eng` | Ngôn ngữ Tesseract (thêm `+jpn` nếu cần tiếng Nhật) |
| `EXTRACTOR_MAX_PAGES` | `300` | Số trang/slide tối đa đọc mỗi tệp |
| `EXTRACTOR_MAX_OCR_PAGES` | `60` | Số trang OCR tối đa mỗi tệp |
| `EXTRACTOR_OCR_SECONDS` | `240` | Tổng thời gian OCR tối đa mỗi tệp |
| `EXTRACTOR_OCR_DPI` | `200` | Độ phân giải khi chuyển trang PDF thành ảnh để OCR |
| `EXTRACTOR_MAX_CHARS` | `2000000` | Số ký tự tối đa trả về |
| `EXTRACTOR_MAX_CELLS` | `200000` | Số ô bảng tính tối đa |
| `EXTRACTOR_MAX_IMAGE_PIXELS` | `60000000` | Chặn ảnh quá lớn (decompression bomb) |
| `EXTRACTOR_LIBREOFFICE_TIMEOUT` | `120` | Thời gian chuyển đổi tối đa (giây) |

## Chạy

Docker (khuyên dùng; cài sẵn Tesseract vie/eng/jpn và LibreOffice):

```
docker build -t studyconnect-extractor ai-document-extractor
docker run -d --name studyconnect-extractor --restart unless-stopped -p 127.0.0.1:8001:8000 studyconnect-extractor
```

Bỏ LibreOffice để image nhẹ hơn: `--build-arg INSTALL_LIBREOFFICE=false` (khi đó DOC/XLS/PPT báo lỗi rõ ràng).
Nếu n8n chạy trong cùng mạng Docker, không cần publish cổng; n8n gọi `http://studyconnect-extractor:8000`.

Chạy trực tiếp (Windows/Linux, cần Python 3.11+; OCR cần cài Tesseract và gói ngôn ngữ riêng):

```
pip install -r ai-document-extractor/requirements.txt
cd ai-document-extractor && uvicorn main:app --host 127.0.0.1 --port 8001
```

## Kiểm thử

```
cd ai-document-extractor && python -m unittest discover -s tests -v
```

Test dùng OCR giả lập nên chạy được trên máy chưa cài Tesseract; test nào thiếu thư viện (PyMuPDF, python-pptx,
openpyxl, Pillow) sẽ được bỏ qua và ghi rõ lý do.
