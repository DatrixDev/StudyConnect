# Workflow n8n của Nexora AI

| Tệp | Nội dung |
|---|---|
| `workflows/legacy/studyconnect-01-document-ingestion.legacy.json` | Bản sao lưu workflow nạp tài liệu đang có (trạng thái lúc xuất: **không kích hoạt**). |
| `workflows/legacy/studyconnect-02-rag-query.legacy.json` | Bản sao lưu workflow hỏi đáp đang có (trạng thái lúc xuất: **đang kích hoạt**). |
| `workflows/studyconnect-01-document-ingestion.json` | Bản v2 của workflow nạp tài liệu bài viết. |
| `workflows/studyconnect-02-rag-query.json` | Bản v2 của workflow hỏi đáp (dùng grant token). Server dùng khi chưa cấu hình v3. |
| `workflows/studyconnect-v3-chat.json` | **v3** – Nexora Chat & RAG: hội thoại có lịch sử, tìm trong thư viện theo quyền, OCR, Vision. |
| `workflows/studyconnect-v3-document-ingestion.json` | **v3** – nạp/gỡ chỉ mục tài liệu thư viện vào Qdrant (theo trang, có OCR). |
| `workflows/studyconnect-v3-summarize-document.json` | **v3** – tóm tắt tài liệu nhiều bước (đọc hết từng phần, báo phạm vi đã đọc). |
| `workflows/studyconnect-v3-generate-quiz.json` | **v3** – tạo đề trắc nghiệm (JSON theo schema, Server kiểm tra trước khi lưu). |
| `workflows/studyconnect-v3-generate-flashcard.json` | **v3** – tạo thẻ ghi nhớ từ tài liệu, chủ đề hoặc cuộc hội thoại. |
| `workflows/studyconnect-v3-recommend-document.json` | **v3** – gợi ý tài liệu theo nội dung (Qdrant), Server lọc lại theo quyền. |
| `workflows/studyconnect-v3-content-moderation.json` | **v3** – gợi ý kiểm duyệt cho một báo cáo vi phạm (chỉ đề xuất, không xử lý). |
| `workflows/studyconnect-v3-security-analysis.json` | **v3** – viết báo cáo phân tích bảo mật từ số liệu Server đã đo. |
| `.env.example` | Biến môi trường mẫu cho container n8n (không chứa secret). Bản thật `.env` không được commit. |
| `code/` | Mã nguồn các Code node của v3 (một tệp một node). |
| `tools/build-workflows.mjs` | Tạo lại các tệp v3 từ `code/`. **Không sửa tay** tệp JSON v3. |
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
  không phản hồi). Server (`HttpAiTransport`, `AiGateway`) thử lại khi gặp `429`, `502`, `503`, `504` hoặc quá thời gian;
  `401`, `403`, `404`, `500` và phản hồi sai định dạng không thử lại nhưng vẫn tính vào bộ ngắt mạch.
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

1. Chạy kiểm tra: `node n8n/tools/validate-workflows.mjs` (phải báo `ok` cho mọi tệp v3).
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
node --test n8n/tests/chat.test.mjs n8n/tests/ingest.test.mjs n8n/tests/learn.test.mjs n8n/tests/insight.test.mjs
node n8n/tools/validate-workflows.mjs
```

Nếu sửa trực tiếp trong giao diện n8n, hãy export rồi chép thay đổi về `code/` để hai nơi không lệch nhau
(`validate-workflows.mjs` báo lỗi khi JSON v3 khác mã nguồn).

## Workflow học tập v3 (Giai đoạn 5)

Server chỉ bật tính năng tương ứng khi đã cấu hình URL; chưa cấu hình thì trang **Học tập** trên Client báo
"chưa cấu hình" cho tính năng đó (gợi ý tài liệu vẫn chạy bằng thống kê SQL).

| Workflow | Path | Biến môi trường trên Server |
|---|---|---|
| 03 - Generate Quiz (v3) | `studyconnect/ai/v3/learning/quiz` | `NEXORA_QUIZ_URL` |
| 04 - Generate Flashcard (v3) | `studyconnect/ai/v3/learning/flashcard` | `NEXORA_FLASHCARD_URL` |
| 05 - Summarize Document (v3) | `studyconnect/ai/v3/learning/summary` | `NEXORA_SUMMARY_URL` |
| 06 - Recommend Document (v3) | `studyconnect/ai/v3/learning/recommend` | `NEXORA_RECOMMEND_URL` |

### Tóm tắt tài liệu

```
Webhook → Validate Request → Authorize Grant → Plan Route (grant phải đúng tài liệu) → Fetch File → Extract Text (OCR khi cần)
  → Read Pages → Plan Sections ─ tài liệu ngắn ─────────────────────────────────────────────► Write Summary
                               └ tài liệu dài → Summarize Sections (từng phần, lần lượt) → Collect Notes
                                                   ├─ ghi chú vừa một lần đọc ───────────────► Write Summary
                                                   └─ ghi chú dài → Merge Groups → Build Final → Write Summary
