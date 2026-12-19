# StudyConnect — Phân tích hiện trạng và kế hoạch nâng cấp toàn diện

Giai đoạn 0 · 19/12/2026 · nền `main` = `83866b8` · chưa sửa mã nguồn.

Tài liệu này là đầu ra của **Giai đoạn 0**: đọc repository, chạy build baseline, phân loại hiện trạng, liệt kê rủi ro và lập kế hoạch theo giai đoạn cho yêu cầu nâng cấp (RBAC, kiểm duyệt, tài liệu, Nexora AI, n8n, backup, bảo mật, UI). Lịch sử các milestone trước vẫn nằm trong [IMPLEMENTATION_PROGRESS.md](../IMPLEMENTATION_PROGRESS.md) và [HANDOVER.md](../HANDOVER.md).

---

## 1. Đã đọc và kiểm chứng những gì

| Phạm vi | Cách kiểm chứng |
| --- | --- |
| Cấu trúc repo, 357 file theo dõi (~59.000 dòng Java/SQL/MD/Python) | `git ls-files`, đọc trực tiếp |
| `common`: protocol (`ActionType`, `Request`, `Response`, `ServerEvent`, `FrameData`, `ProtocolInfo`), DTO, `DocumentFormats` | đọc toàn bộ |
| `server`: `RequestRouter` (dispatcher, AI handler), `SessionManager`, `PasswordUtils`, `NexoraRagService`, `InternalAiHttpServer`, `ServerApplication`, DAO người dùng/AI | đọc trực tiếp; phần còn lại (TCP/File/Dashboard/Config) khảo sát bằng agent đọc mã |
| `client`: `MainFrame`, theme, 3 panel Nexora, `TCPClient`, `AuthController`, luồng upload AI | khảo sát bằng agent đọc mã, có số dòng |
| DB: `database.sql`, migration V2–V9, `database.properties` | đọc toàn bộ |
| Python `ai-document-extractor/main.py`, `docker-compose.yml`, `.github/workflows/deploy.yml`, `deploy/*`, docs | đọc toàn bộ |
| Nhánh Git | `feature/nexora-rag-tcp` (13 commit) đã được thay bằng mã mới hơn trên `main`; `DatrixDev-patch-*` chỉ sửa README |
| Workflow n8n | **Không có trong repo** — hai workflow hiện tại chỉ nằm trong instance n8n |

## 2. Build baseline

Chạy trên máy này: JDK 17.0.12, Maven 3.9.15, `mvn -B -ntp clean package` từ một bản clone đặt ở đường dẫn ASCII.

| Module | Kết quả |
| --- | --- |
| common | BUILD SUCCESS |
| client | **77/77 test đạt**, tạo fat JAR `client-1.0-SNAPSHOT-jar-with-dependencies.jar` |
| server | **108 test: 97 đạt, 11 bỏ qua, 0 lỗi** — bỏ qua là test opt-in cần MySQL/E2E/GUI (`DatabaseReadOnlyTest`, `GroupFeaturesReadOnlyTest`, `MilestoneReadOnlyTest`, `CommittedUploadTest`, `MySqlWorkflowTest`, `ServerMenuSmokeTest`) |

**Lưu ý môi trường build:** Maven/Java trên Windows không xử lý được đường dẫn có dấu `D:\Đạt\...` (`Illegal char <?>`), đúng như HANDOVER đã ghi. Cần build qua junction ASCII (ví dụ `D:\sc` → `D:\Đạt\StudyConnect`) hoặc chuyển repo sang đường dẫn không dấu.

## 3. Môi trường thực tế

