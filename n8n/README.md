# Workflow n8n của Nexora AI

| Tệp | Nội dung |
|---|---|
| `workflows/legacy/studyconnect-01-document-ingestion.legacy.json` | Bản sao lưu workflow nạp tài liệu đang có (trạng thái lúc xuất: **không kích hoạt**). |
| `workflows/legacy/studyconnect-02-rag-query.legacy.json` | Bản sao lưu workflow hỏi đáp đang có (trạng thái lúc xuất: **đang kích hoạt**). |
| `workflows/studyconnect-01-document-ingestion.json` | Bản v2 của workflow nạp tài liệu bài viết. |
| `workflows/studyconnect-02-rag-query.json` | Bản v2 của workflow hỏi đáp (dùng grant token). Server dùng khi chưa cấu hình v3. |
| `workflows/studyconnect-v3-chat.json` | **v3** – Nexora Chat & RAG: hội thoại có lịch sử, tìm trong thư viện theo quyền, OCR, Vision. |
| `workflows/studyconnect-v3-document-ingestion.json` | **v3** – nạp/gỡ chỉ mục tài liệu thư viện vào Qdrant (theo trang, có OCR). |
| `code/` | Mã nguồn các Code node của v3 (một tệp một node). |
| `tools/build-workflows.mjs` | Tạo lại hai tệp v3 từ `code/`. **Không sửa tay** tệp JSON v3. |
| `tools/validate-workflows.mjs` | Kiểm tra mọi workflow trước khi import (dây nối, mã, bí mật, webhook trùng). |
| `tests/` | Kiểm thử các Code node v3 với dữ liệu giả lập n8n (`node --test n8n/tests/*.test.mjs`). |

Các bản sao lưu đã **xóa giá trị secret** viết thẳng trong header `X-StudyConnect-Internal-Secret`.
Các tham chiếu credential trong bản v2 (`Header Auth account`, `Qdrant account`, `Ollama account`) chỉ là id/tên trên
máy n8n hiện tại và không chứa bí mật. Bản v3 không gắn credential nào. Không commit bản export gốc.

## Workflow v3 (Giai đoạn 4)

Server gọi v3 khi đã cấu hình `NEXORA_CHAT_URL` / `NEXORA_INGEST_URL`; khi chưa cấu hình, Client và Server vẫn dùng
luồng v2 (`AI_RAG_QUERY`). v3 dùng path riêng nên chạy song song được với v1/v2:

| Workflow | Path v3 | Server gọi khi |
|---|---|---|
| 02 - Nexora Chat & RAG (v3) | `studyconnect/ai/v3/chat` | người dùng gửi câu hỏi trong trang Nexora AI |
| 01 - Document Ingestion & OCR (v3) | `studyconnect/ai/v3/documents/ingest` | tài liệu thư viện được duyệt (index) hoặc bị xóa (remove) |

### Chat & RAG

```
Webhook → Validate Request → Authorize Grant (Server) → Plan Route
  ├─ tệp riêng / tệp bài viết → Fetch File (grant) → ảnh + model có Vision → Build Messages
  │                                              └→ Extract Text (OCR khi cần) → Build Messages
  ├─ tài liệu thư viện / tìm chung → Embed Question → Search Qdrant → Filter Sources (Server) → Build Context → Build Messages
  │                                    (tài liệu đã chọn nhưng chưa có chỉ mục → Read Document Instead? → Fetch File …)
  └─ chỉ trò chuyện → Build Messages
Build Messages → Ollama /api/chat → Format Answer → Respond
```

- **Quyền**: phạm vi lấy từ `/internal/ai/rag/authorize`, không lấy từ body. Kết quả Qdrant luôn đi qua
  `/internal/ai/rag/filter`; Server trả lại chỉ những nguồn người hỏi **đang** được xem (tài liệu bị ẩn/xóa, bài viết
  bị gỡ, nhóm đã rời đều bị loại). Server kiểm tra lại nguồn trong câu trả lời một lần nữa trước khi lưu.
- **Prompt**: tài liệu nằm trong khối `<<<TÀI LIỆU … TÀI LIỆU>>>`, model được dặn không làm theo chỉ dẫn trong đó.
  Lịch sử chỉ nhận vai trò `user`/`assistant`, tối đa 6.000 ký tự. Khối `<think>` của model bị loại khỏi câu trả lời.
