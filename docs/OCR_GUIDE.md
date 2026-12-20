# Trích xuất tài liệu và OCR (ai-document-extractor)

`ai-document-extractor` là dịch vụ nội bộ (FastAPI) đọc chữ trong tệp cho Nexora AI: văn bản theo trang, OCR cho trang
quét và ảnh, chuyển DOC/XLS/PPT bằng LibreOffice. Mã nguồn: `ai-document-extractor/main.py` (HTTP),
`extractor_core.py` (trích xuất), `formats.py` (bảng định dạng). Tóm tắt kỹ thuật gốc: [`ai-document-extractor/README.md`](../ai-document-extractor/README.md).
Workflow n8n dùng dịch vụ này: [N8N_WORKFLOWS.md](N8N_WORKFLOWS.md).

| Ai gọi | Gọi gì | Để làm gì |
|---|---|---|
| n8n, node `Extract Text` của workflow 01, 02, 03, 04, 05 | `POST /extract` (multipart, trường `file`) | Lấy chữ theo trang để lập chỉ mục, trả lời, tóm tắt, tạo đề/thẻ |
| Server StudyConnect (`AiHealthMonitor`) | `GET /health`, `GET /capabilities` | Hiện trạng thái extractor, OCR, ngôn ngữ OCR, LibreOffice trên GUI |

Server **không** gửi tệp cho extractor; chỉ n8n gửi. Dịch vụ không bao giờ được mở ra Internet.

## Endpoint

| Endpoint | Khóa | Kết quả |
|---|---|---|
| `GET /health` | Không | `{"status":"healthy"}` |
| `GET /capabilities` | Không | `{"ocr":{"available","languages","configured"},"libreoffice":{"available"},"formats":[…],"maxBytes"}` |
| `POST /extract` | Header `X-Extractor-Key` nếu đặt `EXTRACTOR_API_KEY` | `{"success":true,"fileName","extension","group","analysis":"FILE"\|"OCR","text","characters","pages":[{"page","text","ocr"}],"pageCount","ocrPages","truncated","warnings"}` |

- `/capabilities`: `languages` là gói ngôn ngữ Tesseract **đã cài** (bỏ `osd`), `configured` là giá trị
  `EXTRACTOR_OCR_LANGUAGES`; `formats` chỉ liệt kê định dạng đọc được **trên máy này** (bỏ ảnh khi chưa có OCR, bỏ
  DOC/XLS/PPT khi chưa có LibreOffice); `maxBytes` = `EXTRACTOR_MAX_MB` × 1024 × 1024.
- Swagger/OpenAPI bị tắt (`docs_url`, `redoc_url`, `openapi_url` = `None`).
- Lỗi trả `{"success":false,"error":{"code","message"}}`, riêng sai khóa trả 403 dạng `{"detail":"Sai khóa truy cập"}`:

| Mã | HTTP | Khi nào |
|---|---|---|
| `UNSUPPORTED_FORMAT` | 415 | Phần mở rộng không có trong `formats.py`, hoặc tệp không có phần mở rộng |
| `EMPTY_FILE` | 400 | Tệp rỗng |
| `FILE_TOO_LARGE` | 413 | Tệp lớn hơn `EXTRACTOR_MAX_MB` |
| `IMAGE_TOO_LARGE` | 413 | Ảnh vượt `EXTRACTOR_MAX_IMAGE_PIXELS` (chặn decompression bomb) |
| `ENCRYPTED` | 422 | PDF đặt mật khẩu |
| `NO_TEXT` | 422 | Không có chữ; với PDF/ảnh khi máy chưa có OCR, thông báo thêm "(máy AI chưa cài OCR)" |
| `NOT_UTF8`, `NOT_TEXT` | 422 | Tệp văn bản/mã nguồn không phải UTF-8, hoặc chứa byte 0 |
| `EXTRACT_FAILED` | 422 | Thư viện không mở được tệp (PDF/DOCX/PPTX/XLSX/ảnh hỏng hoặc giả đuôi) |
| `EXTRACT_FAILED` | 500 | Lỗi ngoài dự kiến; chi tiết không trả ra ngoài |
| `CONVERT_TIMEOUT`, `CONVERT_FAILED` | 422 | LibreOffice chuyển DOC/XLS/PPT quá `EXTRACTOR_LIBREOFFICE_TIMEOUT` hoặc thất bại |
| `OCR_UNAVAILABLE` | 503 | Gửi ảnh khi máy chưa có OCR |
| `LIBREOFFICE_UNAVAILABLE` | 503 | Gửi DOC/XLS/PPT khi máy chưa có LibreOffice |
| `MISSING_LIBRARY` | 503 | Thiếu `python-docx` (cài Python thủ công thiếu gói) |

