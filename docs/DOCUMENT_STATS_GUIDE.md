# Thống kê tài liệu, quota và bảng xếp hạng

Giai đoạn 3. Cần migration **V12** (`V12__document_stats.sql`) để có đầy đủ chức năng; xem `docs/DATABASE_MIGRATION.md`. Khi database chưa có V12, Server vẫn chạy ở chế độ tương thích (mục cuối).

## Cách đếm

| Sự kiện | Khi nào ghi | Khi nào được tính |
|---|---|---|
| Lượt tải | Tải xong tệp qua File Server (cổng tệp) | Người tải **không phải** người tải lên, chưa được tính cho tài liệu này trong 24 giờ, và chưa quá 300 lượt được tính trong 24 giờ |
| Lượt xem | Mở chi tiết tài liệu (`DOCUMENT_GET`) hoặc xem trước | Cùng điều kiện như trên |

- Mọi lượt tải đều được lưu vào `document_downloads`, kể cả lượt không được tính, để quản trị viên tra cứu. Lượt xem chỉ lưu khi được tính.
- Chỉ tài liệu đang **Hiển thị** mới được đếm. Tài liệu bị ẩn hoặc đã xóa không tăng lượt.
- `documents.download_count` giữ nguyên số cũ trước V12. Từ V12, cột này chỉ tăng khi lượt tải được tính. `documents.view_count` bắt đầu từ 0.
- Kiểm tra "đã tính trong 24 giờ" và cập nhật bộ đếm chạy trong một giao dịch có khóa dòng tài liệu. Hai lần tải cùng lúc của một người chỉ được tính một lần.
- Lỗi khi ghi thống kê chỉ được ghi vào log Server. Lượt tải hoặc xem của người dùng vẫn thành công.

## Client — trang "Tài liệu học tập"

Ba tab **Đóng góp của tôi** và **Bảng xếp hạng** chỉ hiện khi Server quảng bá `FEATURE_DOCUMENT_STATS`. Với Server cũ, trang chỉ có thư viện như trước.

- **Thư viện**: như trước. Chi tiết tài liệu hiện thêm số lượt xem khi Server có số liệu.
- **Đóng góp của tôi** (số liệu do Server tính):
  - Thẻ: tài liệu đang chia sẻ (kèm số bị ẩn/đã xóa), lượt tải, lượt xem (tổng và 30 ngày).
  - Dung lượng đã dùng so với quota, số lần tải lên trong 24 giờ so với giới hạn, cỡ tệp tối đa.
  - Biểu đồ 12 tháng: số tài liệu tải lên, lượt tải, lượt xem.
  - "Tài liệu được tải nhiều nhất" (5 tài liệu) và "Lịch sử đóng góp" (20 tài liệu gần nhất chưa xóa).
- **Bảng xếp hạng**: chọn Tuần (7 ngày qua), Tháng (30 ngày qua) hoặc Toàn thời gian. Có 3 bảng, mỗi bảng tối đa 10 dòng; bằng điểm thì cùng hạng. Dòng của chính người dùng được tô nền và ghi "(Bạn)".
  - **Chia sẻ nhiều tài liệu nhất**: số tài liệu khác nội dung (đếm theo SHA-256) tải lên trong kỳ.
  - **Tài liệu được tải nhiều nhất**: trong kỳ là số người khác nhau đã tải; toàn thời gian là `download_count`.
  - **Người chia sẻ được tải nhiều nhất**: trong kỳ là số cặp (tài liệu, người tải) khác nhau; toàn thời gian là tổng `download_count`.
  - Chỉ tính tài liệu **công khai, đang hiển thị**, của tài khoản **đang hoạt động**. Tài liệu trong nhóm học tập không xuất hiện, để không lộ tên tài liệu riêng của nhóm.
  - Bảng chỉ hiện họ tên (hoặc tên đăng nhập), không có email.
  - Server giữ kết quả 60 giây. Khi quản trị viên ẩn hoặc xóa tài liệu, bảng được tính lại ngay.

Ai đăng nhập cũng xem được hai tab này (quyền `AUTHENTICATED`). Mỗi người chỉ xem được thống kê của chính mình.

## Quota và giới hạn tải lên

Trước khi nhận tệp, Server kiểm tra theo thứ tự:
1. Số tài liệu đã tải lên trong 24 giờ, tính cả tài liệu đã xóa, để xóa rồi tải lại không vượt được giới hạn.
2. Dung lượng đang dùng (tài liệu chưa xóa) cộng tệp mới không vượt quota.
3. Ổ chứa thư viện còn trống ít nhất `storage.library.min.free.mb` sau khi nhận tệp.

Vi phạm điều nào thì Server từ chối và báo lỗi tiếng Việt rõ ràng.

| Khóa `server.properties` | Mặc định | Giới hạn | Ý nghĩa |
|---|---|---|---|
| `storage.library.quota.mb` | 1024 | 10–102400 | Quota dung lượng mặc định mỗi người |
| `storage.library.daily.uploads` | 30 | 1–1000 | Số tài liệu tải lên tối đa trong 24 giờ |
| `storage.library.min.free.mb` | 1024 | 0–1048576 | Dung lượng trống tối thiểu phải còn lại trên ổ thư viện |

Ba khóa có ô trong **Cài đặt Server → Lưu trữ tệp**. Quota riêng của từng người lưu trong `document_quotas` (cần V12) và ghi đè mặc định. Để trống ô nào thì mục đó dùng mặc định.

