# Sao lưu và khôi phục (GĐ7)

Áp dụng spec §27 (sao lưu) và §28 (khôi phục). Mã nguồn nằm trong `server/src/main/java/com/studyconnect/server/backup/`.
Giao diện là trang **Sao lưu & khôi phục** trên GUI Server, cần quyền `BACKUP_MANAGE` (mặc định chỉ SUPER_ADMIN).

## Bản sao lưu gồm những gì

Mỗi bản sao lưu là một tệp `studyconnect-backup-YYYYMMDD-HHMMSS-<loại>.zip` trong `backup.dir`
(mặc định `server-data/backups`, quyền thư mục `rwx------` trên Linux). Bên cạnh tệp zip có thêm hai tệp:

- `<tên>.zip.sha256`: checksum của cả tệp, cùng định dạng với `sha256sum`.
- `<tên>.zip.json`: trạng thái bản sao lưu (đã tạo, kiểm tra, chép ra ngoài).

Danh sách bản sao lưu được đọc trực tiếp từ thư mục này, không lưu trong database. Vì vậy danh sách vẫn đúng sau khi khôi phục database, và không cần migration mới (không có V16).

| Mục trong zip | Nội dung |
| --- | --- |
| `database/studyconnect.sql` | Toàn bộ bảng, trigger, view. Đọc trong **một snapshot nhất quán** (`START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY`), nên người dùng vẫn dùng Server bình thường khi đang sao lưu. Tệp này nạp được bằng trình khách `mysql`. |
| `files/posts/…`, `files/avatars/…`, `files/library/…`, `files/ai/…` | Tệp đính kèm bài viết, ảnh đại diện, thư viện tài liệu, tệp gửi Nexora. Symlink bị bỏ qua và được ghi lại. |
| `config/server.properties` | Cấu hình. Giá trị của khóa có chữ password/secret/key/token được thay bằng `<đã che>`. |
| `config/environment.txt` | **Chỉ tên** các biến môi trường `STUDYCONNECT_*`/`NEXORA_*` đang đặt, không có giá trị. |
| `qdrant/<collection>.snapshot` | Snapshot Qdrant (tùy chọn, khi cấu hình `NEXORA_QDRANT_URL`). |
| `n8n/workflows.json` | Workflow n8n lấy qua API (tùy chọn, khi có `NEXORA_N8N_API_KEY`). Credential **không** được xuất. |
| `manifest.json` | Kích thước và SHA-256 của từng mục, số dòng từng bảng, phiên bản schema, trạng thái từng thành phần, danh sách tệp mà database tham chiếu nhưng không có trong kho. |

Hội thoại AI, lịch sử học tập, audit log đều nằm trong database nên có sẵn trong `database/studyconnect.sql`.

**Bí mật không nằm trong bản sao lưu.** Mật khẩu database, secret nội bộ, khóa API, mật khẩu keystore TLS chỉ có trong `server.env` trên VPS. Hãy lưu tệp đó riêng, ví dụ trong trình quản lý mật khẩu (spec §27: "sao lưu riêng bằng phương thức bảo mật phù hợp").

Bản sao lưu vẫn chứa dữ liệu cá nhân của người dùng. Thư mục ngoài máy chủ phải là nơi có kiểm soát truy cập (ổ mã hóa hoặc chia sẻ mạng riêng).

## Trạng thái của bản sao lưu

| Trạng thái | Ý nghĩa |
| --- | --- |
| Đã tạo | Đủ database và tệp. |
| Thiếu thành phần phụ | Database và tệp đủ, nhưng snapshot Qdrant hoặc export n8n lỗi. Lỗi được ghi trong chi tiết. |
| Thất bại | Không tạo được. Không để lại tệp dở. Có sự kiện `BACKUP_FAILED` mức Cao. |
| Mất tệp | Còn bản ghi `.json` nhưng tệp zip đã bị xóa hoặc di chuyển. |

Cột **Khôi phục thử** phân biệt ba mức: *Chưa kiểm thử*, *Checksum đúng* và *Đã khôi phục thử thành công*. Theo spec, một bản sao lưu chỉ được coi là hoàn thành khi đạt mức cuối.

## Lịch tự động và lưu giữ

| Khóa `server.properties` | Mặc định | Ý nghĩa |
| --- | --- | --- |
| `backup.dir` (env `STUDYCONNECT_BACKUP_DIR`) | `server-data/backups` | Thư mục sao lưu |
| `backup.schedule.enabled` | `true` | Bật lịch |
| `backup.schedule.time` | `02:00` | Giờ chạy theo giờ máy Server |
| `backup.retention.days` | `30` | Xóa bản cũ hơn số ngày này |
| `backup.retention.min.keep` | `3` | Luôn giữ ít nhất số bản dùng được này |
| `backup.min.free.mb` | `1024` | Dung lượng trống tối thiểu còn lại sau khi sao lưu |
| `backup.remote.timeout.seconds` | `600` | Thời gian chờ tối đa cho Qdrant/n8n |
| `backup.offsite.dir` (env `STUDYCONNECT_BACKUP_OFFSITE_DIR`) | trống | Thư mục ngoài máy chủ |

