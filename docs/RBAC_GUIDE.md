# Phân quyền (RBAC) và quản trị trên GUI Server

Áp dụng từ Giai đoạn 1 của đợt nâng cấp. Cần migration V10, xem [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md). Khi database chưa có V10, Server chạy ở chế độ tương thích. Xem cuối trang.

## Vai trò và nhóm quyền

Có 43 quyền, chia thành 4 nhóm. Danh sách đầy đủ ở `common/.../protocol/Permission.java` và trong bảng `permissions`.

| Nhóm | Ví dụ quyền |
|---|---|
| Người dùng | đăng bài, bình luận, nhắn tin, gọi, nhóm học tập, tài liệu, Nexora AI |
| Kiểm duyệt | `CONTENT_MODERATE`, `REPORT_VIEW`, `REPORT_HANDLE`, `USER_WARN`, `USER_RESTRICT`, `MODERATION_HISTORY_VIEW` |
| Quản trị | `USER_VIEW`, `USER_LOCK`, `SESSION_MANAGE`, `DOCUMENT_MANAGE`, `CALL_MANAGE`, `AI_MONITOR`, `SECURITY_VIEW` |
| Hệ thống | `ROLE_MANAGE`, `PERMISSION_MANAGE`, `ADMIN_ACCOUNT_MANAGE`, `SYSTEM_CONFIG`, `BACKUP_MANAGE`, `AUDIT_LOG_VIEW` |

| Vai trò hệ thống | Rank | Quyền mặc định |
|---|---|---|
| USER — Thành viên | 10 | nhóm Người dùng |
| MODERATOR — Kiểm duyệt viên | 40 | + Kiểm duyệt |
| ADMIN — Quản trị viên | 70 | + Quản trị |
| SUPER_ADMIN — Quản trị viên cấp cao | 100 | toàn bộ, không sửa được |

Một tài khoản có thể giữ nhiều vai trò; quyền là hợp của các vai trò đang bật. Mọi tài khoản luôn còn ít nhất một vai trò.

Có thể tạo vai trò tùy chỉnh, ví dụ một vai trò chỉ xem audit. Mã vai trò gồm 3–50 ký tự A–Z, 0–9 và `_`; rank 1–99.

## Server kiểm tra quyền thế nào

- Mỗi `ActionType` của giao thức TCP đều được ánh xạ tới một quyền trong `ActionPermissions`. Test `ActionPermissionsTest` sẽ báo lỗi nếu có action mới chưa được ánh xạ.
- Các cổng khác cũng kiểm quyền:
  - File Server: đăng bài cần `POST_CREATE`, ảnh đại diện cần `PROFILE_UPDATE`, tải tài liệu lên cần `DOCUMENT_UPLOAD`, tải về/xem trước cần `DOCUMENT_DOWNLOAD`.
  - Tải tệp cho Nexora AI (PDF, Office, văn bản, mã nguồn, ảnh) cần `AI_CHAT`; Server kiểm cả nội dung tệp, không chỉ đuôi.
  - Các action `AI_STATUS`, `AI_CONVERSATION_*`, `AI_CHAT_SEND/CANCEL/RETRY` cần `AI_CHAT` và chỉ thao tác trên hội thoại của chính mình.
  - Trên GUI Server, **Lập chỉ mục lại tài liệu** và **Nạp tài liệu chưa có chỉ mục** cần `AI_MONITOR` và ghi `audit_logs`
    (`AI_DOCUMENT_REINDEX`, `AI_INDEX_BACKFILL`). Xem [NEXORA_AI_GUIDE.md](NEXORA_AI_GUIDE.md).
  - Học tập với Nexora ([AI_LEARNING_GUIDE.md](AI_LEARNING_GUIDE.md)): tóm tắt cần `AI_CHAT`, tạo đề cần `AI_GENERATE_QUIZ`,
    tạo thẻ bằng AI cần `AI_GENERATE_FLASHCARD`, gợi ý tài liệu cần `DOCUMENT_DOWNLOAD`. Xem, làm bài, ôn thẻ, tự tạo bộ thẻ và
    thống kê chỉ cần đăng nhập và chỉ chạm tới dữ liệu của chính mình. Nguồn tài liệu được kiểm tra lại quyền xem ở Server
    (tài liệu nhóm, tài liệu ẩn), kể cả với từng tài liệu được gợi ý.