Để chặn hẳn một người tải lên, dùng **Hạn chế tải lên**. Chức năng này tạo hạn chế quyền `DOCUMENT_UPLOAD` có thời hạn (Giai đoạn 2, `docs/MODERATION_GUIDE.md`).

## Tài liệu trùng lặp

- Cùng một người tải lại tệp có cùng SHA-256 với một tài liệu **chưa xóa** của mình: Server từ chối và gợi ý sửa tài liệu cũ. Client gửi lại cùng yêu cầu (mất mạng giữa chừng) vẫn nhận lại tài liệu cũ như trước, không bị coi là trùng.
- Người khác tải lên cùng tệp: được phép. Quản trị viên thấy các bản này trong tab **Tài liệu trùng lặp**.
- SHA-256 chỉ dùng để phát hiện trùng. Quyền đọc tài liệu vẫn kiểm tra như cũ.

## GUI Server — trang "Quản lý tệp"

Trang cần quyền `DOCUMENT_MANAGE`. Các tab mới:

| Tab | Nội dung | Thao tác |
|---|---|---|
| Thư viện tài liệu | Lọc, sắp xếp và **phân trang ở database** (50/100/200 dòng). Tìm theo tiêu đề, tên tệp, môn, người tải lên hoặc đầu chuỗi SHA-256. Lọc trạng thái, loại tệp, phạm vi, chỉ tài liệu trùng, chỉ tài liệu bị báo cáo, theo người tải lên. Cột "Trên đĩa" báo tệp bị thiếu | Chi tiết (SHA-256, số người đã tải/xem, lần tải gần nhất, các bản trùng); Ẩn / Hiện lại / Xóa mềm (cần `CONTENT_MODERATE`, hỏi lý do, đóng báo cáo, ghi lịch sử kiểm duyệt); Hạn chế tải lên (cần `USER_RESTRICT`); Xuất CSV toàn bộ kết quả lọc (tối đa 50.000 dòng) |
| Thống kê tài liệu | Tổng tài liệu, dung lượng đang lưu, ổ còn trống (đỏ khi dưới 10%), lượt tải/xem, báo cáo mở, nhóm trùng. Biểu đồ 14 ngày / 12 tuần / 12 tháng. Người tải lên và tài liệu nhiều lượt tải nhất | Làm mới; Xuất CSV biểu đồ |
| Dung lượng & quota | Mỗi người đã tải lên: số tài liệu hiển thị, ẩn/xóa, dung lượng so với quota, tải lên 24 giờ so với giới hạn, lượt tải/xem, hạn chế tải lên. Lọc người có quota riêng, người đang bị hạn chế, người đã dùng từ 80% quota | Xem tài liệu (mở tab Thư viện đã lọc theo người); Đặt quota; Về mặc định; Hạn chế tải lên; Xuất CSV |
| Tài liệu trùng lặp | Nhóm tài liệu chưa xóa có cùng SHA-256: số bản, số người, tổng dung lượng, tiêu đề | Xem các bản (mở tab Thư viện lọc theo SHA-256); Xuất CSV |

Mọi thao tác GUI đều kiểm quyền lại qua phiên quản trị và được ghi vào `audit_logs`:
- `DOCUMENT_QUOTA_SET` và `DOCUMENT_QUOTA_RESET` (đối tượng `USER`);
- `DOCUMENT_EXPORT_CSV` (ghi số dòng và tên tệp);
- ẩn/xóa tài liệu và hạn chế quyền: như Giai đoạn 2.

CSV được ghi bằng UTF-8 có BOM (Excel đọc đúng tiếng Việt), dòng kết thúc bằng CRLF. Ô bắt đầu bằng `=`, `+`, `-`, `@` được thêm dấu `'` để Excel không chạy như công thức. Tệp được ghi ra tệp tạm rồi mới đổi tên, nên lỗi giữa chừng không làm hỏng tệp cũ.

Khi Server đang chạy, GUI dùng chung dịch vụ thống kê với Server, nên việc tính lại bảng xếp hạng có hiệu lực ngay. Khi Server dừng, GUI vẫn đọc được database.

## Giao thức

Giao thức vẫn ở v3. Server quảng bá `FEATURE_DOCUMENT_STATS` khi đã bật dịch vụ thống kê.

| Action | Dữ liệu gửi | Trả về |
|---|---|---|
| `DOCUMENT_MY_STATS` | — | `ContributionStatsDTO` |
| `DOCUMENT_LEADERBOARD` | `DocumentCommandDTO` với `scope` = `WEEK` / `MONTH` / `ALL` (trống = `WEEK`) | `LeaderboardDTO`; kỳ không hợp lệ → `BAD_REQUEST` |

Client chưa bắt tay giao thức mới gọi hai action này sẽ nhận `BAD_REQUEST`. Nếu Server chưa bật thống kê, Server trả `CONFLICT` kèm thông báo.

## Chế độ tương thích (database chưa có V12)

- Lượt tải vẫn tăng `download_count` như trước, vẫn bỏ qua người tải lên, nhưng chưa chống tải lặp trong 24 giờ.
- Chưa có lượt xem. Client hiện "--" và chú thích, không hiện số 0 giả.
- Bảng "Tài liệu được tải nhiều nhất" và "Người chia sẻ được tải nhiều nhất" theo tuần/tháng trống, kèm chú thích; mục Toàn thời gian vẫn có.
- Quota mặc định và giới hạn mỗi ngày vẫn áp dụng. Đặt quota riêng báo lỗi "Database chưa áp dụng migration V12".
- Server kiểm tra lại database mỗi 60 giây, nên áp dụng V12 xong thì chức năng tự bật, không cần khởi động lại Server.