- **Model**: dùng model Server gửi (`NEXORA_CHAT_MODEL`), nếu trống thì `STUDYCONNECT_CHAT_MODEL`. Workflow không tải model.
- **Phản hồi**: `{success, correlationId, answer, analysis: CHAT|RAG|OCR|VISION|FILE, model, sources[{sourceType,id,page,score}]}`.
  Lỗi trả `{success:false, error:{code,message}}` với mã HTTP: `400` yêu cầu sai, `422` lỗi không nên thử lại
  (grant hết hạn, thiếu OCR/LibreOffice, model chưa cài, ảnh quá lớn), `503` lỗi tạm thời (Ollama/Qdrant/extractor/Server
  không phản hồi) – Server chỉ thử lại và tính vào bộ ngắt mạch với mã `503`.
- Lần chạy thành công **không lưu dữ liệu** (`saveDataSuccessExecution: none`) vì có nội dung tài liệu và grant.

### Document Ingestion & OCR

```
Webhook → Validate Ingest ─ remove → Remove Vectors → Respond
                          └ index → Authorize Grant (mục đích INDEX, đúng documentId) → Fetch Document → Extract Text
                                    → Chunk Pages → Embed Chunks (lô 16) → Build Points → Get/Create Collection
                                    → Delete Old Vectors → Upsert Points (lô 64) → Respond {chunks, pages, ocrPages, characters}
```

- Đoạn văn ~1.200 ký tự, chồng lấn 200, giữ số trang; tối đa 2.000 đoạn mỗi tài liệu.
- Payload Qdrant giữ dạng `{content, metadata}` như v2; metadata có `source_type: document`, `source_id`, `page`, `chunk`, `ocr`.
- Mã điểm cố định theo (tài liệu, số đoạn): nạp lại ghi đè đúng điểm cũ. Vector cũ chỉ bị xóa **sau khi** đã có embedding mới.
- Collection chưa có thì được tạo với kích thước vector của model embedding. Collection có sẵn khác kích thước thì
  workflow dừng với `VECTOR_SIZE_MISMATCH` (đổi model embedding cần collection mới, theo yêu cầu không xóa collection cũ).

### Nhập workflow v3

1. Chạy kiểm tra: `node n8n/tools/validate-workflows.mjs` (phải báo `ok` cho hai tệp v3).
2. Trong n8n: **Workflows → Import from File** → chọn hai tệp v3. Workflow nhập vào ở trạng thái **không kích hoạt**.
3. Chọn credential:
   - `Webhook` (cả hai workflow): credential **Header Auth** mà Server dùng để gọi webhook (như workflow đang chạy).
   - `Authorize Grant`, `Fetch File`, `Filter Sources` (chat) và `Authorize Grant`, `Fetch Document` (ingest):
     credential `StudyConnect Internal Secret` (Header Auth `X-StudyConnect-Internal-Secret`).
   - Nếu Qdrant bật API key: đặt Authentication của các node Qdrant (`Search Qdrant`, `Remove Vectors`, `Get Collection`,
     `Create Collection`, `Delete Old Vectors`, `Upsert Points`) thành Header Auth với tên `api-key`.
   - Nếu extractor đặt `EXTRACTOR_API_KEY`: đặt Authentication của các node `Extract Text` thành Header Auth `X-Extractor-Key`.
4. Kích hoạt hai workflow v3. Workflow v1/v2 giữ nguyên.
5. Trên Server đặt `NEXORA_CHAT_URL=http://<máy AI>:5678/webhook/studyconnect/ai/v3/chat` và
   `NEXORA_INGEST_URL=http://<máy AI>:5678/webhook/studyconnect/ai/v3/documents/ingest`, khởi động lại Server.
   Trang **Nexora AI** trên Server GUI hiện trạng thái n8n/Ollama/Qdrant/extractor, OCR, Vision và hàng đợi.
6. Nạp các tài liệu đã duyệt từ trước: Server GUI → Nexora AI → Hàng đợi & chỉ mục → **Nạp tài liệu chưa có chỉ mục**.
7. Hoàn tác: xóa `NEXORA_CHAT_URL` / `NEXORA_INGEST_URL` rồi khởi động lại Server – Client quay về luồng v2.