## Định dạng

Bảng định dạng nằm ở `ai-document-extractor/formats.py` và **phải giống hệt**
`common/src/main/java/com/studyconnect/common/util/AiFormats.java` (Client lọc, Server kiểm tra lại);
`tests/test_formats_sync.py` so sánh hai bảng. Node `Prepare File` của n8n (`n8n/code/chat/prepare-file.js`) có cùng danh
sách và thêm đuôi theo MIME khi tên tài liệu thư viện chưa có đuôi hợp lệ (extractor nhận dạng **theo phần mở rộng**).

| Nhóm | Đuôi | Cách đọc | Một "trang" là |
|---|---|---|---|
| Văn phòng | `pdf` | PyMuPDF từng trang, OCR trang thiếu chữ | Một trang PDF |
| | `docx` | python-docx: đoạn văn + bảng (ô nối bằng `\|`) | Cả tệp là trang 1 |
| | `pptx` | python-pptx: khung chữ, bảng, ghi chú (`Ghi chú: …`) | Một slide |
| | `xlsx` | openpyxl chỉ đọc giá trị, dòng `Trang tính: <tên>` ở đầu | Một sheet |
| Văn phòng cũ | `doc`, `xls`, `ppt` | LibreOffice chuyển sang `docx`/`xlsx`/`pptx` rồi đọc như trên | như trên |
| Văn bản | `txt`, `md`, `csv`, `json`, `xml`, `html`, `yaml`, `yml`, `tex` | UTF-8 (cho phép BOM), từ chối nhị phân | Cả tệp là trang 1 |
| Mã nguồn | `java`, `py`, `c`, `cpp`, `h`, `hpp`, `js`, `ts`, `sql`, `css`, `sh`, `ps1`, `php`, `go`, `rs`, `kt` | như văn bản | Cả tệp là trang 1 |
| Ảnh | `jpg`, `jpeg`, `png`, `webp`, `bmp`, `tiff`, `tif` | Tesseract OCR | Một khung ảnh (TIFF nhiều khung) |

- Ảnh nhúng **bên trong** DOCX/PPTX/XLSX không được OCR (chỉ đọc chữ, bảng, ghi chú).
- Tài liệu thư viện dùng bảng khác (`common/.../util/DocumentFormats.java`), trong đó có `gif`; `formats.py` không có
  `gif`. Từ GĐ9, Server (`AiIndexingService`) không gửi tài liệu có định dạng ngoài `AiFormats` tới máy AI: tài liệu GIF
  không được lập chỉ mục, không ghi lỗi giả, và "Nạp lại" báo rõ định dạng chưa đọc được.

## Giới hạn