| Thành phần | Trạng thái xác minh |
| --- | --- |
| Máy làm việc hiện tại | Windows 11, i5-12450HX, **RAM 11,7 GB**, **RTX 2050 4 GB VRAM**. Không có Docker, MySQL, Ollama, n8n, Qdrant đang chạy (các cổng 11434/5678/6333/3308/8081/2006 đều đóng). |
| Môi trường AI do chủ dự án cung cấp | Ollama 0.40.24 (Windows), `huihui_ai/qwen3.5-abliterated:9b` Q4_K_M 6,6 GB, capabilities completion/vision/tools/thinking; n8n 2.45.7, Qdrant, MySQL 8.4 trong Docker. **Chưa xác minh được từ máy này.** |
| VPS production | `/opt/studyconnect`, service `studyconnect-admin.service` trong phiên XFCE, đã áp dụng V6–V9 (theo `docs/VPS_UPDATE_2026-12-14.md`). AI HTTP 8081 **không chạy** trên VPS. |
| CI/CD | Mọi push lên `main` có thay đổi `server/`, `common/`, `deploy/` **tự động deploy lên VPS**. Vì vậy mọi phát triển phải ở nhánh riêng, không push `main` khi chưa được phép. |

Model 9,7B Q4_K_M (6,6 GB) không vừa 4 GB VRAM của máy này; nếu chạy ở đây sẽ phải offload phần lớn sang CPU và RAM 11,7 GB rất sát. Máy AI thực tế cần được xác định trước khi chọn `num_ctx` và kiểm thử Vision.

## 4. Kiến trúc hiện tại

```
Client (Swing)                      Server (Swing admin GUI + dịch vụ mạng)          AI stack (ngoài repo)
 TCPClient ──TCP 2006 (JSON frame)──▶ TCPServer → ClientHandler → RequestRouter ──HTTP──▶ n8n webhook /studyconnect/ai/rag/query
 FileTransferClient ──TCP 2007──────▶ FileTransferServer (post/avatar/library/AI PDF)      │  ├─ gọi lại Server: :8081 /internal/ai/rag/authorize (sessionToken)
 Audio/Video ──UDP 50000/50001──────▶ Audio/VideoRelayServer + GroupMediaRouter           │  ├─ tải PDF: :8081 /internal/ai/attachments/{id}/content
                                      JDBC (DriverManager mỗi lần gọi) ──▶ MySQL :3308      │  ├─ FastAPI extractor /extract
                                      InternalAiHttpServer 0.0.0.0:8081 (HTTP thường)       │  └─ Ollama :11434, Qdrant :6333
```

- **Admin** là ứng dụng Swing chạy cùng tiến trình Server (trên VPS qua XFCE/XRDP), **không có đăng nhập**: ai mở được cửa sổ là người vận hành toàn quyền. Vai trò `users.role` chỉ có `USER`/`ADMIN` và chỉ cho phép xóa bài/bình luận người khác trong Client.
- Client biết vai trò của mình chỉ sau khi tải hồ sơ (`CurrentUser.setRole`); không có màn hình quản trị hay kiểm duyệt trong Client.

## 5. Phân loại hiện trạng

### Đã hoàn thiện mã + test tự động (chưa nghiệm thu GUI nhiều máy theo HANDOVER)

Đăng ký/đăng nhập (PBKDF2-SHA256 120.000 vòng), phiên có hạn tuyệt đối 720 phút + thu hồi, khóa tài khoản ngắt kết nối; hồ sơ/đổi mật khẩu/ảnh đại diện; theo dõi; thông báo; bài viết/bình luận/thích (xóa mềm, ẩn/khôi phục từ admin); chat 1–1 có chống trùng và gửi lại; chat nhóm; gọi thoại/video 1–1 và nhóm (relay UDP có mã xác thực media); nhóm học tập; thư viện tài liệu (quyền theo nhóm, kiểm chữ ký tệp, SHA-256, báo cáo tài liệu); 9 menu quản trị; giám sát mạng; giao thức v2 có bắt tay `CLIENT_HELLO`; CI/CD có preflight/rollback.

### Triển khai một phần