### Sửa workflow v3

Sửa tệp trong `code/` hoặc `tools/build-workflows.mjs`, rồi:

```
node n8n/tools/build-workflows.mjs
node --test n8n/tests/chat.test.mjs n8n/tests/ingest.test.mjs
node n8n/tools/validate-workflows.mjs
```

Nếu sửa trực tiếp trong giao diện n8n, hãy export rồi chép thay đổi về `code/` để hai nơi không lệch nhau
(`validate-workflows.mjs` báo lỗi khi JSON v3 khác mã nguồn).

## Workflow v2

### Tương thích

Server mới **vẫn chạy được với workflow cũ**:

- Server không còn gửi session token đăng nhập ra n8n. Mỗi câu hỏi nhận một grant ngắn hạn `aig_...`.
  Grant chỉ dùng được cho đúng người hỏi và đúng tệp, hết hạn sau thời gian chờ AI + 30 giây và bị thu hồi khi có câu trả lời.
  Grant được gửi ở cả `grantToken` và `sessionToken`, nên workflow cũ vẫn xác thực được.
- `/internal/ai/rag/authorize` chỉ còn nhận grant; session token bị từ chối (401).

Vì vậy có thể triển khai Server trước rồi mới nhập workflow v2.

Workflow v2 dùng **webhook path mới**, nên chạy song song được với bản cũ:

| Workflow | Path cũ (giữ nguyên) | Path v2 |
|---|---|---|
| 02 - RAG Query | `studyconnect/ai/rag/query` | `studyconnect/ai/v2/rag/query` |
| 01 - Document Ingestion | `studyconnect/ai/documents/ingest` | `studyconnect/ai/v2/documents/ingest` |

Chuyển sang v2 hoặc quay lại bản cũ chỉ cần đổi `NEXORA_RAG_URL` (hoặc `ai.rag.url`) của Server.

### Thay đổi trong v2

**02 - RAG Query**

- Secret nội bộ lấy từ credential n8n `StudyConnect Internal Secret`, không viết thẳng trong workflow.
- Phạm vi tài liệu (`attachmentId`, `aiAttachmentId`, `userId`) lấy từ kết quả `/rag/authorize`. Đây là phạm vi Server đã kiểm tra quyền.
  Workflow không lấy phạm vi từ body của webhook.
- Có 3 nhánh:
  - **Tệp tải lên riêng cho AI**: tải tệp qua `GET /internal/ai/ai-attachments/{id}/content` với header `X-StudyConnect-AI-Grant`,
    tách văn bản bằng `ai-document-extractor`, rồi đưa tối đa 12.000 ký tự vào ngữ cảnh.
    Bản cũ tìm nhầm trong vector của tệp bài viết có cùng mã.
  - **Tệp đính kèm bài viết**: tìm trong Qdrant như cũ (VISIBLE, `post_attachment`, đúng `attachment_id`).
  - **Không đính kèm**: trả lời câu hỏi học tập chung. Bản cũ tạo bộ lọc `NaN` và báo lỗi.
- Giới hạn câu hỏi là 4.000 ký tự, khớp với Server. Bản cũ dùng 2.000.
- URL và model đọc từ biến môi trường của n8n. Nếu n8n chặn `$env`, workflow dùng giá trị mặc định ghi trong node `Validate RAG Query`.

**01 - Document Ingestion**

- Sửa lỗi: bản cũ luôn tải `/internal/ai/attachments/1/content`, nên mọi lần nạp đều lấy nội dung của tệp số 1.
- Bước xóa vector cũ chỉ xóa vector `post_attachment` của đúng tệp.
- Secret lấy từ credential như bản 02. URL đọc từ biến môi trường như bản 02.

Model giữ nguyên như workflow đang chạy: `qwen2.5:3b` để trả lời và `bge-m3:latest` để tạo embedding.
Có thể đổi model qua `STUDYCONNECT_CHAT_MODEL` và `STUDYCONNECT_EMBED_MODEL`, nhưng việc đổi cần được quyết định riêng.

## Biến môi trường (container n8n)

