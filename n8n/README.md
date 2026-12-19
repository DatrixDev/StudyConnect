# Workflow n8n của Nexora AI

| Tệp | Nội dung |
|---|---|
| `workflows/legacy/studyconnect-01-document-ingestion.legacy.json` | Bản sao lưu workflow nạp tài liệu đang có (trạng thái lúc xuất: **không kích hoạt**). |
| `workflows/legacy/studyconnect-02-rag-query.legacy.json` | Bản sao lưu workflow hỏi đáp đang có (trạng thái lúc xuất: **đang kích hoạt**). |
| `workflows/studyconnect-01-document-ingestion.json` | Bản cập nhật v2 của workflow nạp tài liệu. |
| `workflows/studyconnect-02-rag-query.json` | Bản cập nhật v2 của workflow hỏi đáp (dùng grant token). |

Các bản sao lưu đã **xóa giá trị secret** viết thẳng trong header `X-StudyConnect-Internal-Secret`.
Các tham chiếu credential (`Header Auth account`, `Qdrant account`, `Ollama account`) chỉ là id/tên trên
máy n8n hiện tại và không chứa bí mật. Không commit bản export gốc.

## Tương thích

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

## Thay đổi trong v2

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
| `STUDYCONNECT_CHAT_MODEL` | `qwen2.5:3b` | Model trả lời |

n8n 2.x chặn `$env` trong node theo mặc định. Muốn dùng các biến trên, đặt thêm `N8N_BLOCK_ENV_ACCESS_IN_NODE=false`
cho container n8n. Nếu không, sửa giá trị mặc định trong node `Validate RAG Query` / `Validate Document Request`.

## Nhập workflow v2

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

## Chưa làm trong giai đoạn này

- Tệp AI được đọc trực tiếp mỗi lần hỏi, chưa nạp vào Qdrant. Văn bản dài hơn 12.000 ký tự bị cắt.
- PDF dạng ảnh cần OCR, sẽ làm ở giai đoạn AI.
- Server chưa tự gọi workflow nạp tài liệu khi có tệp mới. Workflow 01 vẫn được gọi thủ công và đang tắt như bản gốc.