| Hạng mục | Hiện có | Thiếu |
| --- | --- | --- |
| Phân quyền | `users.role` ENUM(`USER`,`ADMIN`), `UserDAO.isAdmin`, kiểm tra rải rác trong từng handler | Bảng role/permission, MODERATOR/SUPER_ADMIN, lớp kiểm tra quyền tập trung, ánh xạ action → quyền |
| Báo cáo vi phạm | `document_reports` (OPEN/RESOLVED/DISMISSED) | Báo cáo bài viết, bình luận, người dùng; trạng thái IN_REVIEW; chống spam báo cáo theo tần suất |
| Kiểm duyệt | Ẩn/khôi phục bài, bình luận, tài liệu từ GUI Server | Vai trò Moderator, hàng đợi báo cáo chung, lịch sử kiểm duyệt trong DB, hạn chế quyền theo thời hạn |
| Nhật ký quản trị | `ServerLog` loại ADMIN (bộ nhớ + file xoay vòng) | Bảng `audit_logs` bất biến, actor/target/result |
| Thống kê tài liệu | `documents.download_count` | Lượt xem, lịch sử tải chống gian lận, bảng xếp hạng, quota theo người dùng, phát hiện trùng theo SHA-256 |
| Nexora AI | 1 action `AI_RAG_QUERY` đồng bộ; upload **chỉ PDF** ≤25 MB; nút "Hỏi AI" trên PDF bài viết; panel lịch sử **chỉ trong bộ nhớ** (ghi rõ "Chưa lưu vào MySQL") | Hội thoại nhiều lượt thật, lưu MySQL, hủy/thử lại/sao chép, Markdown, OCR, Vision, Summary/Quiz/Flashcard/Recommendation |
| Dashboard admin | CPU/RAM/luồng, kết nối, số liệu DB cơ bản | Thống kê vai trò, hạn chế, báo cáo, AI, backup, bảo mật |
| Python extractor | PDF/DOCX/PPTX/XLSX/TXT/MD/CSV/JSON/XML/HTML, giới hạn 20 MB | OCR, DOC/XLS/PPT, ảnh, mã nguồn, YAML/TEX; `requirements.txt`, Dockerfile, test, xác thực request, metadata trang |

### Chưa triển khai

RBAC động; user restrictions; Moderation Center; Security Center; rate limiting/chống brute-force đăng nhập; TLS cho TCP/File; mã hóa media UDP; backup/restore; bảng migration ledger; 8 workflow n8n trong repo; Docker Compose cho n8n/Qdrant/extractor; AI conversations/messages/usage/jobs; Quiz; Flashcard; Summary; Recommendation; AI Moderation; AI Security Analysis; AI Management Dashboard; Light/Dark mode; design token tập trung.

## 6. Lỗi và rủi ro phát hiện (xếp theo mức độ)

### Cao

1. **Token phiên người dùng bị gửi sang n8n.** `NexoraRagService.ask` đưa `sessionToken` vào payload; n8n gọi lại `/internal/ai/rag/authorize` để đổi token ra `userId`. Token này cũng dùng được cho `RESUME_SESSION` qua TCP, nên khi tách AI Server ra máy riêng thì lộ AI Server = lộ phiên đăng nhập. Cần thay bằng việc Java Server tự xác thực rồi chỉ gửi `userId` + danh sách tài liệu được phép, ký bằng secret nội bộ.
2. **Timeout AI không khớp:** Client chờ cố định 15 giây (`TCPClient`), Server chờ n8n 60 giây. Câu trả lời LLM dài hơn 15 giây luôn báo lỗi ở Client dù Server vẫn đang xử lý. `AI_RAG_QUERY` còn chạy đồng bộ trên luồng xử lý TCP của kết nối đó, nên trong lúc chờ, các request khác của cùng Client bị xếp sau.
3. **MySQL trong `docker-compose.yml`:** `MYSQL_ALLOW_EMPTY_PASSWORD: "yes"`, cổng `3308` publish trên mọi interface, ứng dụng dùng `root`. Trên máy có IP công khai đây là lỗ hổng nghiêm trọng (cấu hình VPS có bản `docker-compose.yml` cục bộ riêng — cần kiểm tra trên VPS, không suy đoán).
4. **`InternalAiHttpServer` bind cứng `0.0.0.0:8081`, HTTP không mã hóa**, thư mục upload cứng `server-data/uploads/posts`, giới hạn 25 MB cứng, Content-Type luôn `application/pdf`. Endpoint tải tài liệu chỉ kiểm secret, không kiểm người dùng nào đang hỏi.
5. **Không có giới hạn đăng nhập sai**: không có đếm lần thử theo IP/tài khoản, không có độ trễ tăng dần.
6. **TCP 2006/2007 và UDP không mã hóa**: mật khẩu đăng nhập và token đi dạng rõ qua Internet tới VPS.
7. **PDF tải lên cho Nexora bị tra nhầm bảng (lỗi chức năng).** `AiFileUploadHandler` lưu vào `ai_attachments` và trả về id của bảng này, nhưng `RequestRouter.handleAiRagQuery` bỏ qua `sourceType` mà Client gửi và luôn kiểm `attachmentId` trong `post_attachments`; `InternalAiHttpServer` cũng chỉ phục vụ tệp trong `uploads/posts`. Kết quả: PDF tải lên riêng cho AI không bao giờ được dùng, và nếu trùng số id thì AI có thể trả lời dựa trên **một tài liệu bài viết khác** (công khai). `PostAttachmentDAO.canUserAccessAttachment` nhận `userId` nhưng không dùng.
8. `AiFileUploadHandler` chỉ kiểm token trong `SessionManager`, không kiểm tài khoản còn ACTIVE như các handler khác.

