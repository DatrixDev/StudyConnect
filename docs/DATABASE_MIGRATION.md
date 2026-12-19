# Migration database

Các tệp migration nằm trong `server/src/main/resources/db/migration/`. Server **không tự chạy migration**: chủ dự án sao lưu rồi áp dụng thủ công, theo thứ tự số phiên bản. `server/src/main/resources/database.sql` là schema đầy đủ cho cài đặt mới (đã gồm V2–V15).

## Trạng thái

| Phiên bản | Nội dung | VPS |
|---|---|---|
| V2–V5 | Tin nhắn, lượt thích, tệp AI, theo dõi/thông báo/cuộc gọi | đã áp dụng |
| V6–V9 | Chat nhóm, cuộc gọi nhóm, nhóm học tập, thư viện tài liệu | đã áp dụng 14/12/2026 |
| **V10** | RBAC, nhật ký kiểm toán, sự kiện bảo mật, sổ `schema_migrations` | **chưa áp dụng** |
| **V11** | Báo cáo vi phạm chung, lịch sử kiểm duyệt, hạn chế quyền có thời hạn | **chưa áp dụng** (cần V10 trước) |
| **V12** | Thống kê lượt tải/xem, quota tải lên, phát hiện tài liệu trùng | **chưa áp dụng** (chạy sau V11) |
| **V13** | Nexora AI: hội thoại lưu ở Server, hàng đợi yêu cầu AI, thống kê sử dụng, trạng thái lập chỉ mục | **chưa áp dụng** (chạy sau V12) |
| **V14** | Học tập với Nexora: tóm tắt, trắc nghiệm và bài làm, bộ thẻ ghi nhớ và lịch ôn, tùy chọn gợi ý | **chưa áp dụng** (chạy sau V13) |
| **V15** | Nexora hỗ trợ quản trị: đề xuất kiểm duyệt của AI, báo cáo phân tích bảo mật | **chưa áp dụng** (chạy sau V14) |

Từ V10 trở đi, mỗi migration ghi một dòng vào `schema_migrations`. Lúc khởi động, Server đọc phiên bản cao nhất và ghi vào Nhật ký hệ thống:

- `Database ở migration V15.` nghĩa là database đã đủ cho mã hiện tại.
- `Database đang ở migration V10, mã hiện tại cần V12. Chưa bật: V11: ...; V12: ...` nghĩa là Server vẫn chạy, chức năng của các migration còn thiếu chạy ở chế độ tương thích.
- `Database chưa áp dụng migration V10 ...` nghĩa là Server chạy chế độ tương thích cho V10, V11 và V12.

## V10 — RBAC, audit, security events

**Tạo mới:** `schema_migrations`, `roles`, `permissions`, `role_permissions`, `user_roles`, `audit_logs`, `security_events`, cùng hai trigger chặn UPDATE/DELETE trên `audit_logs`.
**Không sửa và không xóa** bảng hoặc dữ liệu cũ.

**Dữ liệu khởi tạo:**
- 4 vai trò hệ thống: USER 10, MODERATOR 40, ADMIN 70, SUPER_ADMIN 100.
- 43 quyền.
- Mỗi người dùng hiện có được gán vai trò theo cột cũ `users.role`: `ADMIN` thành ADMIN, còn lại thành USER.
- **Không ai được cấp SUPER_ADMIN.** SUPER_ADMIN đầu tiên được gán trong GUI Server, xem [RBAC_GUIDE.md](RBAC_GUIDE.md).

**Tương thích:**
- Cột `users.role` được giữ nguyên. Server mới tự đồng bộ cột này khi đổi vai trò (`ADMIN` nếu người dùng có ADMIN hoặc SUPER_ADMIN).
- Server bản cũ vẫn chạy được trên database đã có V10.
- Server mới chạy được trên database chưa có V10, ở chế độ tương thích:
  - phân quyền theo `users.role`;
  - không ghi `audit_logs`;
  - trang "Vai trò & quyền" và "Nhật ký kiểm toán" báo chưa có bảng.

### Yêu cầu

