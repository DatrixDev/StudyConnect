# Nexora AI — Hướng dẫn (Giai đoạn 4)

Nexora là trợ lý học tập duy nhất của StudyConnect: trò chuyện thông thường, hỏi đáp theo tài liệu (RAG),
đọc tệp gửi kèm (văn phòng, văn bản, mã nguồn, ảnh) bằng trích xuất + OCR, và hiểu ảnh bằng Vision khi model hỗ trợ.

## Kiến trúc

```
Client (Swing) ──TCP v3──► Java Server (VPS)
                              │ AiChatService / AiIndexingService
                              │   └─ AiGateway: hàng đợi 3 làn, thử lại có giới hạn, ngắt mạch, hủy
                              │ ai_conversations, ai_messages, ai_jobs, ai_usage, ai_document_index (V13)
                              │
                              ├──HTTP──► n8n (máy AI, qua Tailscale)
                              │            02 - Nexora Chat & RAG (v3)  ──► Ollama /api/chat, /api/embed
                              │            01 - Document Ingestion (v3) ──► Qdrant, ai-document-extractor
                              │
                              ◄──HTTP nội bộ 8081── n8n gọi về: /rag/authorize, /rag/filter, tải tệp theo grant
```

- Client **không** gọi n8n/Ollama trực tiếp. Mọi câu hỏi đi qua Server, Server kiểm quyền rồi mới cấp **grant ngắn hạn**
  (`aig_…`) gắn với đúng người hỏi, đúng nguồn và đúng mục đích (`QUERY` hoặc `INDEX`). Session token đăng nhập không bao giờ
  rời Server; mật khẩu, token và khóa API không được đưa vào prompt.
- Câu trả lời được đẩy về Client bằng sự kiện `AI_JOB_UPDATED` (chỉ gửi cho người hỏi), nên Swing không bị chặn khi chờ AI.
- Khi Server chưa cấu hình v3 (`NEXORA_CHAT_URL` trống) hoặc Client/Server là bản cũ, Client tự dùng luồng cũ
  `AI_RAG_QUERY` (bản xem trước, không lưu lịch sử) — không mất chức năng đang chạy.

## Người dùng: trang Nexora AI

| Chức năng | Cách dùng |
|---|---|
| Hội thoại mới | Nút **Chat mới**; câu hỏi đầu tiên tạo cuộc hội thoại, tên lấy từ câu hỏi |
| Lịch sử | Cột trái: các cuộc hội thoại lưu trên Server, mới nhất ở trên; ô tìm kiếm lọc theo tên (chờ 0,3 giây sau khi gõ) |
| Đổi tên / Xóa | Nút **Tùy chọn** (⋯) cạnh cuộc hội thoại; xóa có hộp xác nhận, xóa cả tin nhắn |
| Gửi tệp | Nút đính kèm: PDF, DOCX, XLSX, PPTX, DOC, XLS, PPT, TXT, MD, CSV, JSON, XML, HTML, YAML, TEX, ảnh JPG/PNG/WEBP/BMP/TIFF, mã nguồn (java, py, c, cpp, js, ts, sql…) |
| Hỏi về tài liệu thư viện | Trang **Tài liệu học tập** (hoặc tab Tài liệu của nhóm học tập) → chọn tài liệu → **Hỏi Nexora**; Nexora tìm trong đúng tài liệu đó, trích dẫn theo trang |
| Hỏi về tệp của bài viết | Nút **Hỏi AI** trên tệp đính kèm của bài viết; Nexora đọc toàn bộ tệp |
| Dừng | Nút **Dừng** khi Nexora đang trả lời |
| Thử lại / Tạo lại | Trên câu trả lời mới nhất: lỗi thì **Thử lại**, đã trả lời thì **Tạo lại** |
| Sao chép | Nút **Sao chép** chép nguyên văn Markdown |
| Quota | Dưới danh sách: "Hôm nay đã dùng x/y lượt" (mặc định 200 lượt/người/ngày) |

