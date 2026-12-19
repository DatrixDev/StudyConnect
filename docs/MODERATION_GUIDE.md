# Báo cáo vi phạm và kiểm duyệt

Áp dụng từ Giai đoạn 2 của đợt nâng cấp. Cần migration **V10 và V11**, xem [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md). Phân quyền xem [RBAC_GUIDE.md](RBAC_GUIDE.md).

## Người dùng báo cáo

Client giao thức v3 có nút **Báo cáo** ở:

| Nơi | Đối tượng |
|---|---|
| Menu "…" của bài viết (bài của người khác) | Bài viết |
| Dòng "Trả lời · Báo cáo" dưới bình luận | Bình luận |
| Thư viện tài liệu, khung chi tiết | Tài liệu |
| Hồ sơ người khác | Tài khoản |

Quy tắc:
- Lý do: Spam, Nội dung không phù hợp, Quấy rối, Lừa đảo, Vi phạm bản quyền, Mã độc, Thông tin sai lệch, Khác. Chọn "Khác" thì phải mô tả. Mô tả tối đa 1000 ký tự.
- Không báo cáo được nội dung hoặc tài khoản của chính mình, hoặc nội dung mình không xem được (đã ẩn, nhóm riêng tư mình không thuộc).
- Mỗi người chỉ có **một báo cáo đang mở** cho cùng một đối tượng. Báo cáo cũ đã đóng thì được báo cáo lại.
- Giới hạn: 10 báo cáo mỗi giờ, 30 báo cáo mỗi ngày cho mỗi người.
- Người bị báo cáo không biết ai đã báo cáo. Người báo cáo nhận thông báo khi báo cáo được xử lý hoặc bị bỏ qua.
- Cần quyền `CONTENT_REPORT` (mặc định mọi thành viên có).

## Moderator Center (Client)

Mục **Kiểm duyệt** ở thanh bên trái chỉ hiện với người có `REPORT_VIEW` hoặc `CONTENT_MODERATE`, và tự ẩn/hiện khi quyền thay đổi. Huy hiệu trên menu là số báo cáo đang mở, cập nhật theo sự kiện `MODERATION_QUEUE_CHANGED`.

| Tab | Nội dung | Quyền |
|---|---|---|
| Hàng chờ báo cáo | Lọc theo trạng thái/loại, tìm kiếm, phân trang 30 dòng; khung chi tiết có trích nội dung | `REPORT_VIEW` |
| Hạn chế quyền | Hạn chế đang hiệu lực hoặc tất cả; gỡ hạn chế | xem: `MODERATION_HISTORY_VIEW`; gỡ: `USER_RESTRICT` |
| Lịch sử kiểm duyệt | Mọi thao tác kiểm duyệt, mới nhất trước | `MODERATION_HISTORY_VIEW` |

Thao tác với một báo cáo:

| Nút | Ý nghĩa | Quyền |
|---|---|---|
| Nhận xử lý / Trả về hàng chờ | Đánh dấu ai đang xem báo cáo, tránh hai người cùng xử lý | `REPORT_HANDLE` |
| Ẩn nội dung & đóng / Xóa nội dung & đóng | Đổi trạng thái nội dung (xóa mềm, khôi phục được) và đóng **mọi** báo cáo đang mở về nội dung đó; tác giả nhận thông báo kèm lý do | `REPORT_HANDLE` + `CONTENT_MODERATE` |
| Đã xử lý / Bỏ qua | Đóng báo cáo, không đổi nội dung | `REPORT_HANDLE` |
| Mở lại | Mở lại báo cáo đã đóng | `REPORT_HANDLE` |
| Cảnh báo chủ sở hữu | Gửi thông báo cảnh báo (bắt buộc ghi nội dung) | `USER_WARN` |
| Hạn chế quyền | Xem phần dưới | `USER_RESTRICT` |

Không xử lý được báo cáo về nội dung/tài khoản của chính mình. Không cảnh báo hoặc hạn chế được tài khoản có vai trò ngang hoặc cao hơn mình (trừ SUPER_ADMIN).

## Hạn chế quyền có thời hạn

- Chỉ hạn chế được quyền nhóm **Người dùng** (đăng bài, bình luận, nhắn tin, gọi, nhóm học tập, tài liệu, Nexora AI...). Không dùng hạn chế để tước quyền kiểm duyệt/quản trị; việc đó làm bằng vai trò.
- Thời hạn: 1 giờ, 6 giờ, 1 ngày, 3 ngày, 7 ngày, 30 ngày, tối đa 365 ngày. **Vô thời hạn** cần thêm `USER_LOCK`.
- Bắt buộc ghi lý do. Người bị hạn chế nhận thông báo, Client hiện băng đỏ dưới thanh trên cùng: quyền nào, đến khi nào, còn bao lâu, lý do.
- Server kiểm tra hạn chế **ngay lúc thực hiện thao tác**, so với giờ của Server. Hết hạn là có quyền lại ngay. Tác vụ nền `moderation-expiry` (mỗi 60 giây) chỉ đánh dấu EXPIRED, ghi lịch sử và báo cho người dùng.
- Khi bị từ chối do hạn chế, Server trả FORBIDDEN kèm câu giải thích. Lần từ chối này **không** ghi `security_events` (không phải dấu hiệu tấn công).
- Gán hoặc gỡ hạn chế gửi `PERMISSIONS_CHANGED` tới Client đang mở.

## GUI Server — trang "Kiểm duyệt"

Cần đăng nhập quản trị với `REPORT_VIEW` hoặc `MODERATION_HISTORY_VIEW`. Trang có 3 tab giống Client (Báo cáo vi phạm, Hạn chế quyền, Lịch sử kiểm duyệt) và dòng tóm tắt số báo cáo đang mở, số người đang bị hạn chế.

- Tab "Báo cáo tài liệu" cũ trong "Quản lý nội dung" đã chuyển vào đây.
- Các nút Ẩn/Khôi phục/Xóa trên trang "Quản lý nội dung" giờ hỏi lý do, đi qua cùng dịch vụ kiểm duyệt: đóng báo cáo liên quan, ghi lịch sử và `audit_logs`.
- Khi Server đang dừng, thao tác vẫn được ghi vào database và thông báo được lưu; người dùng thấy khi đăng nhập lại. Sự kiện thời gian thực chỉ gửi khi Server đang chạy.

## Ghi nhận

| Ở đâu | Ghi gì |
|---|---|
| `content_reports` | Báo cáo, người nhận xử lý, người đóng, ghi chú |
| `moderation_actions` | Mọi thao tác kiểm duyệt (trừ nhận/trả báo cáo không ghi `audit_logs`) |
| `user_restrictions` | Hạn chế, người tạo, người gỡ, lý do gỡ |
| `audit_logs` | Đóng/mở lại báo cáo, ẩn/xóa/khôi phục nội dung, cảnh báo, hạn chế, gỡ hạn chế |

## Chế độ tương thích (chưa có V11)

- Báo cáo tài liệu vẫn hoạt động, ghi vào `document_reports` như trước; Moderator Center và trang Kiểm duyệt hiện các báo cáo này.
- Báo cáo bài viết/bình luận/tài khoản, cảnh báo và hạn chế quyền báo lỗi "Database chưa áp dụng migration V11".
- Không có hạn chế nào được áp dụng.
- Client nối Server cũ (giao thức v2) không thấy nút Báo cáo mới và không thấy Moderator Center; nút báo cáo tài liệu cũ vẫn dùng được.