- MySQL **≥ 8.0.29** (dùng `CREATE TRIGGER IF NOT EXISTS`). VPS đang dùng 8.4.13.
- Đã áp dụng V6–V9.
- Tài khoản chạy migration có quyền `CREATE`, `INSERT`, `TRIGGER`.
- Nếu MySQL bật binary log (mặc định ở 8.x), việc tạo trigger cần thêm điều kiện, tùy loại tài khoản:

  | Tài khoản chạy migration | Cần gì thêm |
  |---|---|
  | Có `SUPER` hoặc `SET_USER_ID` (ví dụ root trong container) | Không cần gì thêm |
  | Không có hai quyền trên | Đặt tạm `SET GLOBAL log_bin_trust_function_creators = 1;` trước khi chạy, rồi trả về `0` sau khi xong |

### Áp dụng (chỉ khi chủ dự án xác nhận)

Thay `<container>` bằng tên container MySQL thật (Compose trong repo đặt `studyConnect-mysql`). Mật khẩu nhập khi được hỏi, không ghi vào lệnh.

1. Sao lưu và ghi lại SHA-256:

   ```bash
   STAMP=$(date +%Y%m%d-%H%M%S); DIR=~/studyconnect-backups/$STAMP; mkdir -p "$DIR"
   docker exec -i <container> mysqldump -uroot -p --single-transaction --routines --triggers \
       --databases studyconnect > "$DIR/studyconnect-before-v10.sql"
   sha256sum "$DIR/studyconnect-before-v10.sql" | tee "$DIR/studyconnect-before-v10.sql.sha256"
   ```

2. Chạy thử trên một database nháp: nạp bản dump vào một MySQL riêng, chạy V10 hai lần để kiểm tra chạy lại an toàn, rồi chạy `RbacMySqlTest` (xem phần Kiểm thử).
3. Áp dụng thật:

   ```bash
   docker exec -i <container> mysql -uroot -p studyconnect < V10__rbac_audit_security.sql
   ```

4. Kiểm tra:

   ```sql
   SELECT version, description, applied_at FROM schema_migrations;               -- có dòng 10
   SELECT code, rank_level, is_system FROM roles ORDER BY rank_level;            -- 4 vai trò
   SELECT COUNT(*) FROM permissions;                                             -- 43
   SELECT r.code, COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id GROUP BY r.code;
   SELECT COUNT(*) FROM users u WHERE NOT EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id = u.id); -- 0
   SHOW TRIGGERS LIKE 'audit_logs';                                              -- 2 trigger
   ```

5. Khởi động lại Server. Nhật ký hệ thống phải có dòng `Database ở migration V10.`
6. Thiết lập SUPER_ADMIN đầu tiên trong GUI Server, theo [RBAC_GUIDE.md](RBAC_GUIDE.md).

### Hoàn tác (chỉ khi chủ dự án quyết định, sau khi sao lưu lại)

```sql
DROP TRIGGER IF EXISTS trg_audit_logs_no_update;
DROP TRIGGER IF EXISTS trg_audit_logs_no_delete;
DROP TABLE IF EXISTS security_events, audit_logs, user_roles, role_permissions, permissions, roles;
DELETE FROM schema_migrations WHERE version = 10;
```

Hoàn tác V10 làm mất các thứ chỉ lưu trong bảng mới:
- vai trò tùy chỉnh;
- vai trò MODERATOR và SUPER_ADMIN đã gán;
- toàn bộ nhật ký kiểm toán và sự kiện bảo mật.

Cột `users.role` vẫn còn, nên ADMIN cũ vẫn là ADMIN. Server mới tự quay về chế độ tương thích.

## V11 — Báo cáo vi phạm, kiểm duyệt, hạn chế quyền

Tệp: `V11__moderation.sql`. Chạy **sau V10** (bảng `user_restrictions` tham chiếu `permissions`).

**Tạo mới:**
- `content_reports`: báo cáo cho bài viết, bình luận, tài liệu và tài khoản; trạng thái PENDING → IN_REVIEW → RESOLVED/DISMISSED. Ràng buộc UNIQUE trên cột sinh `open_flag` bảo đảm mỗi người chỉ có một báo cáo **đang mở** cho cùng một đối tượng.
- `moderation_actions`: lịch sử kiểm duyệt (ai, làm gì, với nội dung/người dùng nào, theo báo cáo nào). Chỉ ghi thêm.
- `user_restrictions`: hạn chế một quyền của một người dùng đến `expires_at` (NULL = vô thời hạn).