Câu trả lời hiển thị Markdown an toàn: tiêu đề, đậm/nghiêng, danh sách, bảng, khối code, trích dẫn và **công thức**
(`$…$`, `$$…$$`, `\(…\)`, `\[…\]` được chuyển sang ký hiệu Unicode như `x = (-b ± √(b² - 4ac))/(2a)`).
Mọi HTML do model sinh ra bị escape; không có liên kết bấm được, không tải ảnh từ xa, không chạy script.

Nhãn trên mỗi câu trả lời cho biết **cách Nexora đã đọc nguồn** — không gộp OCR với Vision:

| Nhãn | Ý nghĩa |
|---|---|
| (không nhãn) | Trò chuyện bằng kiến thức chung |
| **Tài liệu** | Trả lời dựa trên đoạn văn tìm được trong thư viện; có mục **Nguồn tham khảo** `[1] Tên – trang n` |
| **Tệp đính kèm** | Trả lời dựa trên chữ trích từ tệp bạn gửi |
| **OCR** | Chữ được nhận dạng từ ảnh/trang quét — có thể sai chính tả, model được dặn lưu ý điều này |
| **Vision** | Model đã nhìn trực tiếp hình ảnh (chỉ khi model hỗ trợ Vision và Server bật `ai.vision.enabled`) |

Khi câu trả lời đang chờ, thẻ hiện **Đang chờ đến lượt xử lý…** (đang xếp hàng) hoặc **Nexora đang trả lời…** (đang chạy).

## Quyền và phạm vi tài liệu

- Gửi câu hỏi, tải tệp cho AI: quyền `AI_CHAT` (vai trò Người dùng có sẵn). Hạn chế tạm thời quyền `AI_CHAT` (Giai đoạn 2)
  chặn cả hai.
- Mỗi người chỉ thấy và thao tác hội thoại của mình. Mã hội thoại/tin nhắn của người khác trả `NOT_FOUND` (không lộ là có tồn tại).
- Nguồn mà AI được dùng do `AiAccess` quyết định — **một chỗ duy nhất**, dùng cho cả 3 bước:
  1. khi gửi câu hỏi (nguồn gắn kèm phải đọc được);
  2. khi n8n lọc kết quả Qdrant qua `/internal/ai/rag/filter` (chỉ nguồn người hỏi **đang** được xem);
  3. khi Server lưu câu trả lời (nguồn trích dẫn được kiểm tra lại và đặt tên từ database, không lấy tên do model viết).
- Quy tắc: tệp AI riêng chỉ của chủ sở hữu; tệp đính kèm bài viết theo quyền xem bài viết và phải đang hiển thị; tài liệu thư viện
  phải `ACTIVE` và người hỏi được xem theo phạm vi (công khai/nhóm/riêng tư). Tài liệu bị ẩn, xóa hoặc người hỏi rời nhóm sẽ bị loại
  ngay ở lần hỏi sau, kể cả khi vector cũ vẫn còn trong Qdrant.
- Nếu mọi nguồn của một câu trả lời RAG bị loại khi kiểm tra lại, câu trả lời bị chặn: "Câu trả lời dựa trên tài liệu bạn không có
  quyền xem nên đã bị chặn."

## Đồng bộ chỉ mục tài liệu (RAG)

`AiIndexingService` đồng bộ thư viện với Qdrant qua workflow 01 v3:

| Sự kiện trên tài liệu | Hành động |
|---|---|
| Được duyệt/hiển thị (`ACTIVE`) và chưa có chỉ mục | `index` (nền, làn BACKGROUND) |
| Bị xóa (`DELETED`) | `remove` – xóa mọi vector của tài liệu |
| Bị ẩn (`HIDDEN`) | không gọi n8n; bộ lọc quyền chặn ngay lúc hỏi; hiện lại không cần nạp lại |