Write Summary → Format Summary → Respond {summary, model, analysis, coverage}
```

- **Đọc hết tài liệu**, không lấy vài đoạn RAG: mọi trang được chia thành phần liền nhau có nhãn `[Trang n]`, mỗi phần được
  ghi chú riêng rồi mới gộp. Kích thước phần tính theo `STUDYCONNECT_NUM_CTX` (≈2,2 ký tự/token, chừa chỗ cho câu trả lời);
  tối đa 24 phần. Extractor đọc tối đa 400.000 ký tự.
- **Báo thật phạm vi**: `coverage = {pagesTotal, pagesCovered, sections, ocrPages, truncated}`. Trang vượt giới hạn hoặc
  thuộc phần model không trả lời được **không** được tính là đã đọc; Client hiển thị "đã đọc x/y trang". Nếu lỗi quá 20%
  số phần, workflow trả `503` để Server thử lại thay vì lưu bản tóm tắt thiếu nhiều.
- 8 kiểu: `SHORT`, `DETAILED`, `CHAPTERS`, `PAGES`, `KEY_POINTS`, `KEYWORDS`, `FORMULAS`, `OUTLINE`.
- Văn bản OCR được đánh dấu: model được dặn không đoán số liệu/công thức không rõ. Chưa kiểm thử độ chính xác OCR với chữ
  viết tay hoặc công thức phức tạp, nên không khẳng định đọc đúng các loại đó.

### Trắc nghiệm và thẻ ghi nhớ

```
Webhook → Validate Request → Read File? ─ tài liệu → Authorize Grant → Plan Route → Fetch File → Extract Text → Read Pages ─┐
                                        └ chủ đề / hội thoại ─────────────────────────────────────────────────────────────┤
Pick Sections (lấy mẫu đều cả tài liệu, chia số câu/thẻ) → Generate Items (Ollama, format = JSON schema, từng lượt ≤ 8 mục)
  → Collect Items (đọc JSON, chuẩn hóa, bỏ trùng) → Respond {questions[] | cards[], model, coverage}
```

- Nguồn: tài liệu (có thể chọn khoảng trang), chủ đề, cuộc hội thoại Nexora (Server gửi bản ghi hội thoại của chính người
  dùng, tối đa 12.000 ký tự; không cần grant), từ vựng, công thức, lập trình.
- Ollama nhận `format` là JSON schema (4 lựa chọn, `correctIndex`, giải thích, độ khó, trang nguồn). Workflow chỉ chuẩn hóa;
  **Server kiểm tra lại toàn bộ** (`LearningContentValidator`) trước khi lưu và từ chối nếu ít hơn một nửa số câu hợp lệ.
- Đáp án đúng chỉ nằm ở Server; Client chỉ nhận đáp án sau khi nộp bài (chế độ kiểm tra) hoặc sau khi trả lời từng câu
  (chế độ luyện tập).

### Gợi ý tài liệu

```
Webhook → Validate Request → Authorize Grant → Check Grant (QUERY, không gắn nguồn) → Embed Profile → Search Qdrant
  (chỉ source_type = document, loại trừ tài liệu đã xem/của mình) → Rank Documents → Respond {documents[{id, score}]}