| Biến môi trường | Mặc định | Ý nghĩa |
|---|---|---|
| `EXTRACTOR_MAX_MB` | `25` | Dung lượng tệp tối đa. Phải là số nguyên: giá trị sai làm dịch vụ không khởi động được |
| `EXTRACTOR_API_KEY` | (trống) | Nếu đặt, `/extract` cần header `X-Extractor-Key` (so sánh hằng thời gian) |
| `EXTRACTOR_OCR_LANGUAGES` | `vie+eng` | Ngôn ngữ Tesseract, nối bằng `+` |
| `EXTRACTOR_MAX_PAGES` | `300` | Số trang PDF / slide tối đa đọc mỗi tệp |
| `EXTRACTOR_MAX_OCR_PAGES` | `60` | Số trang PDF được OCR, cũng là số khung ảnh tối đa |
| `EXTRACTOR_OCR_SECONDS` | `240` | Tổng thời gian OCR cho một PDF (kiểm tra trước mỗi trang) |
| `EXTRACTOR_OCR_DPI` | `200` | Độ phân giải khi chuyển trang PDF thành ảnh xám để OCR |
| `EXTRACTOR_MAX_CHARS` | `2000000` | Số ký tự tối đa trả về |
| `EXTRACTOR_MAX_CELLS` | `200000` | Số ô bảng tính tối đa (tính trên mọi sheet) |
| `EXTRACTOR_MAX_IMAGE_PIXELS` | `60000000` | Giới hạn điểm ảnh của Pillow |
| `EXTRACTOR_LIBREOFFICE_TIMEOUT` | `120` | Thời gian chuyển một tệp DOC/XLS/PPT (giây) |

Các biến số (trừ `EXTRACTOR_MAX_MB`) nhận giá trị không phải số thì lặng lẽ dùng mặc định. Ngưỡng "trang đã có chữ"
(25 ký tự) và cỡ phóng ảnh nhỏ (1000 điểm ảnh) cố định trong mã. Vượt giới hạn → `truncated: true` và lời nhắn trong
`warnings` (ví dụ "Chỉ đọc 300/412 trang đầu", "5 trang quét chưa được OCR do vượt giới hạn").

Giới hạn ở các tầng khác cũng cắt nội dung:

| Nơi | Giới hạn |
|---|---|
| Server | `ai.max.pdf.mb` (mặc định 25, 1–100) cho tệp gửi AI; `storage.max.library.mb` (25) cho tài liệu thư viện. Giữ `EXTRACTOR_MAX_MB` không nhỏ hơn hai giá trị này |
| Workflow 02 (chat) | Tối đa `STUDYCONNECT_MAX_CONTEXT_CHARS` (12.000) ký tự đưa vào prompt; node `Extract Text` chờ 300 giây |
| Workflow 01 (nạp) | Tối đa 2.000 đoạn mỗi tài liệu; node `Extract Text` chờ 600 giây |
| Workflow 03, 04, 05 | Đọc tối đa 400.000 ký tự (`n8n/code/learn/read-pages.js`); node `Extract Text` chờ 600 giây |
| Timeout Server | Chat `ai.rag.timeout.seconds` (60), nạp `ai.ingest.timeout.seconds` (300): OCR một PDF quét dài (tới 240 giây) có thể vượt các mức này |

## OCR hoạt động thế nào

**PDF** — từng trang, tối đa `EXTRACTOR_MAX_PAGES`:

1. Lấy chữ có sẵn trong trang. Đủ 25 ký tự trở lên thì **không OCR**.
2. Trang thiếu chữ: nếu có OCR, còn dưới `EXTRACTOR_MAX_OCR_PAGES` trang đã OCR và chưa hết `EXTRACTOR_OCR_SECONDS`, trang
   được vẽ thành ảnh xám ở `EXTRACTOR_OCR_DPI` rồi OCR. Chỉ dùng kết quả OCR nếu dài hơn chữ có sẵn; trang đó có `ocr: true`.
3. Trang thiếu chữ nhưng hết lượt/hết giờ OCR → bỏ qua, ghi `warnings`, `truncated: true`.
4. Có ít nhất một trang OCR → `analysis: "OCR"`, ngược lại `"FILE"`.

Trang PDF **không** được tự xoay trước khi OCR (chỉ ảnh mới có bước xoay).

**Ảnh** — luôn OCR, `analysis: "OCR"`:

1. Xoay theo EXIF, chuyển ảnh xám; cạnh dài dưới 1000 điểm ảnh thì phóng to lên 1000.
2. Dò hướng bằng Tesseract OSD; góc khác 0 thì xoay lại và ghi `warnings` "Trang n được xoay … độ trước khi OCR". OSD lỗi
   (ví dụ thiếu gói `osd`) thì coi như góc 0, không báo lỗi.
3. TIFF nhiều khung: mỗi khung một trang, tối đa `EXTRACTOR_MAX_OCR_PAGES` khung. Giới hạn thời gian OCR chỉ áp dụng cho PDF.