**Dữ liệu:** chép toàn bộ `document_reports` (V9) sang `content_reports` (OPEN → PENDING, WRONG_INFO → MISINFORMATION), giữ id gốc ở `legacy_document_report_id`. Chạy lại không chép trùng. **Không sửa và không xóa** `document_reports`.

**Tương thích:**
- Server mới trên database chưa có V11: báo cáo tài liệu vẫn ghi vào `document_reports`; báo cáo bài viết/bình luận/tài khoản và hạn chế quyền báo "Database chưa áp dụng migration V11"; không có hạn chế nào được áp.
- Server bản cũ trên database đã có V11: vẫn đọc/ghi `document_reports` như trước (báo cáo mới của Server cũ không hiện trong Moderator Center).
- Từ V11, số "báo cáo đang mở" của tài liệu đọc từ `content_reports`.
- Thời điểm (gửi báo cáo, hết hạn hạn chế) do Server Java ghi và so sánh qua tham số, nên không phụ thuộc múi giờ phiên MySQL.

### Áp dụng (chỉ khi chủ dự án xác nhận)

Giống V10: sao lưu kèm SHA-256 (đặt tên `studyconnect-before-v11.sql`), chạy thử trên database nháp (hai lần), rồi:

```bash
docker exec -i <container> mysql -uroot -p studyconnect < V11__moderation.sql
```

Kiểm tra:

```sql
SELECT version, description FROM schema_migrations WHERE version = 11;          -- 1 dòng
SELECT COUNT(*) FROM document_reports r JOIN documents d ON d.id = r.document_id; -- bằng dòng dưới
SELECT COUNT(*) FROM content_reports WHERE legacy_document_report_id IS NOT NULL;
SELECT status, COUNT(*) FROM content_reports GROUP BY status;
```

Khởi động lại Server; Nhật ký hệ thống phải có `Database ở migration V11.` V11 không cần trigger, nên không cần thêm quyền như V10.

### Hoàn tác (chỉ khi chủ dự án quyết định, sau khi sao lưu lại)

```sql
DROP TABLE IF EXISTS user_restrictions, moderation_actions, content_reports;
DELETE FROM schema_migrations WHERE version = 11;
```

Mất: báo cáo gửi sau V11 (bài viết, bình luận, tài khoản và tài liệu mới), lịch sử kiểm duyệt, mọi hạn chế quyền (người bị hạn chế có lại quyền ngay). Báo cáo tài liệu cũ vẫn nằm trong `document_reports`.

## V12 — Thống kê tài liệu, quota, tài liệu trùng

Tệp: `V12__document_stats.sql`. Chạy **sau V11**. Hướng dẫn sử dụng: `docs/DOCUMENT_STATS_GUIDE.md`.

**Tạo mới:**
- `document_downloads`: mỗi lượt tải một dòng, cột `counted` = 1 nếu được tính. Được tính khi người tải không phải người tải lên và chưa được tính trong 24 giờ.
- `document_views`: lượt xem được tính.
- `document_quotas`: quota riêng của từng người. Không có dòng nghĩa là dùng mặc định trong `server.properties`.

**Thêm vào bảng cũ** (chỉ thêm khi chưa có, kiểm tra qua `information_schema`):
- cột `documents.view_count` (mặc định 0);
- chỉ mục `idx_documents_sha256 (sha256, status)`;
- chỉ mục `idx_documents_uploader_stats (uploader_id, status, created_at)`.

**Dữ liệu:** không sửa, không xóa dòng nào. `download_count` giữ nguyên số cũ. Bảng xếp hạng "Toàn thời gian" dùng số này; bảng tuần/tháng chỉ tính lượt tải sau V12.

**Thời điểm:** lượt tải/xem do MySQL ghi (`DEFAULT CURRENT_TIMESTAMP`) và so sánh bằng `NOW() - INTERVAL`. Biểu đồ chia ngày theo múi giờ của Server Java. Vì vậy kết quả không phụ thuộc `serverTimezone` của JDBC.

**Tương thích:**
- Server bản cũ trên database đã có V12: không đọc bảng và cột mới, vẫn chạy như trước.
- Server mới trên database chưa có V12: xem mục "Chế độ tương thích" trong `docs/DOCUMENT_STATS_GUIDE.md`. Server tự phát hiện khi V12 được áp dụng, trong vòng 60 giây.