```

- Hồ sơ chỉ gồm chủ đề quan tâm người dùng tự nhập và, **chỉ khi người dùng bật**, môn/tên tài liệu đã xem gần đây.
- Server kiểm tra lại quyền xem của từng tài liệu trước khi hiển thị; thống kê (lượt tải, tài liệu mới, môn học) làm bằng SQL.
- Chưa có collection (chưa nạp tài liệu nào) thì trả danh sách rỗng, không báo lỗi.

### Chung cho các workflow học tập

- Lỗi: `400` yêu cầu sai, `422` không nên thử lại (grant hết hạn, nguồn không khớp, model chưa cài, tài liệu không có chữ,
  khoảng trang trống), `503` lỗi tạm thời. Mọi phản hồi có `correlationId`.
- Model gọi **lần lượt từng phần** (`batchSize: 1`) vì máy AI chỉ chạy một model; `think: false` (đổi bằng
  `STUDYCONNECT_OLLAMA_THINK=true`) để dành ngữ cảnh cho nội dung.
- Giới hạn thời gian mỗi lần chạy: tóm tắt 1.780 giây, trắc nghiệm/thẻ 590 giây, gợi ý 55 giây – thấp hơn timeout của Server
  (`ai.summary.timeout.seconds=1800`, `ai.learning.timeout.seconds=600`, gợi ý 60 giây). Nếu tăng timeout trên Server,
  tăng **Settings → Timeout Workflow** tương ứng (n8n giới hạn tối đa bởi `EXECUTIONS_TIMEOUT_MAX`, mặc định 3.600 giây).
- Lần chạy thành công không lưu dữ liệu (có nội dung tài liệu và grant).

### Nhập workflow học tập

1. `node n8n/tools/validate-workflows.mjs` phải báo `ok` cho bốn tệp mới.
2. Import bốn tệp; chúng ở trạng thái **không kích hoạt**. Không sửa workflow đang chạy.
3. Credential:
   - `Webhook`: Header Auth mà Server dùng để gọi webhook (như workflow chat v3).
   - `Authorize Grant`, `Fetch File`: `StudyConnect Internal Secret`.
   - Qdrant có API key: node `Search Qdrant` (gợi ý) dùng Header Auth `api-key`. Extractor có khóa: node `Extract Text`
     dùng Header Auth `X-Extractor-Key`.
4. Kích hoạt từng workflow, rồi trên Server đặt `NEXORA_SUMMARY_URL`, `NEXORA_QUIZ_URL`, `NEXORA_FLASHCARD_URL`,
   `NEXORA_RECOMMEND_URL` = `http://<máy AI>:5678/webhook/<path ở bảng trên>` và khởi động lại Server.
5. Hoàn tác: xóa biến tương ứng và khởi động lại Server; tính năng đó tự ẩn/khóa trên Client.

## Workflow hỗ trợ quản trị v3 (Giai đoạn 6)

| Workflow | Path | Biến môi trường trên Server |
|---|---|---|
| 07 - Content Moderation (v3) | `studyconnect/ai/v3/insight/moderation` | `NEXORA_MODERATION_URL` (hoặc `ai.moderation.url`) |
| 08 - Security Analysis (v3) | `studyconnect/ai/v3/insight/security` | `NEXORA_SECURITY_URL` (hoặc `ai.security.url`) |

**Số workflow:** đủ 8 workflow theo yêu cầu, mỗi workflow là một tệp riêng (`01`…`08`). Không dùng sub-workflow vì n8n
2.x cần chọn lại workflow con sau mỗi lần import; phần dùng chung nằm trong `code/shared`, `code/insight/common.js` và
được `build-workflows.mjs` chép vào từng Code node. Hai tệp v2 và hai bản sao lưu trong `legacy/` là phiên bản cũ của
01/02, không tính thêm.

### Gợi ý kiểm duyệt

```
Webhook → Validate Request → Read Excerpt? ─ tài liệu đã lập chỉ mục → Scroll Document (Qdrant, đúng tài liệu) → Collect Excerpt ─┐
                                           └ bài viết / bình luận / tài khoản / tài liệu chưa lập chỉ mục ──────────────────────┤
Build Prompt → Assess Report (Ollama, format = JSON schema) → Format Assessment
  → Respond {category, severity, confidence, summary, explanation, suggestedAction, coverage, model}
```