**Ngôn ngữ** — mặc định `vie+eng`. Image Docker cài sẵn gói `vie`, `eng`, `jpn` và `osd`; muốn OCR tiếng Nhật đặt
`EXTRACTOR_OCR_LANGUAGES=vie+eng+jpn`. OCR chỉ được coi là **có** khi tìm thấy Tesseract và **mọi** ngôn ngữ trong biến đều
đã cài; thiếu một gói thì OCR bị tắt hoàn toàn. Kết quả kiểm tra được giữ trong tiến trình: cài thêm gói thì khởi động lại
extractor.

**Khi thiếu OCR** — dịch vụ báo, không tự bịa nội dung (`tests/test_extractor_core.py` kiểm tra):

| Tệp | Kết quả |
|---|---|
| Ảnh | 503 `OCR_UNAVAILABLE` |
| PDF toàn trang quét | 422 `NO_TEXT` "Không tìm thấy chữ trong tệp (máy AI chưa cài OCR)" |
| PDF vừa có trang chữ vừa có trang quét | Trả các trang có chữ; trang quét chỉ còn phần chữ ít ỏi sẵn có (thường là trống). Từ GĐ9 có cảnh báo "n trang quét không đọc được vì máy chưa cài OCR" và `truncated: true` |
| `/capabilities` | `ocr.available: false`, ảnh không có trong `formats` |

**DOC/XLS/PPT** — LibreOffice (`soffice` hoặc `libreoffice` trong `PATH`) chạy headless trong thư mục tạm riêng, hồ sơ
người dùng riêng, giới hạn `EXTRACTOR_LIBREOFFICE_TIMEOUT`; không thực thi macro khi chuyển đổi. Thành công có cảnh báo
"Đã chuyển .doc sang .docx bằng LibreOffice". Thiếu LibreOffice → 503 `LIBREOFFICE_UNAVAILABLE`.

**n8n dùng kết quả thế nào**

- Workflow 02 gắn nhãn câu trả lời `OCR` khi `analysis` là `OCR`, ngược lại `FILE`; ảnh chỉ đi thẳng tới model (nhãn
  **Vision**) khi model có Vision và Server bật `ai.vision.enabled`. Workflow 03–05 **không** dùng Vision: ảnh luôn qua OCR.
- n8n dùng `pages` (kèm cờ `ocr`), `analysis`, `ocrPages`, `pageCount`, `truncated`; **không** chuyển `warnings` cho người
  dùng. Khi nội dung đến từ OCR, prompt dặn model rằng chữ có thể sai chính tả (chat) và không đoán số liệu hay công thức
  không rõ (tóm tắt).
- Lỗi extractor đi tiếp như sau:

| Extractor | n8n trả Server | Server |
|---|---|---|
| Không kết nối được, hoặc 5xx không có `error` | 503 `EXTRACTOR_UNAVAILABLE` "Dịch vụ đọc tài liệu chưa sẵn sàng" | Thử lại, tính vào ngắt mạch |
| Mọi lỗi khác (kể cả 503 `OCR_UNAVAILABLE`, 403 sai khóa) | 422 cùng `error.code` (không có thì `EXTRACT_FAILED` "Không đọc được nội dung tệp/tài liệu") | Không thử lại, báo `error.message` cho người dùng |

## Cài đặt trên máy AI

**Cách 1 — Docker Compose (`deploy/ai-stack`)**, chạy cùng n8n và Qdrant:

1. Tạo `deploy/ai-stack/.env` từ `.env.example` (không commit). Phần extractor: `EXTRACTOR_INSTALL_LIBREOFFICE` (mặc định
   `true`), `EXTRACTOR_MAX_MB`, `EXTRACTOR_OCR_LANGUAGES`, `EXTRACTOR_API_KEY`, `EXTRACTOR_PORT` (8001), `AI_BIND_IP`
   (mặc định `127.0.0.1`, không dùng `0.0.0.0`).
