# Migration database

Các tệp migration nằm trong `server/src/main/resources/db/migration/`. Server **không tự chạy migration**: chủ dự án sao lưu rồi áp dụng thủ công, theo thứ tự số phiên bản. `server/src/main/resources/database.sql` là schema đầy đủ cho cài đặt mới (đã gồm V2–V10).

## Trạng thái

| Phiên bản | Nội dung | VPS |
|---|---|---|
| V2–V5 | Tin nhắn, lượt thích, tệp AI, theo dõi/thông báo/cuộc gọi | đã áp dụng |
| V6–V9 | Chat nhóm, cuộc gọi nhóm, nhóm học tập, thư viện tài liệu | đã áp dụng 14/12/2026 |
| **V10** | RBAC, nhật ký kiểm toán, sự kiện bảo mật, sổ `schema_migrations` | **chưa áp dụng** |

Từ V10 trở đi, mỗi migration ghi một dòng vào `schema_migrations`. Lúc khởi động, Server đọc phiên bản cao nhất và ghi vào Nhật ký hệ thống:

- `Database ở migration V10.` nghĩa là database đã đủ.
- `Database chưa áp dụng migration V10 ...` nghĩa là Server vẫn chạy, nhưng ở chế độ tương thích.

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
