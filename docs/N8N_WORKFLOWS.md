# Workflow n8n của Nexora AI — Tổng quan vận hành

Tài liệu này là **bản tóm tắt cho người vận hành**: có những workflow nào, Server gọi workflow nào, cách import an toàn và
bảng xử lý sự cố. Sơ đồ node, định dạng yêu cầu/phản hồi và chi tiết từng workflow nằm trong
[`n8n/README.md`](../n8n/README.md). Trích xuất tài liệu và OCR: [OCR_GUIDE.md](OCR_GUIDE.md).

> **Máy AI và VPS production:** không import, sửa, kích hoạt, tắt hay xóa workflow trên n8n production, và không đổi
> biến `NEXORA_*` trên VPS khi chưa có đồng ý của chủ dự án. Các bước dưới đây là quy trình để chủ dự án (hoặc người
> được giao) tự làm.

## Danh sách workflow

Mọi workflow nhận `POST http://<máy AI>:5678/webhook/<path>`, xác thực bằng Header Auth và trả lời qua node `Respond`.
Tệp nằm trong `n8n/workflows/`; tên trong n8n đều bắt đầu bằng `StudyConnect - `.

| # | Tên trong n8n | Tệp | Path webhook | Server gọi (lớp → khóa / biến môi trường) |
|---|---|---|---|---|
| 01 | `01 - Document Ingestion & OCR (v3)` | `studyconnect-v3-document-ingestion.json` | `studyconnect/ai/v3/documents/ingest` | `AiIndexingService` → `ai.ingest.url` / `NEXORA_INGEST_URL` |
| 02 | `02 - Nexora Chat & RAG (v3)` | `studyconnect-v3-chat.json` | `studyconnect/ai/v3/chat` | `AiChatService` → `ai.chat.url` / `NEXORA_CHAT_URL` |
| 03 | `03 - Generate Quiz (v3)` | `studyconnect-v3-generate-quiz.json` | `studyconnect/ai/v3/learning/quiz` | `LearningGenerator` → `ai.quiz.url` / `NEXORA_QUIZ_URL` |
| 04 | `04 - Generate Flashcard (v3)` | `studyconnect-v3-generate-flashcard.json` | `studyconnect/ai/v3/learning/flashcard` | `LearningGenerator` → `ai.flashcard.url` / `NEXORA_FLASHCARD_URL` |
| 05 | `05 - Summarize Document (v3)` | `studyconnect-v3-summarize-document.json` | `studyconnect/ai/v3/learning/summary` | `LearningGenerator` → `ai.summary.url` / `NEXORA_SUMMARY_URL` |
| 06 | `06 - Recommend Document (v3)` | `studyconnect-v3-recommend-document.json` | `studyconnect/ai/v3/learning/recommend` | `RecommendationService` → `ai.recommend.url` / `NEXORA_RECOMMEND_URL` |
| 07 | `07 - Content Moderation (v3)` | `studyconnect-v3-content-moderation.json` | `studyconnect/ai/v3/insight/moderation` | `InsightService` → `ai.moderation.url` / `NEXORA_MODERATION_URL` |
| 08 | `08 - Security Analysis (v3)` | `studyconnect-v3-security-analysis.json` | `studyconnect/ai/v3/insight/security` | `InsightService` → `ai.security.url` / `NEXORA_SECURITY_URL` |

Biến môi trường được ưu tiên hơn khóa trong `server-data/config/server.properties` (`ServerConfig.aiSetting`). URL để trống
nghĩa là chức năng đó tắt: Server không gọi workflow (chat quay về luồng v2, học tập/quản trị báo "chưa cấu hình").

### Workflow gọi tới đâu

Địa chỉ Ollama, Qdrant, extractor và HTTP nội bộ của Server lấy từ biến `STUDYCONNECT_*` của container n8n (giá trị mặc
định trong `n8n/code/shared/config.js`). Model trả lời: Server gửi `NEXORA_CHAT_MODEL` nếu đã đặt, nếu không workflow
dùng `STUDYCONNECT_CHAT_MODEL`. Model embedding: `STUDYCONNECT_EMBED_MODEL`. Workflow và Server **không tải model**.