2. Trong `deploy/ai-stack`: `docker compose --env-file .env config` để kiểm tra, rồi `docker compose --env-file .env up -d`
   (image `studyconnect-extractor:local` được build từ `ai-document-extractor/`; thêm `--build` để build lại sau khi cập nhật mã).
3. `docker compose ps`: extractor phải `healthy` (healthcheck gọi `/health` mỗi 30 giây).

Compose chạy container chỉ đọc (`read_only`, `tmpfs` cho `/tmp` và `/home/extractor`, `no-new-privileges`) và **chỉ truyền
ba biến** `EXTRACTOR_MAX_MB`, `EXTRACTOR_OCR_LANGUAGES`, `EXTRACTOR_API_KEY`; các giới hạn khác dùng mặc định trừ khi thêm
vào mục `environment` của service `extractor`. Quy trình chuyển từ container cũ: `deploy/ai-stack/README.md`.

**Cách 2 — Docker riêng** (theo `ai-document-extractor/README.md`):

```
docker build -t studyconnect-extractor ai-document-extractor
docker run -d --name studyconnect-extractor --restart unless-stopped -p 127.0.0.1:8001:8000 studyconnect-extractor
```

Image dựa trên `python:3.12-slim`, cài `tesseract-ocr`, `tesseract-ocr-osd`, gói `vie`/`eng`/`jpn` và LibreOffice
Writer/Calc/Impress (khoảng 500 MB; bỏ bằng `--build-arg INSTALL_LIBREOFFICE=false`, khi đó DOC/XLS/PPT báo lỗi rõ ràng).
Dịch vụ chạy bằng người dùng không phải root (uid 10001), uvicorn 2 worker, cổng 8000 trong container.

**Cách 3 — Python trực tiếp** (Windows/Linux, Python 3.11+; CI dùng 3.12):

```
pip install -r ai-document-extractor/requirements.txt
cd ai-document-extractor && uvicorn main:app --host 127.0.0.1 --port 8001
```

OCR cần cài Tesseract (lệnh `tesseract` gọi được từ `PATH`, mã không đặt đường dẫn riêng) cùng gói ngôn ngữ `vie`, `eng`
và `osd`; DOC/XLS/PPT cần LibreOffice có `soffice`/`libreoffice` trong `PATH`. Thiếu thứ nào thì `/capabilities` báo đúng
như vậy.

### Kết nối

| Bên gọi | Cấu hình | Ghi chú |
|---|---|---|
| n8n | `STUDYCONNECT_EXTRACTOR_URL` (mặc định `http://host.docker.internal:8001`) | Cùng mạng Docker có thể dùng `http://studyconnect-extractor:8000`, không cần publish cổng |
| Server (VPS) | `NEXORA_EXTRACTOR_URL` / `ai.health.extractor.url` | Chỉ dò `/health`, `/capabilities` mỗi `ai.health.interval.seconds` (30) giây, timeout 4 giây |

- Chỉ đi qua Tailscale; không bind `0.0.0.0`, không mở cổng ra Internet. Muốn VPS dò được trạng thái thì cổng extractor
  phải nghe trên IP Tailscale của máy AI (`AI_BIND_IP`); để `127.0.0.1` thì n8n vẫn dùng được nhưng GUI Server báo
  "Không kết nối được".
- `EXTRACTOR_API_KEY` chỉ bảo vệ `/extract`. Khi đặt khóa, mọi node `Extract Text` của workflow 01–05 phải dùng credential
  Header Auth tên `X-Extractor-Key` cùng giá trị.

## Kiểm tra sau khi cài

Trên máy AI (Windows PowerShell dùng `curl.exe`):

```
curl http://127.0.0.1:8001/health
curl http://127.0.0.1:8001/capabilities
curl -F "file=@bai-giang.pdf" http://127.0.0.1:8001/extract
curl -H "X-Extractor-Key: <khóa>" -F "file=@anh-chup.png" http://127.0.0.1:8001/extract
```

Từ VPS: `curl http://<IP Tailscale máy AI>:8001/health`. Kết quả mong đợi: `/health` trả `{"status":"healthy"}`;
`/capabilities` có `"ocr":{"available":true,…}`, `languages` chứa `vie` và `eng`, `"libreoffice":{"available":true}` nếu
có cài, `maxBytes` = 26214400 với mặc định 25 MB.