**Phiên bản MySQL:** quota riêng dùng cú pháp `INSERT ... VALUES (...) AS alias`, cần MySQL 8.0.19 trở lên. VPS chạy 8.4.

### Áp dụng (chỉ khi chủ dự án xác nhận)

Giống V11:
1. Sao lưu kèm SHA-256, đặt tên `studyconnect-before-v12.sql`.
2. Chạy thử trên database nháp hai lần.
3. Áp dụng:

```bash
docker exec -i <container> mysql -uroot -p studyconnect < V12__document_stats.sql
```

Bảng `documents` lớn thì `ALTER TABLE` thêm cột và chỉ mục có thể mất vài giây. MySQL 8 thực hiện việc này trực tuyến (INSTANT/INPLACE), không khóa đọc.

Kiểm tra:

```sql
SELECT version, description FROM schema_migrations WHERE version = 12;            -- 1 dòng
SHOW COLUMNS FROM documents LIKE 'view_count';                                    -- 1 dòng, mặc định 0
SELECT DISTINCT index_name FROM information_schema.statistics
 WHERE table_schema = DATABASE() AND table_name = 'documents'
   AND index_name IN ('idx_documents_sha256', 'idx_documents_uploader_stats');    -- 2 dòng
SELECT COUNT(*) FROM document_downloads;                                          -- 0 ngay sau khi áp dụng
```

Khởi động lại Server (hoặc chờ 60 giây). Nhật ký hệ thống phải có `Database ở migration V12.`

### Hoàn tác (chỉ khi chủ dự án quyết định, sau khi sao lưu lại)

```sql
DROP TABLE IF EXISTS document_downloads, document_views, document_quotas;
ALTER TABLE documents DROP INDEX idx_documents_uploader_stats, DROP INDEX idx_documents_sha256,
                      DROP COLUMN view_count;
DELETE FROM schema_migrations WHERE version = 12;
```

Hoàn tác sẽ mất:
- lịch sử từng lượt tải/xem;
- số lượt xem;
- quota riêng (mọi người quay về quota mặc định).

`download_count` vẫn giữ số đã tăng. Nếu đã có khóa ngoại khác dùng chỉ mục `idx_documents_uploader_stats`, MySQL sẽ báo lỗi khi xóa chỉ mục. Khi đó chỉ xóa bảng và cột.

## V13 — Nexora AI

Tệp: `V13__nexora_ai.sql`. Chạy **sau V12**. Hướng dẫn sử dụng: `docs/NEXORA_AI_GUIDE.md`.

**Tạo mới** (chỉ thêm bảng, không sửa bảng hay dữ liệu cũ):

| Bảng | Nội dung | Khóa ngoại |
|---|---|---|
| `ai_conversations` | Cuộc hội thoại của từng người (tên, nguồn tài liệu gắn kèm, thời điểm cập nhật) | `user_id → users` (xóa người dùng thì xóa theo) |
| `ai_messages` | Tin nhắn hỏi/đáp: nội dung, trạng thái `PENDING/COMPLETED/FAILED/CANCELLED`, loại phân tích, model, nguồn trích dẫn (JSON), độ trễ, lỗi | `conversation_id → ai_conversations` (ON DELETE CASCADE) |
| `ai_jobs` | Mỗi lời gọi n8n (trả lời, lập chỉ mục, gỡ chỉ mục): trạng thái `QUEUED → RUNNING → COMPLETED/FAILED/CANCELLED`, số lần gọi, thời gian xử lý, mã lỗi | người dùng, hội thoại, tin nhắn (SET NULL) |
| `ai_usage` | Số yêu cầu theo người/ngày/loại (quota ngày và thống kê) | `user_id → users` |
| `ai_document_index` | Trạng thái nạp từng tài liệu vào Qdrant `PENDING/INDEXING/INDEXED/FAILED/REMOVED`, số đoạn/trang/trang OCR/ký tự | không có (nguồn có thể đã bị xóa) |

`ai_jobs` và `ai_usage` chỉ giữ số liệu, không giữ nội dung câu hỏi. Ngày trong `ai_usage` do Server tính theo múi giờ
Server và truyền vào, nên không phụ thuộc múi giờ MySQL. Lịch sử cũ của luồng `AI_RAG_QUERY` không lưu ở đâu nên không
có gì để chuyển đổi.