- Quyền được cache 30 giây cho mỗi người dùng. Khi vai trò thay đổi, cache được xóa ngay. Server gửi sự kiện `PERMISSIONS_CHANGED` tới Client giao thức v3, và Client cập nhật giao diện ngay, không cần đăng nhập lại.
- Client chỉ dùng quyền để ẩn hoặc hiện nút. Server luôn kiểm tra lại mọi thao tác.
- Lần bị từ chối qua TCP được ghi vào `security_events` (`PERMISSION_DENIED`, kèm action và IP). Lần bị từ chối trên GUI Server được ghi vào `audit_logs` (kết quả `DENIED`).
- Từ V11, kiểm duyệt viên có thể **hạn chế tạm thời** một quyền nhóm Người dùng của một tài khoản (ví dụ cấm bình luận 1 ngày). Quyền bị hạn chế bị từ chối kèm lý do và thời gian còn lại, và không ghi `security_events`. Xem [MODERATION_GUIDE.md](MODERATION_GUIDE.md).

### Chống leo thang quyền

- Không ai tự đổi vai trò của chính mình, và không ai tự khóa tài khoản của chính mình.
- Người không phải SUPER_ADMIN chỉ gán hoặc thu hồi được vai trò có rank **thấp hơn** rank cao nhất của mình, và vai trò đó không được có quyền mà mình không có. Cũng không thao tác được với tài khoản có rank ngang hoặc cao hơn mình.
- Gán hoặc thu hồi vai trò từ rank 70 (ADMIN) trở lên, hoặc thao tác với tài khoản đang giữ vai trò đó, cần thêm `ADMIN_ACCOUNT_MANAGE`.
- Hệ thống luôn giữ ít nhất một SUPER_ADMIN đang hoạt động: không thu hồi được vai trò đó và không khóa được tài khoản đó.
- Chỉ SUPER_ADMIN được sửa quyền của vai trò hệ thống. Rank của vai trò hệ thống không đổi được, và cũng không vô hiệu hóa được. SUPER_ADMIN không sửa được.

## Đăng nhập quản trị trên GUI Server

GUI Server phân biệt hai người:

- **Người vận hành:** người mở ứng dụng trên VPS. Giữ quyền khởi động/dừng Server và xem Dashboard, Giám sát mạng, Nhật ký hệ thống, Cài đặt Server.
- **Quản trị viên:** đăng nhập bằng tài khoản StudyConnect có quyền quản trị (nút **Đăng nhập quản trị** ở góc trên). Các trang khác yêu cầu quyền:

| Trang | Quyền cần có (một trong) |
|---|---|
| Người dùng | `USER_VIEW` (khóa/mở khóa thêm `USER_LOCK`; đổi vai trò thêm `ROLE_MANAGE`) |
| Quản lý nội dung | `CONTENT_MODERATE`, `REPORT_VIEW` |
| Kiểm duyệt | `REPORT_VIEW`, `MODERATION_HISTORY_VIEW` |
| Gọi thoại & video | `CALL_MANAGE` |
| Quản lý tệp | `DOCUMENT_MANAGE` (đặt quota và xuất CSV cũng cần quyền này; ẩn/xóa tài liệu cần `CONTENT_MODERATE`; hạn chế tải lên cần `USER_RESTRICT`) |
| Nexora AI | `AI_MONITOR` |
| Vai trò & quyền | `ROLE_MANAGE`, `PERMISSION_MANAGE` |
| Trung tâm bảo mật | `SECURITY_VIEW`, `SECURITY_MANAGE` (gỡ chặn IP/tài khoản cần `SECURITY_MANAGE`) |
| Nhật ký kiểm toán | `AUDIT_LOG_VIEW` |
| Sao lưu & khôi phục | `BACKUP_MANAGE` (khôi phục thật còn cần nhập lại mật khẩu) |