Lịch chạy mỗi ngày một lần. Nếu Server tắt đúng giờ hẹn, lần bật lại sẽ chạy bù. Lịch không chạy khi đang bảo trì.

Sau mỗi lần sao lưu tự động, lịch lần lượt làm:

1. Khôi phục thử, nếu đã cấu hình database riêng.
2. Chép ra ngoài máy chủ, nếu đã cấu hình. Bản chép được kiểm lại SHA-256 trước khi đổi tên.
3. Dọn bản cũ theo quy tắc lưu giữ.

Khi dọn, Server luôn giữ bản đã khôi phục thử thành công gần nhất, kể cả khi nó cũ hơn số ngày quy định.

## Khôi phục thử (database riêng)

Cấu hình trong `server.env`:

```
STUDYCONNECT_BACKUP_VERIFY_DB_URL=jdbc:mysql://127.0.0.1:3308/studyconnect_restore_check?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8
STUDYCONNECT_BACKUP_VERIFY_DB_USERNAME=sc_restore
STUDYCONNECT_BACKUP_VERIFY_DB_PASSWORD=...
```

Tạo database và tài khoản chỉ có quyền trên database đó (chủ dự án tự làm):

```sql
CREATE DATABASE studyconnect_restore_check CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER 'sc_restore'@'%' IDENTIFIED BY '<mật khẩu mạnh>';
GRANT ALL PRIVILEGES ON studyconnect_restore_check.* TO 'sc_restore'@'%';
```

Server **từ chối** khôi phục thử nếu tên database đích trùng database đang chạy, hoặc không chứa một trong các chữ `restore`, `verify`, `test`, `scratch`. Điều kiện này được kiểm cả trước và sau khi kết nối.

Quá trình khôi phục thử:

1. Kiểm checksum.
2. Xóa sạch database thử.
3. Nạp bản sao lưu.
4. So số dòng từng bảng với manifest.
5. Xóa sạch database thử lần nữa, để không lưu bản sao dữ liệu cá nhân ở đó.

## Khôi phục thật

Server **không bao giờ tự khôi phục** vào production. Khôi phục thật cần đủ năm điều kiện:

1. TCP Server đã dừng (nút Dừng Server). Server kiểm lại điều kiện này ngay trước khi bắt đầu.
2. Đọc **kế hoạch khôi phục**: database và thư mục nào bị thay, số dòng hiện tại so với sau khi khôi phục. Kế hoạch có cảnh báo khi schema của bản sao lưu cũ hơn hoặc mới hơn, tên database khác, có tệp thiếu, hoặc có thành phần lỗi.
3. Gõ đúng tên bản sao lưu.
4. Nhập lại mật khẩu tài khoản quản trị đang đăng nhập (`ADMIN_REAUTH`, spec §30). Lần nhập sai được tính vào bộ chống dò mật khẩu.
5. Có quyền `BACKUP_MANAGE`.

Server xử lý theo thứ tự sau:

1. Kiểm checksum từng mục. Nếu sai thì dừng, chưa có gì thay đổi.
2. Bật **chế độ bảo trì** (`server-data/maintenance.json`). Trạng thái này được giữ qua khởi động lại; tệp hỏng cũng được coi là đang bảo trì.
3. Tạo bản sao lưu loại **Trước khôi phục**. Nếu bước này lỗi thì dừng và tắt bảo trì, chưa có gì thay đổi.
4. Xóa bảng và view, rồi nạp database. Mỗi câu lệnh được kiểm theo danh sách cho phép (`MySqlRestorer`):
   - Chỉ chấp nhận `SET` phiên, `DROP … IF EXISTS`, `CREATE TABLE/VIEW/TRIGGER`, và `INSERT` có giá trị hằng.
   - Từ chối `INTO OUTFILE`, `LOAD_FILE`, `LOAD DATA`, `GRANT`, `CREATE USER`, `DROP DATABASE`, `SHUTDOWN`.
5. Nếu nạp lỗi, Server tự nạp lại bản Trước khôi phục, tức là **rollback**.
6. Thay thư mục tệp. Thư mục cũ được **đổi tên** thành `<thư mục>.before-restore-<thời điểm>`, không bị xóa. Tệp mới được giải nén có kiểm chống zip-slip. Nếu bước này lỗi, Server trả thư mục cũ về và rollback database.
7. Ghi `restore-history.jsonl`, audit `BACKUP_RESTORE` và sự kiện bảo mật `BACKUP_RESTORED` mức Cao.
8. **Giữ chế độ bảo trì bật**. Quản trị viên kiểm tra dữ liệu, khởi động Server, rồi tắt bảo trì ở trang Sao lưu & khôi phục.