**Tương thích:**
- Server bản cũ trên database đã có V13: không đọc các bảng mới, chạy như trước.
- Server mới trên database chưa có V13: Nexora AI dùng luồng cũ `AI_RAG_QUERY` (không bật cờ `FEATURE_AI_CONVERSATIONS`),
  trang Nexora AI trên Server GUI ghi "database chưa chạy V13". Server tự phát hiện khi V13 được áp dụng, trong vòng 60 giây.

**Phiên bản MySQL:** ghi `ai_usage`/`ai_document_index` dùng `INSERT ... VALUES (...) AS incoming ON DUPLICATE KEY UPDATE`,
cần MySQL 8.0.19 trở lên. VPS chạy 8.4.

### Áp dụng (chỉ khi chủ dự án xác nhận)

1. Sao lưu kèm SHA-256, đặt tên `studyconnect-before-v13.sql`.
2. Chạy thử trên database nháp hai lần (tệp chạy lại an toàn).
3. Áp dụng:

```bash
docker exec -i <container> mysql -uroot -p studyconnect < V13__nexora_ai.sql
```

Kiểm tra:

```sql
SELECT version, description FROM schema_migrations WHERE version = 13;           -- 1 dòng
SELECT table_name FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name LIKE 'ai\_%' ORDER BY table_name;  -- có 5 bảng mới ở trên
SELECT COUNT(*) FROM ai_conversations;                                            -- 0 ngay sau khi áp dụng
```

Khởi động lại Server (hoặc chờ 60 giây). Nhật ký hệ thống phải có `Database ở migration V13.`

### Hoàn tác (chỉ khi chủ dự án quyết định, sau khi sao lưu lại)

```sql
DROP TABLE IF EXISTS ai_jobs, ai_messages, ai_conversations, ai_usage, ai_document_index;
DELETE FROM schema_migrations WHERE version = 13;
```

Hoàn tác sẽ mất toàn bộ lịch sử hội thoại Nexora, thống kê sử dụng AI và trạng thái lập chỉ mục (vector trong Qdrant
không bị xóa; nạp lại bằng nút **Nạp tài liệu chưa có chỉ mục** sau khi áp dụng lại). Phải xóa `ai_jobs` trước
`ai_messages`/`ai_conversations` vì khóa ngoại.

## V14 — Học tập với Nexora

Tệp: `V14__ai_learning.sql`. Chạy **sau V13**. Hướng dẫn sử dụng: `docs/AI_LEARNING_GUIDE.md`.

**Tạo mới** (chỉ thêm bảng, không sửa bảng hay dữ liệu cũ; mọi khóa ngoại tới `users` đều `ON DELETE CASCADE`):

| Bảng | Nội dung |
|---|---|
| `ai_summaries` | Bản tóm tắt: nguồn, kiểu tóm tắt, ngôn ngữ, trạng thái `PENDING/READY/FAILED/CANCELLED`, nội dung, phạm vi đã đọc (`pages_total`, `pages_covered`, `sections`, `ocr_pages`, `truncated`), model, lỗi, mã việc AI |
| `quiz_sets` | Đề trắc nghiệm: nguồn hoặc chủ đề, độ khó, phạm vi, khoảng trang, số câu yêu cầu/nhận được, trạng thái |
| `quiz_questions` | Câu hỏi, lựa chọn (JSON), đáp án, giải thích, trang nguồn. Xóa đề thì xóa theo. |
| `quiz_attempts` | Lần làm bài `PRACTICE/EXAM`, `IN_PROGRESS/SUBMITTED`, điểm, thời điểm bắt đầu/nộp |
| `quiz_attempt_answers` | Lựa chọn của từng câu trong một lần làm (khóa chính `attempt_id, question_id`) |
| `flashcard_decks` | Bộ thẻ: loại thẻ, nguồn hoặc chủ đề, trạng thái (bộ tự tạo là `READY`) |
| `flashcards` | Mặt trước/sau, chủ đề, độ khó, trang nguồn. Xóa bộ thẻ thì xóa theo. |
| `flashcard_progress` | Lịch ôn của từng người với từng thẻ: chuỗi nhớ, khoảng cách, hạn ôn, số lần ôn/quên (khóa chính `card_id, user_id`) |
| `flashcard_reviews` | Nhật ký mỗi lần ôn (nhớ/quên), dùng cho thống kê 7 ngày và chuỗi ngày học |
| `learning_preferences` | Chủ đề quan tâm (≤ 300 ký tự) và lựa chọn **dùng lịch sử xem/tải** (mặc định 0 = không dùng) |