- **Bằng chứng do Server chuẩn bị**: lý do báo cáo, nội dung bị báo cáo (bài viết/bình luận tối đa 6.000 ký tự, tài liệu
  chỉ có thông tin mô tả, tài khoản có 8 mục gần nhất), số liệu thật (số báo cáo, người báo cáo, lịch sử kiểm duyệt, nội
  dung trùng, liên kết). Không có email, mật khẩu, token; văn bản tự do đã qua `SecretRedactor`.
- **Chống prompt injection**: bằng chứng nằm trong thẻ `<bang_chung>`/`<trich_doan>`; thẻ giả trong nội dung người dùng
  bị gỡ trước khi đưa vào prompt; chỉ dẫn hệ thống nói rõ chữ trong thẻ là dữ liệu.
- **Chỉ đề xuất**: workflow không gọi API nào của Server ngoài việc trả lời. Server lưu đề xuất (`ai_moderation_reviews`),
  kiểm tra lại nhãn (`InsightValidator`) và chỉ hiển thị; kiểm duyệt viên tự bấm nút xử lý.
- Phạm vi đã đọc (`coverage`): `FULL` (toàn bộ), `EXCERPT` (trích đoạn), `METADATA` (chỉ mô tả tài liệu). Server tự xác
  định lại phạm vi, không tin hoàn toàn vào workflow.

### Phân tích bảo mật

```
Webhook → Validate Request → Build Prompt → Write Report (Ollama) → Format Report → Respond {report (Markdown), model}
```

- Đầu vào chỉ là **số liệu đã gom** từ `security_events` và các phát hiện theo luật của Server (`SecuritySignals`):
  dò mật khẩu, thử nhiều tài khoản, đăng nhập quản trị từ IP mới, bị từ chối quyền nhiều lần, tải tệp bị từ chối…
- Mức rủi ro luôn là mức **theo luật** của Server; AI chỉ diễn giải, đề xuất việc cần kiểm tra và viết báo cáo sự cố.
  AI không chặn IP, không khóa tài khoản, không chạy lệnh; rate limit và phân quyền vẫn do Server quyết định.

### Chung cho hai workflow quản trị

- Giới hạn thời gian mỗi lần chạy 290 giây, thấp hơn `ai.insight.timeout.seconds` (mặc định 300) của Server.
- `temperature` thấp (0,1 và 0,2), `think: false`, không lưu dữ liệu lần chạy thành công.
- Lỗi: `400` yêu cầu sai, `422` model chưa cài, `502` model trả JSON sai, `503` máy AI bận. Mọi phản hồi có `correlationId`.

### Nhập workflow quản trị

1. Sao lưu: **Workflows → (chọn workflow đang chạy) → Download** cho mọi workflow đang kích hoạt. Không xóa workflow nào.
2. `node n8n/tools/validate-workflows.mjs` phải báo `ok` cho hai tệp `content-moderation` và `security-analysis`.
3. **Import from File** hai tệp; chúng ở trạng thái **không kích hoạt**.
4. Credential: chỉ node `Webhook` cần Header Auth (như các workflow v3 khác). Qdrant có API key: node `Scroll Document`
   dùng Header Auth `api-key`. Hai workflow này không gọi về Server nên không cần `StudyConnect Internal Secret`.
5. Kích hoạt, rồi trên Server đặt `NEXORA_MODERATION_URL`, `NEXORA_SECURITY_URL` =
   `http://<máy AI>:5678/webhook/<path ở bảng trên>` và khởi động lại Server. Kiểm tra trong GUI Server → **Quản lý Nexora AI**:
   dòng "Gợi ý kiểm duyệt" và "Phân tích bảo mật" phải báo đã cấu hình.
6. Hoàn tác: xóa hai biến và khởi động lại Server; nút "Phân tích bằng Nexora" tự ẩn, phân tích theo luật vẫn chạy.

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
| `STUDYCONNECT_NUM_CTX` | `8192` | v3: cửa sổ ngữ cảnh gửi cho Ollama (tăng nếu máy AI đủ bộ nhớ); workflow học tập chia phần theo giá trị này |
| `STUDYCONNECT_OLLAMA_THINK` | `false` | v3 học tập: `true` để bật chế độ suy nghĩ của model (chậm hơn, tốn ngữ cảnh) |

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
