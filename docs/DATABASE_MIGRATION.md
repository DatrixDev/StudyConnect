# Migration database

Các tệp migration nằm trong `server/src/main/resources/db/migration/`. Server **không tự chạy migration**: chủ dự án sao lưu rồi áp dụng thủ công, theo thứ tự số phiên bản. `server/src/main/resources/database.sql` là schema đầy đủ cho cài đặt mới (đã gồm V2–V11).

## Trạng thái

| Phiên bản | Nội dung | VPS |
|---|---|---|
| V2–V5 | Tin nhắn, lượt thích, tệp AI, theo dõi/thông báo/cuộc gọi | đã áp dụng |
| V6–V9 | Chat nhóm, cuộc gọi nhóm, nhóm học tập, thư viện tài liệu | đã áp dụng 14/12/2026 |
| **V10** | RBAC, nhật ký kiểm toán, sự kiện bảo mật, sổ `schema_migrations` | **chưa áp dụng** |
| **V11** | Báo cáo vi phạm chung, lịch sử kiểm duyệt, hạn chế quyền có thời hạn | **chưa áp dụng** (cần V10 trước) |

Từ V10 trở đi, mỗi migration ghi một dòng vào `schema_migrations`. Lúc khởi động, Server đọc phiên bản cao nhất và ghi vào Nhật ký hệ thống:

- `Database ở migration V11.` nghĩa là database đã đủ cho mã hiện tại.
- `Database đang ở migration V10, mã hiện tại cần V11. Chưa bật: V11: ...` nghĩa là Server vẫn chạy, chức năng của V11 ở chế độ tương thích.
- `Database chưa áp dụng migration V10 ...` nghĩa là Server chạy chế độ tương thích cho cả V10 và V11.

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