| # | Ollama | Qdrant (`STUDYCONNECT_QDRANT_COLLECTION`) | Extractor | Server `/internal/ai/…` | Timeout workflow / Server |
|---|---|---|---|---|---|
| 01 | `/api/embed` | đọc/tạo collection, `points/delete`, ghi `points` | `/extract` | `rag/authorize`, `documents/{id}/content` | không đặt / `ai.ingest.timeout.seconds` (300) |
| 02 | `/api/embed`, `/api/chat` | `points/query` | `/extract` | `rag/authorize`, `rag/filter`, `ai-attachments/{id}/content`, `attachments/{id}/content`, `documents/{id}/content` | không đặt / `ai.rag.timeout.seconds` (60) |
| 03, 04 | `/api/chat` (format JSON schema) | — | `/extract` | `rag/authorize`, nội dung tệp khi nguồn là tệp | 590 giây / `ai.learning.timeout.seconds` (600) |
| 05 | `/api/chat` | — | `/extract` | `rag/authorize`, nội dung tệp | 1780 giây / `ai.summary.timeout.seconds` (1800) |
| 06 | `/api/embed` | `points/query` | — | `rag/authorize` | 55 giây / 60 giây (cố định trong `LearningSettings`) |
| 07 | `/api/chat` (format JSON schema) | `points/scroll` (trích đoạn tài liệu) | — | — | 290 giây / `ai.insight.timeout.seconds` (300) |
| 08 | `/api/chat` | — | — | — | 290 giây / `ai.insight.timeout.seconds` (300) |

"Timeout workflow" là `settings.executionTimeout` trong JSON (**Settings → Timeout Workflow** trong n8n), luôn thấp hơn
timeout của Server. Mọi workflow v3 đặt `saveDataSuccessExecution: none` (không lưu dữ liệu lần chạy thành công).

### Credential cần gán sau khi import

JSON v3 **không chứa credential**; gán tay theo tên node:

| # | Bắt buộc | Tùy chọn |
|---|---|---|
| 01 | `Webhook`: Header Auth của webhook; `Authorize Grant`, `Fetch Document`: `StudyConnect Internal Secret` | Qdrant có API key: `Remove Vectors`, `Get Collection`, `Create Collection`, `Delete Old Vectors`, `Upsert Points` → Header Auth `api-key`. Extractor có `EXTRACTOR_API_KEY`: `Extract Text` → Header Auth `X-Extractor-Key` |
| 02 | `Webhook`; `Authorize Grant`, `Fetch File`, `Filter Sources`: `StudyConnect Internal Secret` | `Search Qdrant` → `api-key`; `Extract Text` → `X-Extractor-Key` |
| 03, 04, 05 | `Webhook`; `Authorize Grant`, `Fetch File`: `StudyConnect Internal Secret` | `Extract Text` → `X-Extractor-Key` |
| 06 | `Webhook`; `Authorize Grant`: `StudyConnect Internal Secret` | `Search Qdrant` → `api-key` |
| 07 | `Webhook` | `Scroll Document` → `api-key` |
| 08 | `Webhook` | — |

- **Header Auth của webhook** (trên máy hiện tại là credential `Header Auth account`): tên header phải bằng
  `NEXORA_RAG_AUTH_HEADER` của Server (mặc định `X-StudyConnect-Secret`), giá trị bằng `NEXORA_RAG_AUTH_VALUE`, nếu biến
  này trống thì bằng `STUDYCONNECT_AI_INTERNAL_SECRET` (`AiSettings`).
- **`StudyConnect Internal Secret`**: Header Auth, tên `X-StudyConnect-Internal-Secret`, giá trị bằng
  `STUDYCONNECT_AI_INTERNAL_SECRET` của Server. Mỗi lời gọi còn kèm grant ngắn hạn `aig_…` do Server cấp.
- Gán credential là thay đổi riêng của máy n8n: **không** export ngược vào repo (validator báo lỗi nếu JSON v3 có credential).

### Workflow v2 và bản sao lưu cũ