### Trung bình

9. Không có bảng ghi nhận migration đã áp dụng; Server không kiểm tra schema khi khởi động. `ai_attachments` chỉ có trong V4, **không có trong `database.sql`** — DB mới tạo từ `database.sql` thiếu bảng này.
10. JDBC mở kết nối mới mỗi lần gọi (`DriverManager`), không pool.
11. Phiên chỉ lưu trong bộ nhớ, token là `UUID.randomUUID()`: khởi động lại Server làm mọi Client đăng nhập lại.
12. HANDOVER ghi DB thật có "bốn bảng AI", nhưng repo (Java, Python) chỉ tham chiếu `ai_attachments`. Các bảng còn lại (nếu có) do n8n tạo và không được quản lý trong repo — cần đọc schema thật trước khi thiết kế bảng AI mới.
13. Tệp đính kèm bài viết chỉ kiểm phần mở rộng, **không kiểm chữ ký nội dung** và lưu MIME do Client gửi (thư viện tài liệu thì có kiểm). Giới hạn tải về 50 MB cố định trong mã trong khi cấu hình cho phép tới 200 MB.
14. `InternalAiHttpServer` dùng executor mặc định một luồng; `/internal/ai/health` không cần xác thực. `server-data/config/server.properties` lưu `db.password` dạng rõ.
15. Admin GUI không đăng nhập; `adminLog` không ghi danh tính người thao tác. Lỗi AI trả nguyên thông điệp exception về Client.
16. Client gửi AI qua `ForkJoinPool.commonPool()`; socket upload AI không có connect timeout; hộp chọn tệp cho chọn ảnh/DOCX/TXT nhưng chỉ PDF được chấp nhận; khi đính kèm tệp thì câu hỏi đang gõ không được gửi; nút Gửi không bị khóa khi đang chờ.
17. Màu sắc lặp ở `MainTheme`, `AuthTheme`, `ServerTheme`; khoảng 64 lần `new Color(` rải trong 18 file view Client.

### Thấp / dọn dẹp

18. `README.md` trống; dòng tiêu đề `docs/GROUP_FEATURES_GUIDE.md` bị lỗi mã hóa (`H??ng d?n`).
19. `ai-document-extractor/__pycache__/*.pyc` và nhiều file `.idea/` đang bị commit.
20. `PostDAO.canUseAccessAttachment` có SQL sai chính tả `SLECT` (không được gọi); `ScheduleItem`, `MiniChatPanel` không còn được dùng.
21. `openNexoraWithDocument` dùng chỉ số menu cứng `i == 4`. Client mặc định `localhost` và còn IP VPS trong comment; IP VPS cũng nằm trong `docs/CICD_SETUP.md` và `linux.txt` của repo công khai.

### Đã kiểm, không phát hiện lỗi

- SQL: mọi truy vấn dùng `PreparedStatement`; phần nối chuỗi chỉ ghép tên cột cố định và `?`; LIKE có escape. Không thấy SQL injection.
- Đường dẫn lưu tệp: tên do Server sinh (UUID), có `normalize()` + `startsWith(dir)`; thư viện tài liệu kiểm thêm thư mục cha và mẫu tên.
- Không thấy log mật khẩu hoặc token. Không có lời gọi mạng trên EDT ở Client.