Trạng thái từng tài liệu nằm trong `ai_document_index` (`PENDING → INDEXING → INDEXED/FAILED/REMOVED`, kèm số đoạn, số trang,
số trang OCR, số ký tự). Server GUI → **Nexora AI → Hàng đợi & chỉ mục** có:

- **Nạp tài liệu chưa có chỉ mục**: đưa mọi tài liệu đang hiển thị chưa có chỉ mục hoặc lần trước lỗi vào hàng đợi (hỏi xác nhận).
- **Lịch sử xử lý → Lập chỉ mục lại tài liệu**: nạp lại một tài liệu.

Hai thao tác này cần quyền `AI_MONITOR`, chạy trong phiên quản trị và ghi `audit_logs` (`AI_INDEX_BACKFILL`, `AI_DOCUMENT_REINDEX`).

## Hàng đợi, thử lại, ngắt mạch

`AiGateway` xử lý mọi lời gọi n8n:

- 3 làn tách biệt để việc dài không chiếm chỗ người đang hỏi: **INTERACTIVE** (câu hỏi, AI phân tích báo cáo vi phạm;
  `ai.max.concurrent.requests` luồng),
  **LEARNING** (tóm tắt, trắc nghiệm, thẻ ghi nhớ, báo cáo phân tích bảo mật; `ai.learning.max.concurrent` luồng, hàng đợi
  `ai.learning.queue.capacity`) và **BACKGROUND** (lập chỉ mục, gợi ý; một luồng).
- Hàng đợi tối đa `ai.queue.capacity`; mỗi người tối đa `ai.max.pending.per.user` câu đang chờ; vượt thì báo bận ngay.
- Chỉ thử lại lỗi tạm thời (mất kết nối, timeout, HTTP 429/502/503/504), tối đa `ai.retry.max` lần, có giãn cách.
  Lỗi nghiệp vụ (`422`, ví dụ máy AI chưa cài OCR, model chưa có) báo thẳng cho người dùng, không thử lại.
- Bộ ngắt mạch riêng cho CHAT và INGEST: sau `ai.circuit.failures` lỗi tạm thời liên tiếp thì từ chối nhanh trong
  `ai.circuit.open.seconds` giây rồi thử lại một yêu cầu.
- Hủy: câu hỏi chưa chạy bị bỏ khỏi hàng đợi; đang chạy thì ngắt lời gọi HTTP và không lưu kết quả về sau.
- Server khởi động lại: yêu cầu còn dở trong `ai_jobs` được đánh dấu `FAILED` (luồng trong bộ nhớ đã mất), người dùng bấm **Thử lại**.

## Theo dõi trên Server GUI (trang Nexora AI, quyền `AI_MONITOR`)