| Tệp | Tên trong n8n | Path | Server gọi | Ghi chú |
|---|---|---|---|---|
| `studyconnect-02-rag-query.json` | `StudyConnect - 02 - RAG Query (v2 grant)` | `studyconnect/ai/v2/rag/query` | `NexoraRagService` → `ai.rag.url` / `NEXORA_RAG_URL` (luồng `AI_RAG_QUERY`) | Dùng khi chưa có `NEXORA_CHAT_URL`. Credential: `Header Auth account`; `Authorize RAG User`, `Fetch AI Attachment`: `StudyConnect Internal Secret` |
| `studyconnect-01-document-ingestion.json` | `StudyConnect - 01 - Document Ingestion (v2)` | `studyconnect/ai/v2/documents/ingest` | Không có khóa nào trong mã Server gọi path này | Node `Qdrant Vector Store`, `Embeddings Ollama` dùng credential `Qdrant account`, `Ollama account` có sẵn |
| `legacy/studyconnect-02-rag-query.legacy.json` | `StudyConnect - 02 - RAG Query` | `studyconnect/ai/rag/query` | Mặc định của `NEXORA_RAG_URL` khi để trống (`localhost:5678`) | Bản sao lưu; lúc xuất **đang kích hoạt**; đã xóa secret |
| `legacy/studyconnect-01-document-ingestion.legacy.json` | `StudyConnect - 01 - Document Ingestion` | `studyconnect/ai/documents/ingest` | — | Bản sao lưu; lúc xuất không kích hoạt; có lỗi luôn tải tệp số 1 |