Qdrant và n8n **không** được khôi phục tự động. Nếu cần, làm thủ công:

- Qdrant: `PUT /collections/<collection>/snapshots/upload`, lấy tệp từ `qdrant/` sau khi giải nén.
- n8n: Import từ tệp `n8n/workflows.json`, rồi gán lại credential.

Không ghi đè collection hay workflow đang chạy khi chưa sao lưu chúng.

## Chế độ bảo trì

Khi bật chế độ bảo trì:

- TCP Server từ chối mọi yêu cầu, trừ `PING`, `CLIENT_HELLO`, `LOGOUT`, và trả thông điệp "Hệ thống đang bảo trì: …".
- File Server từ chối mọi thao tác.
- HTTP nội bộ cho n8n trả `503`.
- Lịch sao lưu không chạy.

Bật hoặc tắt ở nút **Bật/tắt bảo trì**. Mỗi lần đổi được ghi audit `MAINTENANCE_ENABLE` hoặc `MAINTENANCE_DISABLE`.

## Công cụ dòng lệnh

Dùng khi GUI Server không chạy, hoặc để khôi phục thử trên máy khác. Công cụ không bao giờ ghi vào database đang chạy.

```bash
java -cp studyconnect-server.jar com.studyconnect.server.backup.BackupTool verify <bản.zip>
STUDYCONNECT_RESTORE_DB_PASSWORD=... java -cp studyconnect-server.jar com.studyconnect.server.backup.BackupTool \
    restore-test <bản.zip> "jdbc:mysql://127.0.0.1:3308/studyconnect_restore_check" sc_restore
java -cp studyconnect-server.jar com.studyconnect.server.backup.BackupTool extract <bản.zip> <thư mục trống>
```

Mã thoát: `0` là đạt, `1` là không đạt hoặc lỗi, `2` là sai cách dùng.

## Audit và sự kiện

| Audit | Khi nào |
| --- | --- |
| `BACKUP_CREATE` | Sao lưu thủ công |
| `BACKUP_VERIFY` | Kiểm tra checksum |
| `BACKUP_RESTORE_TEST` | Khôi phục thử (thủ công hoặc theo lịch, người thực hiện là SYSTEM) |
| `BACKUP_RESTORE` | Khôi phục thật |
| `BACKUP_OFFSITE` | Chép ra ngoài máy chủ |
| `BACKUP_RETENTION_DELETE` | Xóa bản cũ |
| `MAINTENANCE_ENABLE` / `MAINTENANCE_DISABLE` | Đổi chế độ bảo trì |
| `ADMIN_REAUTH` | Nhập lại mật khẩu trước khi khôi phục |

Các sự kiện bảo mật liên quan, hiện ở Trung tâm bảo mật:

| Sự kiện | Mức |
| --- | --- |
| `BACKUP_FAILED` | Cao |
| `BACKUP_VERIFY_FAILED` | Cao |
| `BACKUP_RESTORED` | Cao |

Trung tâm bảo mật còn cảnh báo khi:

- Chưa có bản sao lưu dùng được.
- Bản gần nhất cũ hơn 48 giờ.
- Chưa khôi phục thử thành công lần nào.
- Lần sao lưu gần nhất thất bại.

## Test

| Test | Chạy ở đâu | Kiểm gì |
| --- | --- | --- |
| `SqlScriptReaderTest` | Mọi máy | Tách câu lệnh giống trình khách mysql, danh sách cho phép của bộ khôi phục, bỏ DEFINER, thoát chuỗi |
| `BackupServiceTest` | Mọi máy | Checksum, che bí mật, tệp thiếu, zip hỏng, sao lưu lỗi không để lại tệp, thành phần AI lỗi → PARTIAL, retention, danh sách, zip-slip, khóa thao tác, lịch chạy bù và không chạy khi bảo trì, chế độ bảo trì bền |
| `BackupToolTest` | Mọi máy | verify / extract / restore-test từ chối database gốc |
| `MaintenanceRouterTest` | Mọi máy | TCP từ chối yêu cầu khi bảo trì |
| `BackupMySqlTest` | MySQL nháp (`-Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:...`) | Sao lưu rồi khôi phục **từng giá trị** (emoji, nhị phân 0–255, JSON, DATETIME(3)/TIMESTAMP(3), BIT, DECIMAL, ENUM, cột sinh), trigger, view, khóa ngoại, AUTO_INCREMENT; khôi phục thật đưa database và tệp về đúng thời điểm sao lưu; rollback khi bản sao lưu có câu lệnh lỗi; sao lưu schema StudyConnect thật V15 và khôi phục thử sang database riêng (cả qua công cụ dòng lệnh) |

Chưa chạy trên MySQL 8.4 của VPS và chưa có Qdrant/n8n thật. Xem `IMPLEMENTATION_PROGRESS.md` để biết những việc chủ dự án cần tự làm.