| Tab | Nội dung (số liệu thật, không có số giả) |
|---|---|
| Tổng quan | Model, trạng thái từng dịch vụ, hàng đợi, hạn mức; số yêu cầu 24 giờ/7 ngày và theo loại (từ `ai_jobs`, giữ qua khởi động lại); tài liệu đã lập chỉ mục, trang OCR; số nội dung học tập đã tạo; URL các workflow (từ Giai đoạn 6, xem [AI_ADMIN_GUIDE.md](AI_ADMIN_GUIDE.md#dashboard-nexora-ai-24)) |
| Hàng đợi & chỉ mục | URL workflow (ẩn query string), đang chạy/đang chờ, độ trễ, trạng thái ngắt mạch, model, Vision/OCR/LibreOffice, tổng hợp chỉ mục; bảng lỗi gần đây |
| Yêu cầu AI | Các yêu cầu TCP gần đây |
| Lịch sử xử lý | `ai_jobs`: loại, trạng thái, người dùng, đối tượng, số lần gọi, thời gian xử lý, lỗi; lọc theo loại/trạng thái |
| Theo người dùng | Lượt dùng AI của từng người trong 30 ngày (`ai_usage`) |
| Dịch vụ | n8n, Ollama, Qdrant, extractor (kiểm tra mỗi `ai.health.interval.seconds` giây), HTTP nội bộ, TCP, File Server |

Thông tin "Chưa kiểm tra"/"Chưa cấu hình" được hiện đúng như vậy khi chưa có dữ liệu.

## Cấu hình Server

Biến môi trường được ưu tiên hơn `server-data/config/server.properties`.

| Khóa | Biến môi trường | Mặc định | Ý nghĩa |
|---|---|---|---|
| `ai.chat.url` | `NEXORA_CHAT_URL` | (trống = dùng luồng v2) | Webhook `…/webhook/studyconnect/ai/v3/chat` |
| `ai.ingest.url` | `NEXORA_INGEST_URL` | (trống = không lập chỉ mục) | Webhook `…/webhook/studyconnect/ai/v3/documents/ingest` |
| `ai.health.n8n.url` | `NEXORA_N8N_HEALTH_URL` | (trống) | Ví dụ `http://<máy AI>:5678/healthz` |
| `ai.health.ollama.url` | `NEXORA_OLLAMA_URL` | (trống) | Ollama, dùng để đọc khả năng Vision của model (`/api/show`) |
| `ai.health.qdrant.url` | `NEXORA_QDRANT_URL` | (trống) | Qdrant; khóa: `NEXORA_QDRANT_API_KEY` (chỉ biến môi trường) |
| `ai.health.extractor.url` | `NEXORA_EXTRACTOR_URL` | (trống) | ai-document-extractor (`/health`, `/capabilities`) |
| `ai.chat.model` | `NEXORA_CHAT_MODEL` | (trống = model mặc định của workflow) | Model trả lời đang cài trên Ollama |
| `ai.vision.enabled` | | `true` | Cho phép gửi ảnh thẳng cho model nếu model báo có Vision |
| `ai.rag.timeout.seconds` | | `60` | Thời gian chờ mỗi câu hỏi |
| `ai.ingest.timeout.seconds` | | `300` | Thời gian chờ mỗi lần nạp tài liệu |
| `ai.max.concurrent.requests` | | `4` | Số lời gọi n8n song song |
| `ai.queue.capacity` | | `32` | Kích thước hàng đợi |
| `ai.max.pending.per.user` | | `2` | Số câu đang chờ tối đa mỗi người |
| `ai.daily.requests.per.user` | | `200` | Lượt hỏi mỗi người mỗi ngày (theo múi giờ Server) |
| `ai.retry.max` | | `1` | Số lần thử lại lỗi tạm thời |
| `ai.circuit.failures` / `ai.circuit.open.seconds` | | `5` / `30` | Bộ ngắt mạch |
| `ai.history.messages` / `ai.history.chars` | | `10` / `8000` | Lịch sử gửi kèm câu hỏi (workflow còn cắt tiếp theo `num_ctx`) |
| `ai.health.interval.seconds` | | `30` | Chu kỳ kiểm tra dịch vụ AI |
| `ai.max.pdf.mb` | | `25` | Dung lượng tối đa tệp gửi cho AI (mọi định dạng) |

Model: workflow và Server **không tải model**. Kiểm tra model đang có bằng `ollama list` trên máy AI rồi đặt
`NEXORA_CHAT_MODEL` đúng tên đó (ví dụ model Qwen đang cài). Vision chỉ bật khi `/api/show` của model trả `vision` trong
`capabilities`; nếu không, ảnh được đọc bằng OCR và nhãn là **OCR**, không phải Vision.

## Tệp gửi cho AI

- Client lọc theo phần mở rộng (`AiFormats`), Server kiểm tra lại: tên (không chứa `/`, `\`, ký tự điều khiển), dung lượng, và
  **nội dung thật** (chữ ký PDF/ZIP/OLE/PNG/JPEG/BMP/TIFF/WEBP; tệp văn bản phải là UTF-8 không có byte 0). Tệp giả đuôi bị từ chối
  và xóa ngay. MIME do Server đặt theo bảng định dạng, không tin giá trị Client gửi.
- Tệp lưu với tên ngẫu nhiên (UUID) trong `ai.upload.dir`, ghi qua tệp tạm rồi đổi tên.
- Danh sách định dạng giống nhau ở Client, Server (`AiFormats.java`), extractor (`formats.py`, có test đối chiếu) và n8n.
- Extractor: OCR chỉ cho trang cần thiết, giới hạn trang/thời gian/điểm ảnh, LibreOffice chạy cô lập — chi tiết trong
  `ai-document-extractor/README.md`. Không tuyên bố đọc đúng chữ viết tay hay công thức trong ảnh: phần này chưa được kiểm thử
  với dữ liệu thật.

## Triển khai (chủ dự án làm)

1. Sao lưu database, áp dụng **V13** (xem `docs/DATABASE_MIGRATION.md`).
2. Máy AI: build/chạy extractor mới (`ai-document-extractor/README.md`), cài Tesseract `vie`/`eng`/`jpn` (image Docker đã có sẵn).
3. n8n: import 2 workflow v3, gán credential, kích hoạt (`n8n/README.md`).
4. VPS: đặt các biến `NEXORA_*` ở bảng trên trong `server.env`, khởi động lại Server.
5. Server GUI → Nexora AI → Dịch vụ: cả 4 dịch vụ phải "Hoạt động"; → Hàng đợi & chỉ mục: **Nạp tài liệu chưa có chỉ mục**.
6. Thử bằng Client: hỏi chung, hỏi về một tài liệu thư viện, gửi PDF quét, gửi ảnh, gửi tệp `.java`; thử Dừng/Thử lại/Đổi tên/Xóa.

Hoàn tác: xóa `NEXORA_CHAT_URL`/`NEXORA_INGEST_URL` rồi khởi động lại Server — Client quay về luồng v2; dữ liệu V13 giữ nguyên.

## Kiểm thử

| Bộ test | Chạy ở đâu | Nội dung |
|---|---|---|
| `CircuitBreakerTest`, `AiGatewayTest`, `AiChatServiceTest`, `AiIndexingServiceTest`, `AiHealthMonitorTest` | máy dev/CI | hàng đợi, thử lại, ngắt mạch, hủy, quota, kiểm tra nguồn, đồng bộ chỉ mục, dò Vision/OCR |
| `InternalAiRagFilterTest`, `InternalAiHttpServerTest` | máy dev/CI | phạm vi grant, lọc quyền, chặn đường dẫn |
| `NexoraConversationSocketTest`, `NexoraAiSocketTest` | máy dev/CI | giao thức qua socket thật, IDOR, Client cũ |
| `AiFileUploadHandlerTest` | máy dev/CI | 8 loại tệp hợp lệ; tệp giả đuôi, không hỗ trợ, không UTF-8, path traversal, quá lớn, bị cắt, sai token |
| `SafeMarkdownTest`, `MathTextTest`, `AiAsianPanelTest` | máy dev/CI | HTML an toàn, công thức, giao diện hội thoại |
| `AiMySqlTest` | MySQL thử nghiệm (opt-in) | DAO V13 trên MySQL thật |
| `n8n/tests/*.test.mjs` | Node 22+ | toàn bộ Code node của 2 workflow v3 |
| `ai-document-extractor/tests` | Python 3.11+ | trích xuất PDF/PPTX/XLSX/ảnh/văn bản, OCR giả lập, đồng bộ định dạng |

Chưa kiểm thử được ở máy phát triển (không có Ollama/Qdrant/n8n/Tesseract/LibreOffice): chạy workflow thật trong n8n,
chất lượng OCR tiếng Việt/Nhật trên ảnh thật, Vision của model đang cài, chuyển DOC/XLS/PPT bằng LibreOffice.