**Thời điểm:** cột thời gian do MySQL ghi (`CURRENT_TIMESTAMP(3)`). Mốc so sánh từ Java (hạn ôn, "trước lúc khởi động") được
đổi sang đồng hồ MySQL bằng `NOW(3) - INTERVAL ? MICROSECOND` (`DatabaseTime`). Thống kê theo ngày chia theo múi giờ Server
Java. Vì vậy kết quả không phụ thuộc `serverTimezone` của JDBC hay múi giờ phiên MySQL. Bản này cũng sửa cách so sánh tương tự
trong `AiJobDAO`/`AiConversationDAO` của V13: trước đây, khi URL JDBC và MySQL khác múi giờ, việc phục hồi yêu cầu dở lúc khởi
động có thể bỏ sót yêu cầu.

**Tương thích:**
- Server bản cũ trên database đã có V14: không đọc các bảng mới.
- Server mới trên database chưa có V14: không bật cờ `AI_LEARNING`, menu **Học tập** của Client ẩn, các chức năng khác không
  đổi. Server tự phát hiện V14 trong vòng 60 giây.

**Phiên bản MySQL:** ghi lịch ôn và tùy chọn dùng `INSERT ... AS incoming ON DUPLICATE KEY UPDATE`, cần MySQL 8.0.19 trở lên.

### Áp dụng (chỉ khi chủ dự án xác nhận)

1. Sao lưu kèm SHA-256, đặt tên `studyconnect-before-v14.sql`.
2. Chạy thử trên database nháp hai lần (tệp chạy lại an toàn).
3. Áp dụng:

```bash
docker exec -i <container> mysql -uroot -p studyconnect < V14__ai_learning.sql
```

Kiểm tra:

```sql
SELECT version, description FROM schema_migrations WHERE version = 14;            -- 1 dòng
SELECT COUNT(*) FROM information_schema.tables
 WHERE table_schema = DATABASE()
   AND table_name IN ('ai_summaries','quiz_sets','quiz_questions','quiz_attempts','quiz_attempt_answers',
                      'flashcard_decks','flashcards','flashcard_progress','flashcard_reviews','learning_preferences');  -- 10
```

Nhật ký hệ thống phải có `Database ở migration V14.`

### Hoàn tác (chỉ khi chủ dự án quyết định, sau khi sao lưu lại)

```sql
DROP TABLE IF EXISTS quiz_attempt_answers, quiz_attempts, quiz_questions, quiz_sets,
                     flashcard_reviews, flashcard_progress, flashcards, flashcard_decks,
                     ai_summaries, learning_preferences;
DELETE FROM schema_migrations WHERE version = 14;
```

Hoàn tác sẽ mất mọi bản tóm tắt, đề, bài làm, bộ thẻ, lịch ôn và tùy chọn gợi ý. Lượt dùng AI trong `ai_usage` (V13) vẫn giữ.

## V15 — Nexora hỗ trợ quản trị

Tệp: `V15__ai_insight.sql`. Chạy **sau V14**. Hướng dẫn sử dụng: `docs/AI_ADMIN_GUIDE.md`.

**Tạo mới** (chỉ thêm bảng, không sửa bảng hay dữ liệu cũ):

| Bảng | Nội dung |
|---|---|
| `ai_moderation_reviews` | Đề xuất của Nexora cho một báo cáo vi phạm: trạng thái `PENDING/READY/FAILED/CANCELLED`, nhận định, mức độ, độ tin cậy, tóm tắt, giải thích, đề xuất xử lý, dấu hiệu Server đếm (JSON), phạm vi đã đọc, model, lỗi, người yêu cầu, mã việc AI. Xóa báo cáo thì xóa theo; xóa người yêu cầu thì để `NULL`. |
| `ai_security_reports` | Báo cáo phân tích bảo mật: khoảng thời gian, phát hiện theo luật đúng như đã gửi cho model (`findings_json`), số phát hiện, mức rủi ro **theo luật**, nội dung Markdown của AI, model, lỗi. |