## 7. Quyết định cần chủ dự án xác nhận trước Giai đoạn 1

| # | Câu hỏi | Đề xuất mặc định |
| --- | --- | --- |
| Q1 | Moderator/Admin thao tác ở đâu? Hiện admin là GUI Server không đăng nhập. | **Kết hợp:** (a) Moderator Center và các thao tác ADMIN/SUPER_ADMIN được cấp quyền nằm trong **Client** dưới dạng mục ẩn theo quyền, mọi action đi qua TCP và Server kiểm quyền; (b) GUI Server thêm màn hình đăng nhập bằng tài khoản có vai trò quản trị, dùng chung `PermissionService` và `audit_logs`. Người vận hành VPS vẫn có quyền khởi động/dừng dịch vụ. |
| Q2 | Tạo SUPER_ADMIN đầu tiên thế nào? | Migration không tự nâng quyền ai. GUI Server cho phép gán SUPER_ADMIN đầu tiên **chỉ khi hệ thống chưa có SUPER_ADMIN nào**, có xác nhận và ghi audit. |
| Q3 | Môi trường kiểm thử? Máy này không có Docker/MySQL/AI. | Phát triển + unit/socket test trên máy này. Kiểm thử MySQL/n8n/Ollama/Qdrant chạy trên máy AI của bạn theo lệnh mình soạn, hoặc cài Docker Desktop + MySQL cho máy này (cần bạn đồng ý). |
| Q4 | Mô hình embedding cho RAG | Đọc workflow đang chạy trước. Nếu đang dùng Qwen 9B làm embedding, đề xuất `bge-m3` (đa ngôn ngữ, 1024 chiều, ~1,2 GB) hoặc `nomic-embed-text` (768 chiều, ~0,3 GB) — tạo **collection mới**, không xóa collection cũ. Chỉ tải sau khi bạn đồng ý. |

Việc bạn cần làm (không thể thay):

- Export hai workflow n8n đang chạy, không kèm credential (n8n UI → Download, hoặc `docker exec <n8n> n8n export:workflow --all --separate --output=/tmp/wf`), đặt vào `n8n/workflows/legacy/`.
- Cho biết máy chạy AI stack và cách Server truy cập (LAN, Tailscale).

## 8. Kế hoạch theo giai đoạn

Quy tắc cũ trong IMPLEMENTATION_PROGRESS ("không sửa NexoraRagService, handler AI, n8n, FastAPI, UI AI") được thay bằng yêu cầu nâng cấp mới này: phần AI được phép sửa, nhưng giữ tương thích action `AI_RAG_QUERY` và webhook hiện tại cho tới khi workflow mới được kiểm thử.

Mỗi giai đoạn: nhánh Git riêng từ `main`, commit cục bộ, **không push** khi chưa được phép (push `main` = deploy VPS). Migration chỉ thêm (`CREATE TABLE IF NOT EXISTS`, `ALTER ... ADD`), có ghi chú rollback, chạy thử trên DB nháp trước, chỉ áp dụng thật khi bạn xác nhận. Sau mỗi giai đoạn cập nhật `IMPLEMENTATION_PROGRESS.md`, chạy toàn bộ test và ghi rõ test nào chưa chạy.