Một số thao tác trên các trang mở cho người vận hành vẫn cần đăng nhập quản trị, ví dụ ngắt kết nối Client trong Giám sát mạng cần `SESSION_MANAGE`.

**Quyền đã khai báo nhưng chưa kiểm ở đâu (rà soát GĐ9).** Bốn quyền sau có trong `Permission.java` và bảng `permissions`
(V10), gán được cho vai trò, nhưng hiện **không** mở hay chặn chức năng nào. Gán hoặc bỏ chúng không thay đổi gì:

| Quyền | Lý do |
|---|---|
| `DASHBOARD_VIEW`, `NETWORK_MONITOR`, `SYSTEM_CONFIG` | Dashboard, Giám sát mạng và Cài đặt Server là trang của người vận hành (quyết định Q1 trong `UPGRADE_PLAN.md`): ai mở được GUI trên VPS đã có quyền sửa `server.properties` trực tiếp |
| `GROUP_MANAGE` | Chưa có màn hình quản trị nhóm chat/nhóm học tập; chủ nhóm tự quản lý nhóm trong Client |

Muốn các quyền này có hiệu lực (ví dụ bắt đăng nhập quản trị có `SYSTEM_CONFIG` mới được lưu cấu hình) là thay đổi thiết kế
Q1, cần chủ dự án quyết định.

Các quy tắc của phiên quản trị:
- Đăng nhập dùng chung bộ giới hạn với đăng nhập TCP: 5 lần sai cho mỗi cặp IP và tài khoản, 20 cho mỗi IP, 50 cho mỗi tài khoản, trong 15 phút; sau đó khóa 15 phút.
- Phiên quản trị tự đăng xuất sau 30 phút không thao tác.
- Trước mỗi thao tác, Server kiểm tra lại: tài khoản bị khóa hoặc mất quyền thì thao tác bị từ chối.
- Mọi thao tác quản trị đều ghi vào `audit_logs`, nguồn `server-gui`, gồm cả thành công, thất bại và bị từ chối.
- Mật khẩu không được ghi vào log.

## Thiết lập SUPER_ADMIN đầu tiên

V10 không cấp SUPER_ADMIN cho ai. Sau khi áp dụng V10, làm các bước sau **một lần**:

1. Mở GUI Server trên VPS và bấm **Đăng nhập quản trị**.
2. Chọn **Thiết lập SUPER_ADMIN đầu tiên…**, rồi nhập tài khoản và mật khẩu của tài khoản sẽ thành SUPER_ADMIN. Tài khoản phải đang hoạt động.
3. Xác nhận ở hộp thoại thứ hai. Server gán vai trò, đăng nhập luôn bằng tài khoản đó, rồi ghi:
   - `ROLE_BOOTSTRAP` vào `audit_logs`, kèm tên người vận hành hệ điều hành;
   - `SUPER_ADMIN_BOOTSTRAP` vào `security_events`.

Lựa chọn này chỉ hoạt động khi hệ thống **chưa có** SUPER_ADMIN đang hoạt động. Từ đó trở đi, việc gán vai trò làm ở trang **Vai trò & quyền** hoặc nút **Vai trò…** ở trang Người dùng.

## Nhật ký kiểm toán

- `audit_logs` chỉ cho phép thêm dòng: trigger trong database chặn UPDATE và DELETE.
- Mỗi dòng ghi:
  - người thao tác;
  - hành động;
  - đối tượng;
  - kết quả `SUCCESS`, `FAILED` hoặc `DENIED`;
  - nguồn (IP hoặc `server-gui`);
  - thời điểm.