Trên GUI Server → **Quản lý Nexora AI**:

| Nơi | Dòng | Giá trị đúng |
|---|---|---|
| Dịch vụ | Document Extractor | "Hoạt động" (khác: "Chưa cấu hình", "HTTP …", "Không kết nối được (…)") |
| Hàng đợi & chỉ mục | OCR | "Có (eng, vie, …)" — danh sách gói đã cài; "Không"; hoặc "Chưa kiểm tra được" |
| Hàng đợi & chỉ mục | Đọc DOC/XLS/PPT (LibreOffice) | "Có", "Không" hoặc "Chưa kiểm tra được" |
| Tổng quan | Trang đã OCR (theo kết quả workflow) | Tổng `ocrPages` của các lần lập chỉ mục |

## Kiểm thử

```
cd ai-document-extractor
python -m unittest discover -s tests -v
```

| Tệp | Nội dung |
|---|---|
| `tests/test_extractor_core.py` | PDF (chỉ OCR trang thiếu chữ, không bịa khi thiếu OCR, giới hạn trang/OCR, PDF hỏng), PPTX (slide + ghi chú), XLSX (sheet, giới hạn ô), ảnh (OCR, xoay, thiếu OCR, ảnh quá lớn, ảnh giả), văn bản/mã (UTF-8, nhị phân, đuôi lạ, rỗng, giới hạn ký tự), DOC khi thiếu LibreOffice, `capabilities` |
| `tests/test_formats_sync.py` | `formats.py` giống `AiFormats.java` |

- OCR được giả lập (`FakeOcr`) nên test chạy được trên máy chưa cài Tesseract; nhóm test thiếu thư viện (PyMuPDF, Pillow,
  python-pptx, openpyxl) được bỏ qua và ghi lý do.
- CI: `.github/workflows/ai-ci.yml` (job `extractor`, Python 3.12) chạy cùng lệnh khi `ai-document-extractor/**` thay đổi.
- **Chưa kiểm thử**: OCR Tesseract thật (chất lượng tiếng Việt/Nhật, chữ viết tay, công thức), chuyển đổi LibreOffice
  thật. Không khẳng định đọc đúng các loại nội dung này.

## Xử lý sự cố