**Quyết định cuối cùng không lưu ở đây.** Khi đọc, Server ghép đề xuất với `content_reports` và `moderation_actions` (V11):
thao tác mạnh nhất ghi sau lúc yêu cầu đề xuất (xóa > ẩn > hạn chế > cảnh báo > bỏ qua > đã xử lý) là quyết định; nếu không
có thao tác thì dùng trạng thái đóng của báo cáo. Vì vậy lịch sử kiểm duyệt cũ vẫn là nguồn duy nhất.

**Tương thích:**
- Server bản cũ trên database đã có V15: không đọc các bảng mới.
- Server mới trên database chưa có V15: không bật cờ `AI_MODERATION` (Client ẩn thẻ "Nexora gợi ý"); trang
  **Nhật ký kiểm toán → Phân tích bảo mật** vẫn chạy phát hiện theo luật, chỉ nút "Tạo báo cáo bằng Nexora" báo cần V15.
  Server tự phát hiện V15 trong vòng 60 giây.
- Từ bản này Server ghi thêm sự kiện `LOGIN_SUCCEEDED` (INFO) vào `security_events` (V10) khi đăng nhập thành công, để phát
  hiện đăng nhập quản trị từ IP mới và đăng nhập thành công sau nhiều lần sai. Sự kiện chỉ có mã người dùng, tên đăng nhập và
  IP; không có mật khẩu hay token. Lỗi tải tệp (`UPLOAD_REJECTED`) và kết nối File Server bất thường
  (`FILE_CONNECTION_REJECTED`, `FILE_CONNECTION_ABORTED`) cũng được ghi, tối đa một dòng mỗi phút cho mỗi loại, IP và người
  dùng; số lần bị gộp được cộng vào mô tả của dòng kế tiếp.

### Áp dụng (chỉ khi chủ dự án xác nhận)

1. Sao lưu kèm SHA-256, đặt tên `studyconnect-before-v15.sql`.
2. Chạy thử trên database nháp hai lần (tệp chạy lại an toàn). Đã chạy thử hai lần trên MySQL 8.0.44 (database nháp cổng
   3399) khi phát triển.
3. Áp dụng:

```bash
docker exec -i <container> mysql -uroot -p studyconnect < V15__ai_insight.sql
```

Kiểm tra:

```sql
SELECT version, description FROM schema_migrations WHERE version = 15;            -- 1 dòng
SELECT COUNT(*) FROM information_schema.tables
 WHERE table_schema = DATABASE() AND table_name IN ('ai_moderation_reviews', 'ai_security_reports');  -- 2
```

Nhật ký hệ thống phải có `Database ở migration V15.`

### Hoàn tác (chỉ khi chủ dự án quyết định, sau khi sao lưu lại)

```sql
DROP TABLE IF EXISTS ai_moderation_reviews, ai_security_reports;
DELETE FROM schema_migrations WHERE version = 15;
```

Hoàn tác chỉ mất các đề xuất và báo cáo của Nexora. Báo cáo vi phạm, lịch sử kiểm duyệt và `security_events` không đổi.

## Giai đoạn 7–9: không có migration mới

Kế hoạch ban đầu dự trù V16 cho sao lưu và bảo mật, nhưng cuối cùng không cần:

- Danh sách bản sao lưu, trạng thái kiểm tra và lịch sử khôi phục nằm **cạnh tệp sao lưu** (`<tên>.zip.json`, `restore-history.jsonl`), không lưu trong database. Nhờ vậy danh sách vẫn đúng sau khi khôi phục một bản database cũ.
- Sự kiện mới (`CONNECTION_LIMITED`, `BACKUP_*`) và audit mới (`BACKUP_*`, `MAINTENANCE_*`, `SECURITY_UNBLOCK`, `ADMIN_REAUTH`) dùng bảng `security_events` và `audit_logs` sẵn có. Cột `event_type`/`action` là chuỗi, nên không cần đổi schema.
- Chế độ bảo trì lưu ở `server-data/maintenance.json`.

Từ Giai đoạn 7, trước khi áp dụng migration có thể dùng trang **Sao lưu & khôi phục** trên GUI Server (hoặc `BackupTool`) thay cho `mysqldump` thủ công. Bản sao lưu có manifest SHA-256 và khôi phục thử được vào database riêng. Xem [BACKUP_RESTORE.md](BACKUP_RESTORE.md).