- `security_events` ghi: đăng nhập sai (`LOGIN_FAILED`), bị khóa tạm vì sai nhiều lần (`LOGIN_RATE_LIMITED`), đăng ký dồn dập (`REGISTER_RATE_LIMITED`), thiếu quyền (`PERMISSION_DENIED`), đăng nhập quản trị bị từ chối, cấp vai trò quản trị, thiết lập SUPER_ADMIN.
  Từ Giai đoạn 6 có thêm: đăng nhập thành công (`LOGIN_SUCCEEDED`, mức INFO), tải tệp bị từ chối (`UPLOAD_REJECTED`) và kết nối File Server bất thường (`FILE_CONNECTION_REJECTED`, `FILE_CONNECTION_ABORTED`; mỗi phút ghi tối đa một dòng cho mỗi loại, IP và người dùng).
  Từ Giai đoạn 7 có thêm: vượt giới hạn kết nối TCP theo IP (`CONNECTION_LIMITED`, mức MEDIUM), sao lưu thất bại (`BACKUP_FAILED`), khôi phục thử thất bại (`BACKUP_VERIFY_FAILED`) và đã khôi phục dữ liệu (`BACKUP_RESTORED`), ba loại sau mức HIGH.
- `audit_logs` xem ở trang **Nhật ký kiểm toán**. `security_events` xem ở trang **Trung tâm bảo mật** (từ Giai đoạn 7), có tìm kiếm phía Server theo chữ, khoảng thời gian và mức độ INFO/LOW/MEDIUM/HIGH/CRITICAL. Chi tiết ở [SECURITY_AUDIT.md](SECURITY_AUDIT.md).
- Tab **Phân tích bảo mật** của Trung tâm bảo mật (quyền `SECURITY_VIEW`) phát hiện dấu hiệu bất thường bằng luật cố định và có thể nhờ Nexora viết báo cáo. Gợi ý kiểm duyệt của Nexora cần `REPORT_HANDLE` để yêu cầu, `REPORT_VIEW` để xem. AI không tự xử lý hay khóa ai. Xem [AI_ADMIN_GUIDE.md](AI_ADMIN_GUIDE.md).
- Thao tác Nexora được ghi `audit_logs`: `MODERATION_AI_ANALYZE`, `SECURITY_AI_REPORT`, `SECURITY_REPORT_EXPORT`.
- Từ Giai đoạn 7, `audit_logs` còn ghi:
  - `SECURITY_UNBLOCK`: gỡ chặn IP hoặc tài khoản ở Trung tâm bảo mật;
  - `BACKUP_CREATE`, `BACKUP_VERIFY`, `BACKUP_RESTORE_TEST`, `BACKUP_RESTORE`, `BACKUP_OFFSITE`, `BACKUP_RETENTION_DELETE`: thao tác sao lưu (việc theo lịch ghi người thực hiện là SYSTEM);
  - `MAINTENANCE_ENABLE`, `MAINTENANCE_DISABLE`: đổi chế độ bảo trì;
  - `ADMIN_REAUTH`: nhập lại mật khẩu trước thao tác nhạy cảm, cả thành công và bị từ chối.
  Xem [BACKUP_RESTORE.md](BACKUP_RESTORE.md).

## Chế độ tương thích

| Trường hợp | Cách chạy |
|---|---|
| Database chưa có V10 | Server phân quyền theo cột `users.role`: USER có nhóm Người dùng, ADMIN có thêm Kiểm duyệt và Quản trị. Không ghi `audit_logs`. Nhật ký hệ thống báo thiếu V10 khi khởi động. |
| Client cũ (giao thức v2) | Vẫn đăng nhập và dùng được. Không nhận `PERMISSIONS_CHANGED`; quyền mới áp dụng khi đăng nhập lại. Server vẫn kiểm tra mọi thao tác. |
| Client mới nối Server cũ | Client dùng vai trò cũ trong hồ sơ để ẩn hoặc hiện nút kiểm duyệt. |