| GĐ | Nội dung chính | Phụ thuộc | Migration dự kiến |
| --- | --- | --- | --- |
| 1 | Ledger migration + kiểm tra schema lúc khởi động; RBAC (`roles`, `permissions`, `role_permissions`, `user_roles`, seed USER/MODERATOR/ADMIN/SUPER_ADMIN, giữ cột `users.role` để tương thích); `PermissionService` có cache + bảng ánh xạ **mọi** `ActionType` → quyền (test bắt buộc mọi action đều được ánh xạ); `audit_logs`; `security_events`; rate limit đăng nhập theo IP + tài khoản; đẩy quyền mới/thu hồi phiên khi đổi vai trò; bỏ gửi session token sang n8n; sửa lỗi tra nhầm bảng tài liệu AI (`sourceType`, kiểm chủ sở hữu `ai_attachments`, kiểm tài khoản ACTIVE khi upload AI); cấu hình hóa host/port 8081; protocol v3 (thêm trường, không đổi frame) | — | V10 RBAC + audit + security events |
| 2 | Báo cáo chung (`content_reports` cho POST/COMMENT/DOCUMENT/USER, PENDING/IN_REVIEW/RESOLVED/DISMISSED, chuyển dữ liệu `document_reports` sang, giữ bảng cũ); `moderation_actions`; `user_restrictions` có thời hạn, kiểm tra ngay lúc thực hiện action; Moderator Center + nút báo cáo trong Client; thông báo lý do và thời gian còn lại | GĐ1 | V11 |
| 3 | `document_downloads`/`document_views` chống tự tăng lượt; quota; dashboard đóng góp cá nhân; bảng xếp hạng tuần/tháng/toàn thời gian bằng SQL có index; quản lý tài liệu admin (lọc/sắp xếp/phân trang/CSV, trùng SHA-256) | GĐ2 | V12 |
| 4 | `AiGateway` trong Java: cấu hình bằng env, executor giới hạn, timeout, retry có giới hạn, circuit breaker, health check định kỳ, hàng đợi `ai_jobs` (QUEUED→COMPLETED/FAILED/CANCELLED), kết quả đẩy qua `ServerEvent`; `ai_conversations`/`ai_messages`/`ai_usage`; RAG có lọc quyền ở Qdrant theo danh sách tài liệu Server cấp; extractor mở rộng định dạng + OCR (Tesseract vie/eng/jpn, OCR chỉ trang không có text layer) + LibreOffice headless cách ly cho DOC/XLS/PPT; Vision qua Ollama `images` cho model hiện tại; Client: lịch sử thật, hủy/thử lại/sao chép, Markdown an toàn | GĐ1 | V13 |
| 5 | Summary nhiều bước (map-reduce trên toàn bộ chunk), Quiz (JSON schema, Server kiểm và chấm điểm, không gửi đáp án trước khi nộp), Flashcard + ôn tập ngắt quãng, Recommendation (SQL + Qdrant, lọc quyền), lịch sử học tập | GĐ4 | V14 |
| 6 | AI Moderation (chỉ gợi ý, lưu đề xuất + quyết định), AI Security Analysis (không gửi secret, không tự thực thi), AI Management Dashboard số liệu đo thật; hoàn thiện **8 workflow JSON** cho n8n 2.45.7 | GĐ2, GĐ4, GĐ5 | V15 |
| 7 | Backup (mysqldump + `server-data` + snapshot Qdrant + export n8n, manifest SHA-256, retention 30 ngày, lịch 02:00), Restore có kiểm checksum, backup trước restore, chế độ bảo trì, thử trên DB riêng; Security Center; Compose cho AI stack (n8n, Qdrant, extractor; **không** container Ollama khi Ollama Windows chiếm 11434), healthcheck, `.env.example`, tách cấu hình VPS / AI Server; TLS cho TCP/File | GĐ1 | V16 |
| 8 | Design token chung cho Client/Server, Light/Dark (FlatLaf), loading/empty/error thống nhất, kiểm tra resize/DPI | song song từ GĐ2 | — |
| 9 | Hồi quy toàn bộ, test tích hợp MySQL/n8n, kiểm thử backup/restore thật, tài liệu `docs/*` theo yêu cầu, báo cáo cuối | tất cả | — |

Ước lượng thực tế: mỗi giai đoạn 1–7 là một hoặc vài phiên làm việc dài. Toàn bộ yêu cầu là khối lượng nhiều tuần, không hoàn thành trong một lượt.

### Chi tiết Giai đoạn 1 (sẵn sàng bắt đầu khi có xác nhận Q1/Q2)