## Kiểm thử trên MySQL thật

`RbacMySqlTest` **ghi dữ liệu**: tạo tài khoản thử tên `rbt_*`, rồi xóa chúng khi kết thúc. Các dòng nó ghi vào `audit_logs` và `security_events` thì không xóa được, vì có trigger chặn. Vì vậy test chỉ chạy khi URL trỏ vào `localhost` hoặc `127.0.0.1`; **không trỏ vào database production**.

```bash
mvn -pl server -am test -Dtest=RbacMySqlTest -Dsurefire.failIfNoSpecifiedTests=false \
  "-Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/studyconnect?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
```

Tùy chọn: `-Dstudyconnect.test.mysql.rbac.user=<user>` (mặc định root). Mật khẩu đặt trong biến môi trường `STUDYCONNECT_DB_PASSWORD`.

Test kiểm tra:
- đồng bộ `users.role`;
- chuyển ADMIN cũ sang `user_roles`;
- vai trò tùy chỉnh;
- bảo vệ SUPER_ADMIN cuối cùng;
- trigger chỉ cho thêm vào `audit_logs`;
- sổ `schema_migrations`;
- luồng đăng nhập quản trị GUI và thiết lập SUPER_ADMIN đầu tiên trên dữ liệu thật.

Tài khoản thử dùng `PasswordUtils.hash` và mật khẩu viết sẵn trong test. Đó không phải mật khẩu thật của ai.

`ModerationMySqlTest` (cùng tham số, `-Dtest=ModerationMySqlTest`) cần database đã có V10 + V11. Test tạo tài khoản `mdt_*` rồi xóa chúng cùng báo cáo, lịch sử và hạn chế của chúng. Test kiểm tra:
- sổ migration ở V11 và mọi báo cáo tài liệu cũ đã được chép;
- chống trùng báo cáo đang mở, tìm kiếm, nhận/trả/đóng/mở lại, đóng hàng loạt theo nội dung;
- giới hạn tần suất và hạn chế quyền theo giờ của Server Java (chạy với `serverTimezone=UTC` trên máy +07 vẫn đúng);
- `PermissionService` chặn đúng quyền bị hạn chế, hạn chế quá hạn hết tác dụng ngay, gỡ/hết hạn.

`DocumentStatsMySqlTest` (cùng tham số, `-Dtest=DocumentStatsMySqlTest`) cần database đã có V12. Test tạo tài khoản `dst_*` cùng tài liệu của chúng, rồi xóa chúng cùng lượt tải/xem và quota khi kết thúc. Test kiểm tra:
- sổ migration ở V12, cột `view_count` và hai chỉ mục mới;
- lượt tải/xem chỉ tính một lần mỗi 24 giờ, không tính người tải lên, giới hạn lượt được tính mỗi ngày;
- tổng hợp theo người dùng, biểu đồ theo ngày (lượt tải lùi 25 giờ nằm ở ngày hôm trước);
- bảng xếp hạng tuần và toàn thời gian, tài liệu bị ẩn bị loại;
- quota riêng (thêm, ghi đè, xóa);
- phát hiện bản trùng của chính người tải lên;
- truy vấn quản trị: lọc trùng, tìm theo SHA-256, phân trang ở database, nhóm trùng, dung lượng từng người, tổng quan.

`InsightMySqlTest` (cùng tham số, `-Dtest=InsightMySqlTest`) cần database đã có V15. Test tạo tài khoản `ins_*`, bài viết,
bình luận, báo cáo và sự kiện bảo mật thử (IP thuộc dải tài liệu 198.51.100.0/24), rồi xóa chúng khi kết thúc. Test kiểm tra:
- bằng chứng đọc đúng nội dung, số báo cáo, lịch sử kiểm duyệt, nội dung trùng, và không đọc email;
- vòng đời đề xuất (tạo, gắn việc AI, chỉ kết thúc một lần, phục hồi sau khởi động lại);
- quyết định của kiểm duyệt viên suy ra từ `moderation_actions` (chọn thao tác mạnh nhất);
- các truy vấn gom sự kiện bảo mật: theo IP, theo tài khoản, thành công sau nhiều lần sai, tài khoản quản trị đăng nhập từ
  IP mới (IP đã dùng trong 30 ngày thì không báo);
- vòng đời báo cáo phân tích bảo mật.