Hai tệp `legacy/` còn giữ trường `id` của workflow gốc và chỉ để tham khảo: **không import** để tránh trùng hoặc ghi đè
workflow đang chạy. `validate-workflows.mjs` không kiểm tra thư mục `legacy/`. Chi tiết v2: [n8n/README.md → Workflow v2](../n8n/README.md#workflow-v2).

## Mạng và bảo mật

- Server → n8n: cổng 5678 của n8n chỉ nghe trên IP Tailscale/localhost của máy AI. n8n → Server: HTTP nội bộ `ai.http.port`
  (mặc định 8081), production đặt `ai.http.bind.host` = IP Tailscale của VPS. HTTP nội bộ chỉ chạy khi có
  `STUDYCONNECT_AI_INTERNAL_SECRET`.
- Ollama (11434), Qdrant (6333), extractor (8001) chỉ trên localhost/mạng Docker hoặc Tailscale, không mở ra Internet.
  Tailscale ACL: chỉ máy AI gọi VPS:8081 và VPS gọi máy AI:5678. Chi tiết: [n8n/README.md → Triển khai qua Tailscale](../n8n/README.md#triển-khai-qua-tailscale).
- Đổi secret nội bộ: [n8n/README.md → Secret nội bộ](../n8n/README.md#secret-nội-bộ).

## Biến môi trường

**Container n8n** (tạo `n8n/.env` từ `n8n/.env.example`, không commit; `deploy/ai-stack/docker-compose.yml` nạp tệp này):

- `N8N_BLOCK_ENV_ACCESS_IN_NODE=false` — n8n 2.x chặn `$env` trong Code node theo mặc định; khi bị chặn, workflow dùng giá
  trị mặc định trong `code/shared/config.js` (trỏ `host.docker.internal`).
- `EXECUTIONS_TIMEOUT_MAX=3600` — giới hạn trên của Timeout Workflow (workflow 05 dùng 1780 giây).
- `STUDYCONNECT_SERVER_INTERNAL_URL` (production: `http://<IP Tailscale của VPS>:8081`), `STUDYCONNECT_OLLAMA_URL`,
  `STUDYCONNECT_QDRANT_URL`, `STUDYCONNECT_EXTRACTOR_URL`, `STUDYCONNECT_QDRANT_COLLECTION`, `STUDYCONNECT_EMBED_MODEL`,
  `STUDYCONNECT_CHAT_MODEL`, `STUDYCONNECT_MAX_CONTEXT_CHARS`, `STUDYCONNECT_RAG_TOP_K`, `STUDYCONNECT_RAG_MIN_SCORE`,
  `STUDYCONNECT_NUM_CTX`, `STUDYCONNECT_OLLAMA_THINK` — mặc định và ý nghĩa: [n8n/README.md → Biến môi trường](../n8n/README.md#biến-môi-trường-container-n8n).
- Không đặt secret trong `.env`: secret nội bộ, khóa Qdrant/extractor nằm trong Credential của n8n.

**Server** (`/opt/studyconnect/shared/server.env` trên VPS, hoặc khóa tương ứng trong `server.properties`):

| Biến | Khóa | Dùng cho |
|---|---|---|
| 8 biến URL ở bảng [Danh sách workflow](#danh-sách-workflow) | `ai.*.url` | Bật từng workflow v3 |
| `NEXORA_RAG_URL` | `ai.rag.url` | Workflow RAG v2/cũ |
| `NEXORA_CHAT_MODEL` | `ai.chat.model` | Model gửi kèm yêu cầu chat, học tập, quản trị; GUI kiểm tra model có trong Ollama |
| `NEXORA_N8N_HEALTH_URL` | `ai.health.n8n.url` | Ví dụ `http://<máy AI>:5678/healthz` |
| `NEXORA_OLLAMA_URL`, `NEXORA_QDRANT_URL`, `NEXORA_EXTRACTOR_URL` | `ai.health.*.url` | Chỉ để Server dò trạng thái (`/api/version` + `/api/show`, `/healthz`, `/health` + `/capabilities`) |
| `NEXORA_QDRANT_API_KEY` | (chỉ biến môi trường) | Header `api-key` khi dò Qdrant |
| `STUDYCONNECT_AI_INTERNAL_SECRET` | (chỉ biến môi trường) | Secret HTTP nội bộ và giá trị mặc định của header webhook |
| `NEXORA_RAG_AUTH_HEADER`, `NEXORA_RAG_AUTH_VALUE` | (chỉ biến môi trường) | Tên/giá trị header Server gửi tới webhook |
| `NEXORA_N8N_API_URL`, `NEXORA_N8N_API_KEY` | `backup.n8n.api.url` | Sao lưu workflow qua API n8n (`docs/BACKUP_RESTORE.md`) |

## Quy trình import

1. **Xin đồng ý của chủ dự án** nếu làm trên n8n production; ghi lại workflow nào sẽ được import và kích hoạt.
2. **Kiểm tra trên máy dev** (không cần n8n): `node n8n/tools/validate-workflows.mjs` phải in `ok` cho mọi tệp sẽ import;
   chạy test Code node (mục [Sinh và kiểm tra JSON](#sinh-và-kiểm-tra-json)).
3. **Sao lưu workflow đang có**, chọn một trong các cách:
   - n8n UI: mở từng workflow đang kích hoạt → **Download**.
   - Trên máy AI: `n8n export:workflow --all` trong container n8n (`deploy/ai-stack/README.md`).
   - Server: bản sao lưu có `n8n/workflows.json` khi đã đặt `NEXORA_N8N_API_URL`/`NEXORA_N8N_API_KEY`.

   Bản export của n8n có thể chứa secret viết thẳng trong node: không commit, không chia sẻ.
4. **Import**: n8n → **Workflows → Import from File**, chọn tệp `studyconnect-v3-*.json`. Tệp v3 không có `id` nên tạo
   workflow mới ở trạng thái **không kích hoạt**. Không ghi đè, đổi tên, tắt hay xóa workflow đang chạy; không import
   `legacy/`; không import cùng một tệp hai lần (hai workflow cùng path webhook).
5. **Gán credential** theo bảng [Credential cần gán](#credential-cần-gán-sau-khi-import).
6. **Biến môi trường n8n**: kiểm tra `n8n/.env` (mục trên) rồi khởi động lại container n8n. Nếu không bỏ chặn `$env`, sửa
   giá trị trong `n8n/code/shared/config.js`, build lại và import lại.
7. **Kích hoạt** (sau bước 2 và khi đã được đồng ý). Path v3 tách riêng nên v1/v2 vẫn chạy; Server chưa gọi workflow mới cho
   tới khi đặt URL ở bước 8.
8. **Server**: đặt biến URL tương ứng = `http://<máy AI>:5678/webhook/<path>` trong `server.env`, khởi động lại Server.
   Nên thử trên Server thử nghiệm trước khi đổi VPS.
9. **Kiểm tra trên GUI Server → Quản lý Nexora AI** (quyền `AI_MONITOR`):

   | Tab | Phải thấy |
   |---|---|
   | Tổng quan | "Model đang dùng", "Dịch vụ n8n/Ollama/Qdrant/Document Extractor", dòng "Gợi ý kiểm duyệt (NEXORA_MODERATION_URL)", "Phân tích bảo mật (NEXORA_SECURITY_URL)", "AI HTTP nội bộ", "Khóa nội bộ STUDYCONNECT_AI_INTERNAL_SECRET" |
   | Hàng đợi & chỉ mục | "Workflow hỏi đáp (NEXORA_CHAT_URL)", "… nạp tài liệu", "… tóm tắt", "… trắc nghiệm", "… thẻ ghi nhớ", "… gợi ý tài liệu": URL (đã bỏ query string) thay vì "Chưa cấu hình"; "Circuit CHAT/INGEST/…": "Bình thường"; "Model trả lời … (đã cài)"; OCR; LibreOffice |
   | Dịch vụ | n8n, Ollama, Qdrant, Document Extractor: "Hoạt động" (kiểm tra mỗi `ai.health.interval.seconds` giây) |

10. Thử bằng Client đúng chức năng vừa bật (hỏi đáp, nạp tài liệu, học tập, kiểm duyệt). Workflow 01: GUI → Hàng đợi &
    chỉ mục → **Nạp tài liệu chưa có chỉ mục**.
11. **Hoàn tác**: xóa biến URL tương ứng rồi khởi động lại Server (chat quay về v2, các tính năng khác tự tắt). Nếu cần,
    tắt (không xóa) workflow mới trong n8n.

Chi tiết từng nhóm: [Nhập workflow v3](../n8n/README.md#nhập-workflow-v3), [Nhập workflow học tập](../n8n/README.md#nhập-workflow-học-tập),
[Nhập workflow quản trị](../n8n/README.md#nhập-workflow-quản-trị).

## Sinh và kiểm tra JSON

Tệp `studyconnect-v3-*.json` được sinh từ mã nguồn, **không sửa tay**:

| Lệnh (chạy ở thư mục gốc repo, Node 22+) | Tác dụng |
|---|---|
| `node n8n/tools/build-workflows.mjs` | Ghi lại 8 tệp v3 từ `n8n/code/` (mỗi Code node một tệp; `code/shared/config.js` ghép vào node kiểm tra đầu vào, phần dùng chung ghép theo `INCLUDES`) |
| `node n8n/tools/build-workflows.mjs --check` | Chỉ so sánh, báo tệp nào khác mã nguồn (thoát mã 1) |
| `node n8n/tools/validate-workflows.mjs` | Kiểm tra mọi `workflows/*.json`: JSON hợp lệ, tên node không trùng, dây nối và `$('Tên node')` trỏ tới node có thật, Code node biên dịch được, không có grant/Bearer/JWT/mật khẩu/khóa API, path webhook không trùng, v3 khớp `n8n/code` |
| `node --test n8n/tests/chat.test.mjs n8n/tests/ingest.test.mjs n8n/tests/learn.test.mjs n8n/tests/insight.test.mjs` | Chạy Code node với dữ liệu giả lập n8n (`tests/harness.mjs`, `$env` bị chặn như n8n 2.x) |

- Kết quả validator: `ok` = đạt; `!` = cảnh báo (tệp v2 còn tham chiếu credential theo id, không chứa bí mật); `x` = lỗi.
  Với tệp v3, credential gắn trong node là **lỗi**.
- CI: `.github/workflows/ai-ci.yml` chạy validator và bốn tệp test khi `n8n/**` thay đổi.
- Sửa trực tiếp trong n8n UI thì phải chép thay đổi về `n8n/code/` rồi build, nếu không validator báo
  "Khác mã nguồn trong n8n/code". Xem [n8n/README.md → Sửa workflow v3](../n8n/README.md#sửa-workflow-v3).

## Xử lý sự cố

### Server phân loại phản hồi webhook (`HttpAiTransport`, `AiGateway`)

| Phản hồi | Mã lỗi Server | Thử lại (`ai.retry.max`) | Tính vào ngắt mạch | Người dùng thấy |
|---|---|---|---|---|
| 400, 422 và 4xx khác (trừ 401/403/404/429) | `REJECTED` | Không | Không | `error.message` của workflow |
| 429, 502, 503, 504; không kết nối được | `UNAVAILABLE` | Có | Có | "Không kết nối được Nexora AI…" |
| Quá timeout của Server | `TIMEOUT` | Có | Có | "Nexora AI phản hồi quá lâu…" |
| 401, 403 | `UPSTREAM` "Workflow từ chối xác thực của Server" | Không | Có | "Nexora AI gặp lỗi khi xử lý yêu cầu…" |
| 404 | `UPSTREAM` "Không tìm thấy webhook (HTTP 404) — workflow chưa được kích hoạt?" | Không | Có | như trên |
| 500 (và 5xx khác 502/503/504) | `UPSTREAM` "Workflow lỗi (HTTP …)" | Không | Có | như trên |
| 2xx nhưng không phải JSON object, hoặc > 4 MB | `BAD_RESPONSE` | Không | Có | như trên |

Ngắt mạch riêng cho từng nhóm `CHAT`, `INGEST`, `LEARNING`, `RECOMMEND`, `INSIGHT`: sau `ai.circuit.failures` (5) lỗi liên
tiếp thì từ chối nhanh trong `ai.circuit.open.seconds` (30) giây. Lỗi gần đây: GUI → Hàng đợi & chỉ mục; lịch sử: tab
**Lịch sử xử lý** (`ai_jobs`).

### Bảng sự cố

| Triệu chứng / mã lỗi | Nguyên nhân | Cách xử lý |
|---|---|---|
| GUI ghi "Chưa cấu hình" cho workflow; Client báo chưa cấu hình | Biến URL trống | Đặt biến trong `server.env`, khởi động lại Server |
| `Không tìm thấy webhook (HTTP 404)` | Workflow chưa kích hoạt hoặc sai path | Đối chiếu path ở bảng trên; kích hoạt (khi được đồng ý) |
| `Workflow từ chối xác thực của Server (HTTP 401/403)` | Credential Header Auth của node `Webhook` khác header Server gửi | Đặt đúng tên/giá trị theo `NEXORA_RAG_AUTH_HEADER` / `NEXORA_RAG_AUTH_VALUE` (hoặc `STUDYCONNECT_AI_INTERNAL_SECRET`) |
| 503 `SERVER_UNAVAILABLE` "Không xác minh được quyền với Server StudyConnect" | n8n không gọi được `/internal/ai/rag/authorize`: sai credential `StudyConnect Internal Secret` (Server trả 403), Server đang bảo trì (503), 8081 chưa bind (Tailscale chưa chạy), hoặc `$env` bị chặn nên dùng URL mặc định | Kiểm tra credential, `STUDYCONNECT_SERVER_INTERNAL_URL`, `N8N_BLOCK_ENV_ACCESS_IN_NODE=false`, `ai.http.bind.host`; GUI Tổng quan → "AI HTTP nội bộ" |
| 422 `GRANT_EXPIRED` | Grant `aig_…` hết hạn/đã thu hồi (Server trả 401). Hạn = timeout × (số lần thử + 1) + 30 giây (chat) hoặc + 60 giây (nạp, học tập) | Người dùng gửi lại; nếu lặp lại, tăng timeout tương ứng của Server |
| 422 `WRONG_PURPOSE` / `SCOPE_MISMATCH` | Grant không đúng mục đích hoặc không khớp nguồn | Lỗi tích hợp Server–workflow: kiểm tra Server và workflow cùng phiên bản |
| 422 `MODEL_NOT_FOUND` "Model … chưa được cài trên máy AI" | `NEXORA_CHAT_MODEL`/`STUDYCONNECT_CHAT_MODEL` không có trong Ollama (Ollama trả 404) | `ollama list` trên máy AI, đặt đúng tên; GUI hiện "(chưa có trong Ollama)" |
| 422 `EMBED_MODEL_NOT_FOUND` (01); 503 `EMBEDDING_UNAVAILABLE` (02) | Thiếu model embedding hoặc Ollama lỗi khi `/api/embed` (workflow 02 không phân biệt hai trường hợp) | Kiểm tra `STUDYCONNECT_EMBED_MODEL` có trong `ollama list` |
| 422 `VISION_UNSUPPORTED` | Model không đọc được ảnh | Đổi model có Vision hoặc đặt `ai.vision.enabled=false` (ảnh sẽ đi qua OCR) |
| 503 `MODEL_UNAVAILABLE` / `EMPTY_ANSWER` | Ollama bận, lỗi hoặc trả lời rỗng | Kiểm tra Ollama trên máy AI; Server tự thử lại |
| 503 `SEARCH_UNAVAILABLE`, `QDRANT_UNAVAILABLE`, `QDRANT_CREATE_FAILED`, `QDRANT_DELETE_FAILED`, `QDRANT_UPSERT_FAILED` | Qdrant không chạy, sai URL, hoặc bật API key mà node chưa có Header Auth `api-key` | Kiểm tra Qdrant (`/healthz`), `STUDYCONNECT_QDRANT_URL`, credential các node Qdrant |
| 422 `VECTOR_SIZE_MISMATCH` | Đổi model embedding khác kích thước vector của collection | Không xóa collection cũ; dùng collection mới (`STUDYCONNECT_QDRANT_COLLECTION`) rồi nạp lại — cần chủ dự án quyết định |
| 503 `EXTRACTOR_UNAVAILABLE`; 422 `OCR_UNAVAILABLE`, `LIBREOFFICE_UNAVAILABLE`, `UNSUPPORTED_FORMAT`, `EXTRACT_FAILED`… | Lỗi từ ai-document-extractor | Xem [OCR_GUIDE.md → Xử lý sự cố](OCR_GUIDE.md#xử-lý-sự-cố) |
| 503 `FILE_UNAVAILABLE` | Không tải được tệp từ Server (grant/secret sai, tệp bị gỡ, mất kết nối) | Kiểm tra credential của `Fetch File`/`Fetch Document`, kết nối tới 8081 |
| 422 `NO_TEXT`, `PAGE_RANGE_EMPTY`, `NO_ITEMS` (03–05) | Tài liệu/khoảng trang không có chữ; model không tạo được mục hợp lệ | Chọn nguồn khác, thử lại hoặc đổi chủ đề/model |
| 502 `BAD_MODEL_OUTPUT` (07) | Model trả đánh giá không phải JSON hợp lệ | Server coi 502 là lỗi tạm thời và thử lại; lặp lại thường xuyên thì cân nhắc model khác |
| `Quá thời gian chờ workflow` (`TIMEOUT`) | Model/OCR chạy lâu hơn timeout của Server | Tăng khóa timeout của Server (`ai.rag.timeout.seconds` 10–600, `ai.ingest.timeout.seconds` 30–1800, `ai.learning.timeout.seconds` 30–3600, `ai.summary.timeout.seconds` 60–7200, `ai.insight.timeout.seconds` 30–1800) và Timeout Workflow tương ứng (≤ `EXECUTIONS_TIMEOUT_MAX`); hoặc giảm `STUDYCONNECT_NUM_CTX` |
| "Nexora AI đang tạm ngắt sau nhiều lỗi liên tiếp, thử lại sau N giây" | Ngắt mạch đang mở | Xử lý lỗi gốc trong bảng lỗi gần đây; ngắt mạch tự thử lại sau `ai.circuit.open.seconds` |
| `Workflow lỗi (HTTP 500)` | Lỗi trong lần chạy n8n (ví dụ node lỗi, phản hồi `UNKNOWN`) | Xem **Executions** trong n8n (workflow v3 chỉ tắt lưu dữ liệu của lần chạy thành công) |
| Validator: `Khác mã nguồn trong n8n/code` | JSON bị sửa tay hoặc chưa build sau khi sửa `code/` | `node n8n/tools/build-workflows.mjs`, chạy lại test và validator |
| Validator: `Node "…" gắn credential …` với tệp v3 | Bản export từ n8n (có credential) bị chép vào repo | Lấy lại tệp từ `build-workflows.mjs`; không commit export gốc |