- `common`: enum `Permission` (đối chiếu `ActionType` hiện tại: 83 action), trường `roles`/`permissions` bổ sung vào `AuthResponseDTO`/`UserProfileDTO` (Gson bỏ qua trường lạ nên Client cũ không vỡ), `ProtocolInfo.VERSION_RBAC = 3`, sự kiện `PERMISSIONS_CHANGED` chỉ gửi Client v3.
- `server`: `RoleDAO`, `PermissionDAO`, `AuditLogDAO`, `SecurityEventDAO`; `PermissionService` (cache theo user, vô hiệu khi đổi role, chống xóa/hạ SUPER_ADMIN cuối cùng, chặn tự nâng quyền: chỉ gán được role thấp hơn quyền của mình); `ActionPermissions` ánh xạ action → quyền; `LoginRateLimiter`; thay `isAdmin` rải rác bằng kiểm quyền; GUI Server: đăng nhập quản trị + trang Roles & Permissions + Audit Logs.
- Test: unit cho PermissionService/rate limiter/ánh xạ đầy đủ; socket test Client v2 và v3 cùng lúc; test leo thang quyền và IDOR; test MySQL opt-in sau khi áp dụng V10.

## 9. Rollback

- Mã: mỗi giai đoạn là nhánh/commit riêng; VPS giữ cơ chế release + symlink `current` sẵn có.
- DB: migration chỉ thêm bảng/cột; bản cũ bỏ qua bảng mới. Dump `mysqldump --single-transaction` + SHA-256 trước mỗi lần áp dụng; chỉ restore dump khi bạn quyết định.
- n8n: workflow cũ được export vào `n8n/workflows/legacy/` trước khi thêm workflow mới; workflow mới dùng webhook path mới, không ghi đè workflow đang chạy.

## 10. Checklist tiến độ

- [x] GĐ0: đọc repo, build baseline, phân loại, rủi ro, kế hoạch
- [x] GĐ1: nền tảng RBAC, audit, bảo mật đăng nhập, sửa luồng token AI. Xong mã và test; chờ áp dụng V10 và nghiệm thu, xem `IMPLEMENTATION_PROGRESS.md`.
- [x] GĐ2: báo cáo vi phạm, Moderation Center, user restrictions. Xong mã và test; chờ áp dụng V11 và nghiệm thu.
- [x] GĐ3: thống kê tài liệu, quota, bảng xếp hạng, quản lý tài liệu
- [x] GĐ4: AiGateway, hội thoại AI, RAG có phân quyền, extractor + OCR + Vision. Xong mã và test; chờ áp dụng V13, cấu hình máy AI/n8n và nghiệm thu.
- [x] GĐ5: Summary, Quiz, Flashcard, Recommendation. Xong mã và test; chờ áp dụng V14, import 4 workflow học tập và nghiệm thu.
- [x] GĐ6: AI Moderation, AI Security, AI Dashboard, 8 workflow n8n. Xong mã và test; chờ áp dụng V15, import workflow 07/08 và nghiệm thu.
- [x] GĐ7: Backup/Restore, Security Center, Docker AI stack, TLS; thêm mã hóa media UDP (§31), kiểm nội dung upload (§32), rà soát bảo mật (§29). Xong mã và test; không cần V16. Chờ cấu hình sao lưu/TLS và nghiệm thu, xem `docs/BACKUP_RESTORE.md`, `docs/SECURITY_AUDIT.md`.
- [x] GĐ8: đồng nhất giao diện, Light/Dark. Design token chung, Sáng/Tối đổi ngay, trạng thái tải/trống/lỗi chung, bảng quản trị có phân trang/menu chuột phải, mục Nexora AI gộp Trò chuyện + Học tập, test chụp màn hình 2 kích thước × 2 tỉ lệ. Chờ nghiệm thu trên màn hình thật, xem `docs/UI_GUIDE.md`.
- [x] GĐ9: hồi quy, tích hợp, tài liệu, báo cáo cuối — hồi quy toàn bộ (lần đầu chạy được 9 test E2E/chỉ đọc DB trên MySQL thử nghiệm), sửa lỗi phát hiện khi hồi quy (Client kẹt "đang chờ" khi n8n ngắt mạch, health check khi bật TLS bắt buộc, tài liệu GIF, cảnh báo thiếu OCR), tài liệu §46 (`ARCHITECTURE`, `DEPLOYMENT_GUIDE`, `SECURITY_GUIDE`, `N8N_WORKFLOWS`, `OCR_GUIDE`, `TESTING_GUIDE`), bàn giao trong `HANDOVER.md`