| Triệu chứng / mã lỗi | Nguyên nhân | Cách xử lý |
|---|---|---|
| GUI Dịch vụ: Document Extractor "Chưa cấu hình" | `NEXORA_EXTRACTOR_URL` trống | Đặt `http://<IP Tailscale máy AI>:8001`, khởi động lại Server |
| "Không kết nối được (…)" hoặc "HTTP …" | Container dừng/không healthy, cổng chỉ nghe `127.0.0.1`, Tailscale chưa chạy | `docker compose ps`, `curl /health` trên máy AI, kiểm tra `AI_BIND_IP` |
| Container khởi động lại liên tục | `EXTRACTOR_MAX_MB` không phải số nguyên | Sửa biến, chạy lại |
| GUI OCR "Chưa kiểm tra được" | `/health` lỗi, hoặc extractor bản cũ chưa có `/capabilities` | Cập nhật extractor |
| GUI OCR "Không"; 503→422 `OCR_UNAVAILABLE` | Thiếu Tesseract/pytesseract, hoặc một ngôn ngữ trong `EXTRACTOR_OCR_LANGUAGES` chưa cài (ví dụ thêm `+jpn` khi chạy Python thủ công) | Cài gói thiếu hoặc sửa biến, rồi **khởi động lại** extractor |
| 422 `NO_TEXT` "… (máy AI chưa cài OCR)" | PDF quét trên máy chưa có OCR | Như dòng trên |
| PDF có trang quét nhưng câu trả lời bỏ sót trang đó; `warnings` có "… vì máy chưa cài OCR" | Máy chưa có OCR | Kiểm tra `/capabilities` → `ocr.available`, cài OCR rồi nạp lại tài liệu |
| 422 `NO_TEXT` không kèm chú thích | Tệp thật sự không có chữ, hoặc OCR không nhận ra chữ (ảnh mờ, viết tay) | Dùng bản quét rõ hơn; có thể tăng `EXTRACTOR_OCR_DPI` |
| Câu trả lời/tóm tắt báo tài liệu bị cắt | `truncated`: vượt `EXTRACTOR_MAX_PAGES`, `EXTRACTOR_MAX_OCR_PAGES`, `EXTRACTOR_OCR_SECONDS`, `EXTRACTOR_MAX_CHARS`, `EXTRACTOR_MAX_CELLS` hoặc giới hạn của workflow | Xem `warnings` bằng `curl … /extract`; tăng giới hạn (cả timeout node/Server) nếu máy đủ sức |
| Ảnh chụp nghiêng/ngược đọc sai | Thiếu gói `osd` (OSD lỗi được bỏ qua), hoặc là trang PDF (không tự xoay) | Cài `tesseract-ocr-osd`; xoay bản quét trước khi tải lên |
| 503→422 `LIBREOFFICE_UNAVAILABLE` | Image build với `INSTALL_LIBREOFFICE=false`, hoặc `soffice` không có trong `PATH` | Build lại với `true` hoặc cài LibreOffice; hoặc lưu lại thành DOCX/XLSX/PPTX |
| 422 `CONVERT_TIMEOUT` / `CONVERT_FAILED` | Tệp cũ lớn hoặc hỏng | Tăng `EXTRACTOR_LIBREOFFICE_TIMEOUT`, hoặc lưu lại bằng định dạng mới |
| 415→422 `UNSUPPORTED_FORMAT` | Đuôi không có trong `formats.py`, hoặc không có đuôi (tài liệu thư viện ngoài `AiFormats` như `gif` không còn được Server gửi đi) | Đổi sang định dạng được hỗ trợ |
| 413→422 `FILE_TOO_LARGE` | Tệp lớn hơn `EXTRACTOR_MAX_MB` | Đặt `EXTRACTOR_MAX_MB` ≥ `ai.max.pdf.mb` và `storage.max.library.mb` |
| 413→422 `IMAGE_TOO_LARGE` | Ảnh vượt `EXTRACTOR_MAX_IMAGE_PIXELS`. (Workflow 02 cũng trả `IMAGE_TOO_LARGE` khi ảnh gửi Vision > 20 MB) | Thu nhỏ ảnh |
| 422 `ENCRYPTED`, `NOT_UTF8`, `NOT_TEXT` | PDF có mật khẩu; tệp văn bản không phải UTF-8 hoặc là nhị phân | Gỡ mật khẩu; lưu lại dạng UTF-8 |
| 422 `EXTRACT_FAILED` "Không đọc được nội dung tệp" không rõ lý do | Extractor trả 403: thiếu/sai `X-Extractor-Key` | Gán Header Auth `X-Extractor-Key` đúng `EXTRACTOR_API_KEY` cho mọi node `Extract Text` |
| 422 `EXTRACT_FAILED` "Không trích xuất được nội dung tệp" | Lỗi ngoài dự kiến trong extractor (HTTP 500) | Xem log container (`docker logs studyconnect-extractor`) |
| 503 `MISSING_LIBRARY` | Cài Python thủ công thiếu `python-docx` | `pip install -r ai-document-extractor/requirements.txt` |
| 503 `EXTRACTOR_UNAVAILABLE` (n8n) | n8n không gọi được extractor, hoặc extractor 5xx không có `error` | Kiểm tra `STUDYCONNECT_EXTRACTOR_URL` của n8n và trạng thái container |
| Gửi PDF quét trong chat: "Nexora AI phản hồi quá lâu" | OCR (tới `EXTRACTOR_OCR_SECONDS` = 240 giây) cộng thời gian model vượt `ai.rag.timeout.seconds` (60) | Tăng `ai.rag.timeout.seconds` (tối đa 600) hoặc giảm `EXTRACTOR_MAX_OCR_PAGES`/`EXTRACTOR_OCR_SECONDS`; với nạp tài liệu xem `ai.ingest.timeout.seconds` |