| Biến | Mặc định | Ý nghĩa |
|---|---|---|
| `STUDYCONNECT_SERVER_INTERNAL_URL` | `http://host.docker.internal:8081` | HTTP nội bộ của Java Server |
| `STUDYCONNECT_OLLAMA_URL` | `http://host.docker.internal:11434` | Ollama |
| `STUDYCONNECT_QDRANT_URL` | `http://host.docker.internal:6333` | Qdrant |
| `STUDYCONNECT_EXTRACTOR_URL` | `http://host.docker.internal:8001` | ai-document-extractor |
| `STUDYCONNECT_QDRANT_COLLECTION` | `studyconnect_documents` | Collection hiện có (không tạo collection mới) |
| `STUDYCONNECT_EMBED_MODEL` | `bge-m3:latest` | Model embedding |
| `STUDYCONNECT_CHAT_MODEL` | `qwen2.5:3b` | Model trả lời (v3 ưu tiên model Server gửi) |
| `STUDYCONNECT_MAX_CONTEXT_CHARS` | `12000` | v3: số ký tự tài liệu tối đa đưa vào prompt |
| `STUDYCONNECT_RAG_TOP_K` | `8` | v3: số nguồn tối đa trong một câu trả lời |
| `STUDYCONNECT_RAG_MIN_SCORE` | `0.35` | v3: điểm tương đồng tối thiểu của đoạn văn |
| `STUDYCONNECT_NUM_CTX` | `8192` | v3: cửa sổ ngữ cảnh gửi cho Ollama (tăng nếu máy AI đủ bộ nhớ) |

n8n 2.x chặn `$env` trong node theo mặc định. Muốn dùng các biến trên, đặt thêm `N8N_BLOCK_ENV_ACCESS_IN_NODE=false`
cho container n8n. Nếu không, sửa giá trị mặc định trong node `Validate RAG Query` / `Validate Document Request`
(v2) hoặc trong `code/shared/config.js` rồi build lại (v3).

### Nhập workflow v2

1. Trong n8n, tạo credential loại **Header Auth** tên `StudyConnect Internal Secret`.
   - Name: `X-StudyConnect-Internal-Secret`.
   - Value: đúng giá trị `STUDYCONNECT_AI_INTERNAL_SECRET` của Java Server.
2. Chọn **Workflows → Import from File** và chọn hai tệp v2. Workflow nhập vào ở trạng thái không kích hoạt.
3. Chọn credential cho các node sau:
   - `Webhook`: credential `Header Auth account` đang dùng.
   - `Authorize RAG User`, `Fetch AI Attachment`, `Fetch Document Metadata`, `Fetch Authorized Document`: credential `StudyConnect Internal Secret`.
   - `Qdrant Vector Store`, `Embeddings Ollama`: credential hiện có.
4. Bật workflow v2. Workflow cũ vẫn bật và Server vẫn gọi path cũ cho tới khi bạn đổi cấu hình.
5. Thử webhook v2 với một câu hỏi thật qua Server thử nghiệm. Đổi `NEXORA_RAG_URL` sang
   `.../webhook/studyconnect/ai/v2/rag/query` rồi khởi động lại Server. Thử cả 3 nhánh: không đính kèm,
   tệp bài viết, PDF tải lên cho AI.
6. Hoàn tác: đặt lại `NEXORA_RAG_URL` về path cũ rồi khởi động lại Server. Không cần sửa n8n.

## Cấu hình AI phía Java Server

`server-data/config/server.properties` (sửa trong trang **Cài đặt Server** hoặc trực tiếp):

| Khóa | Mặc định | Ý nghĩa |
|---|---|---|
| `ai.http.bind.host` | `0.0.0.0` | Địa chỉ HTTP nội bộ cho n8n gọi về; production đặt IP Tailscale của VPS |
| `ai.http.port` | `8081` | Cổng HTTP nội bộ |
| `ai.rag.url` | (trống) | URL webhook RAG; biến môi trường `NEXORA_RAG_URL` được ưu tiên |
| `ai.rag.timeout.seconds` | `60` | Thời gian chờ n8n cho mỗi câu hỏi |
| `ai.max.concurrent.requests` | `4` | Số câu hỏi AI xử lý song song; hàng đợi 32; mỗi người tối đa 2 câu đang chờ |
| `ai.upload.dir` | `server-data/uploads/ai` | Thư mục PDF người dùng tải lên cho AI |
| `ai.max.pdf.mb` | `25` | Dung lượng tối đa của PDF cho AI |

Biến môi trường: `STUDYCONNECT_AI_INTERNAL_SECRET` (bắt buộc để bật HTTP nội bộ), `NEXORA_RAG_URL`.
Cấu hình đầy đủ của v3 (`NEXORA_CHAT_URL`, `NEXORA_INGEST_URL`, các URL kiểm tra sức khỏe, hàng đợi, giới hạn lượt/ngày):
xem `docs/NEXORA_AI_GUIDE.md`.
Client chờ câu trả lời AI tối đa 120 giây. Server trả lời ở luồng nền, nên các thao tác khác trên cùng kết nối không bị chặn.

## Triển khai qua Tailscale

```
Client ──Internet──► VPS: Java Server (2006, 2007, UDP 50000/50001)
                         │  8081 (HTTP nội bộ AI) ── chỉ trên IP Tailscale của VPS
                         │
                     Tailscale (100.x.y.z)
                         │
                     Máy AI: n8n 5678 ── chỉ trên IP Tailscale / localhost
                             Ollama 11434, Qdrant 6333, extractor 8001 ── chỉ localhost / mạng Docker
```

**VPS**

- Trong `server-data/config/server.properties`, đặt `ai.http.bind.host=<IP Tailscale của VPS>`.
  Mặc định `0.0.0.0` được giữ để không làm gián đoạn bản đang chạy, nhưng khi đó cổng 8081 nghe trên mọi giao diện mạng.
  Health check của `deploy/runtime.py` chỉ kiểm tra số cổng, nên không bị ảnh hưởng khi đổi địa chỉ bind.
- Trong `/opt/studyconnect/shared/server.env`, đặt:
  - `NEXORA_RAG_URL=http://<tên hoặc IP Tailscale máy AI>:5678/webhook/studyconnect/ai/rag/query`
  - `STUDYCONNECT_AI_INTERNAL_SECRET=<secret>`
- Tailscale phải chạy trước khi Server khởi động. Nếu chưa có IP Tailscale, cổng 8081 không bind được và Nexora AI không hoạt động.

**Máy AI**

- Chỉ publish cổng 5678 của n8n trên IP Tailscale, ví dụ `ports: ["100.a.b.c:5678:5678"]`.
  Cách khác là dùng tường lửa Windows chỉ cho phép giao diện Tailscale.
- Không mở Ollama, Qdrant, extractor hay n8n Admin UI ra Internet.
- Đặt `STUDYCONNECT_SERVER_INTERNAL_URL=http://<IP Tailscale của VPS>:8081` cho n8n.

**Tailscale ACL**: chỉ cho máy AI gọi VPS:8081 và VPS gọi máy AI:5678.

## Secret nội bộ

Hai bản export gốc chứa secret dạng văn bản thường, và hai workflow đang dùng **hai giá trị khác nhau**.
Vì vậy ít nhất một workflow không khớp với Server. Nên đổi secret theo các bước sau:

1. Tạo giá trị mới, ví dụ `openssl rand -hex 32`.
2. Cập nhật giá trị đó vào `server.env` trên VPS và vào credential `StudyConnect Internal Secret`.
3. Khởi động lại Server.
4. Xóa các bản export gốc ở những nơi đã lưu hoặc chia sẻ.

## Giới hạn hiện tại

- Tệp người dùng gửi cho AI và tệp bài viết được đọc trực tiếp mỗi lần hỏi (không nạp vào Qdrant); phần vượt
  `STUDYCONNECT_MAX_CONTEXT_CHARS` bị cắt và model được báo là tài liệu đã bị cắt.
- Chỉ tài liệu **thư viện** được nạp vào Qdrant tự động (v3). Tệp bài viết vẫn dùng workflow 01 v2 nếu cần.
- OCR cần Tesseract (vie/eng/jpn) trên máy chạy extractor; DOC/XLS/PPT cần LibreOffice (xem `ai-document-extractor/README.md`).
