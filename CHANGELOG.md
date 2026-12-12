# Changelog

## 2026-12-12 — CI/CD Server cho VPS XFCE

- Thêm workflow build/test Common+Server khi đổi source/infra; push main mới deploy, PR chỉ kiểm thử. Runtime distribution gồm Server và dependencies, loại database.properties khỏi JAR.
- Triển khai qua SSH host key đã xác minh; release/symlink, flock, kiểm tra phiên XFCE trước stop, health theo PID/TCP PING/UDP listener/JDBC chỉ đọc, giữ yêu cầu AI HTTP nếu bản trước có; rollback code khi lỗi. Không tự chạy migration hay đụng config/uploads/volumes.
- Thêm `--auto-start` dùng luồng Khởi động hiện có và shutdown hook đóng dịch vụ khi systemd gửi SIGTERM. Không thay logic nghiệp vụ/AI.
- Hướng dẫn VPS một lần tại docs/CICD_SETUP.md. Cục bộ: 12 test deployment safety đạt, Bash syntax đạt; build/profile runtime thành công, 47 test Server đạt, 7 test MySQL/E2E bỏ qua. Chưa SSH, chạy workflow, deploy, commit hoặc push.

## 2026-12-12 — Hướng ảnh camera gửi đi

- Theo phản hồi bên nhận thấy chữ đảo trái/phải trong khi camera nhỏ đúng hướng: lật ngang bản sao frame gửi đi trong `CameraCapture.takeFrame`, khớp hướng preview đang lật trong `VideoCallFrame`. Không sửa frame gốc/preview, không thêm nút, không lật thêm ở bên nhận.
- Thêm 3 test cho hướng trái/phải, giữ nguyên trên/dưới, kích thước, không sửa nguồn và không có frame. Common+Client build/package thành công, **51 test Client đạt**, không lỗi/bỏ qua. Cập nhật class cho đường chạy IDE sau sao lưu. Cần mở lại Client và kiểm tra hai camera thật; không thay Server/DB/AI.

## 2026-12-12 — Sửa tài nguyên và cách chạy Client

- Bổ sung bản sửa đường IDE sau khi log gửi tin vẫn tái hiện: `MessageBubble.statusText` dùng so sánh enum trực tiếp, không sinh phụ thuộc `MessageBubble$1`; giữ nguyên các nhãn trạng thái và gửi lại tin lỗi.
- Cập nhật class MessageBubble cùng hai icon vào `client/target/classes` sau khi sao lưu `.integration-backups/message-send-ide-before.zip`; không clean output hay tự dừng Client/Server. Kiểm tra bằng Java 21 trên chính classpath output IDE đạt; smoke test bao gồm tải lịch sử, bấm Gửi/Enter và cập nhật mọi trạng thái. Các Client đã nạp class lỗi cần Stop/Run lại.

- Bổ sung `graduation-cap.svg` và `sun.svg` bị thiếu trong danh sách icon Client.
- Điều tra log `NoClassDefFoundError` cho `OnlineUserItem$1`, `AttachmentCard`, `MessageBubble$1`: Client đang chạy Java 21 từ `target/classes`, trong khi build IDE/Maven có thể thay thế output dưới tiến trình đang chạy. Không sửa bằng cách bắt/bỏ qua lỗi nạp class.
- Thêm profile Maven `isolated-build` xuất riêng từng module dưới `.verification-build`; `run-client.ps1` build và chạy JAR đã kiểm tra SHA-256 trong `.runtime/client/<hash>/`, giữ working directory gốc. Không sửa `target/classes` của Client đang mở; Client cũ cần khởi động lại.
- Kiểm tra: build/package Common+Client thành công, 48 test Client đạt; kiểm tra các Swing component từng lỗi và toàn bộ icon từ fat JAR bằng JVM Java 17 và Java 21 đều đạt. Không truy cập DB hay thay đổi AI trong lần sửa này.

## 2026-12-12 — M6: Tích hợp bàn giao trên máy chính

- Tích hợp 139 thay đổi đã đối chiếu từ `Đạt Lỏ/StudyConnect` (M3/M4/M5) trên baseline `66237a1`; giữ kiến trúc ba module, AI, cấu hình MySQL/secret và server-data. Sao lưu source, diff/inventory và bỏ qua thư mục bàn giao/backup trong Git.
- Sao lưu MySQL rồi áp dụng V5 sau xác nhận của chủ dự án; kiểm tra ba bảng, sáu FK và các truy vấn mới trên MySQL 8.4.11 thật.
- Build/package Client/Common/Server với webcam dependency thật; 96 test ban đầu đạt. Bộ mở rộng đạt 100 test trước bản sửa upload: workflow hai TCP peer/MySQL, truyền file/avatar, phân quyền/kiểm duyệt, signaling/lịch sử cuộc gọi và chín menu Swing.
- Sửa xóa nhầm file bài viết/avatar khi metadata đã commit nhưng phản hồi upload bị lỗi; bổ sung regression MySQL thật. Giữ nguyên nhánh upload AI.
- Kiểm tra cuối: `mvn -o clean package` với ba cờ MySQL/E2E/GUI đạt **101 test (47 Client + 54 Server), không lỗi/bỏ qua**. So hash xác nhận 42 bản ghi cũ còn nguyên; giữ lại và khóa bảy tài khoản QA.
- Chưa nghiệm thu tương tác đầy đủ hai GUI, LAN/camera/micro hoặc AI end-to-end; xem tiến độ và HANDOVER. Không commit/push.

## 2026-12-11 — M5: Client (Phase C)

- Kết nối: `ConnectionMonitor` gửi PING 20 giây/lần, tự kết nối lại (1–30 giây) và khôi phục phiên bằng `RESUME_SESSION`; tiêu đề cửa sổ báo mất kết nối; sau khi kết nối lại tải lại bảng tin, người dùng online, thông báo, hồ sơ, hội thoại và tin nhắn. `SESSION_REVOKED`/hết phiên đưa người dùng về đăng nhập kèm lý do. Đăng xuất gửi `LOGOUT`, dừng theo dõi, đóng cuộc gọi. Client vẫn mở màn hình đăng nhập khi Server chưa chạy; nhận `[host] [cổng TCP] [cổng File]`.
- Tin nhắn: bấm tin gửi lỗi để gửi lại với cùng `clientMessageId` (Server chống trùng); bỏ các nút không có chức năng (tìm kiếm, tệp, ghi âm, nhãn dán, thông tin/xóa/chặn); thêm bảng emoji; nút lịch sử cuộc gọi; icon SVG cho gọi thoại/video.
- Hồ sơ/xã hội: xem hồ sơ thật, sửa tên/email, đổi mật khẩu, đổi ảnh đại diện (có tiến độ); theo dõi/bỏ theo dõi, danh sách người theo dõi/đang theo dõi, tìm người dùng; chuông thông báo có số chưa đọc, đánh dấu đã đọc, nhận thông báo trực tiếp.
- Bài viết: tác giả sửa/xóa, quản trị viên xóa; xóa bình luận; bài viết bị sửa/ẩn/xóa cập nhật ngay trên bảng tin và hồ sơ; tiến độ upload/download và thông báo lỗi rõ ràng. Bỏ dữ liệu giả (lịch học, bình chọn, kỹ năng, thống kê, nút chia sẻ, chuông giả).
- Gọi video: camera thật qua `webcam-capture`, khung JPEG ≤ 320x240, ≤ 15 fps, phân mảnh ≤ 1200 byte; thiếu camera/micro vẫn gọi được; cổng UDP lấy từ `CallDTO`; lịch sử cuộc gọi.
- Server: trường data của frame TCP hỗ trợ trên 64 KB (dữ liệu ngắn giữ nguyên định dạng `writeUTF`, mã hóa trước khi ghi nên không còn frame ghi dở); không gửi email của người khác; watchdog media tính riêng từng bên; hủy cuộc gọi nếu lỗi DB khi bắt đầu; dừng an toàn khi bấm Dừng/đóng cửa sổ lúc đang khởi động; nhật ký giữ đúng tiếng Việt; Dashboard hiển thị địa chỉ bind/IP LAN thật.
- Kiểm thử: Server 49 test (3 bỏ qua cần MySQL), Client 47 test, đều 0 lỗi. Gọi video bằng camera/micro thật: NOT RUN - HARDWARE REQUIRED.

## 2026-12-11 — M4: 9 menu quản trị Server (Phase B)

- Sidebar Server có đúng 9 menu: Tổng quan hệ thống, Giám sát mạng (TCP/UDP), Quản lý người dùng (Tài khoản/Theo dõi), Quản lý nội dung (Bài viết/Bình luận/Lượt thích), Quản lý giao tiếp (Tin nhắn/Gọi thoại/Gọi video), Quản lý tệp (Danh sách tệp/Phiên truyền tải), Quản lý Nexora AI (Tổng quan/Yêu cầu AI/Tài liệu/Dịch vụ/Nhật ký AI — chỉ đọc), Nhật ký hệ thống, Cài đặt Server.
- `ServerController` viết lại: khởi động/dừng TCP, File, UDP thoại/video, AI HTTP theo `ServerConfig` ngoài EDT; mọi truy vấn DB chạy trong `SwingWorker`; số liệu không đọc được hiển thị `--`/thông báo lỗi thay vì số 0 giả.
- Kiểm duyệt nội dung (ẩn/khôi phục/xóa mềm) đồng bộ ngay tới Client qua `RequestRouter` và gửi thông báo cho tác giả; khóa tài khoản gửi `SESSION_REVOKED` rồi ngắt kết nối; đổi vai trò USER/ADMIN; kết thúc cuộc gọi đang diễn ra.
- Cài đặt Server lưu `server-data/config/server.properties`; không hiển thị mật khẩu DB đã lưu, hỗ trợ biến môi trường `STUDYCONNECT_DB_PASSWORD`, kiểm tra kết nối DB trước khi lưu.
- Nhật ký: lọc nhóm/mức/thời gian, tìm kiếm, xuất file các dòng đang lọc, xóa bộ nhớ, giới hạn dòng và file xoay vòng.
- Thành phần dùng chung `DataTablePanel`, `WrapLayout` (thanh lọc tự xuống dòng khi thu nhỏ), `InfoCardPanel`; xóa `PostManagementPanel`.
- Thêm test `DataTablePanelTest`. `mvn test` (common, server): 44 test, 0 lỗi, 3 bỏ qua (cần MySQL).

## 2026-12-11 — M3: Backend Server (Phase A)

- `ServerConfig` (file cấu hình, kiểm tra hợp lệ), `ServerLog` (bộ nhớ giới hạn, file xoay vòng, bắt System.out/err), `DatabaseConnection` theo cấu hình với connect/socket timeout.
- Migration `V5__follows_notifications_calls.sql` (user_follows, notifications, call_history) và cập nhật `database.sql`; không sửa migration cũ, không đụng schema AI.
- API mới: hồ sơ, đổi mật khẩu, tìm người dùng, theo dõi, bài viết theo tác giả, sửa/xóa mềm bài viết, xóa bình luận, thông báo, lịch sử cuộc gọi, RESUME_SESSION; sự kiện POST_UPDATED, POST_REMOVED, COMMENT_REMOVED, NOTIFICATION_CREATED, FOLLOW_UPDATED, SESSION_REVOKED.
- `UDPServer` dùng chung, `VideoRelayServer` thật (phân mảnh ≤1200 byte, ≤256 mảnh/khung, chỉ nhận từ IP của người trong cuộc gọi); `CallService` có timeout đổ chuông, watchdog media 30 giây, lưu lịch sử.
- File Server theo cấu hình, theo dõi phiên truyền tải, upload/tải ảnh đại diện; không bao giờ tự xóa tệp người dùng.
- Sửa lỗi: dùng lại `clientMessageId` của tin nhắn người khác; thông báo trùng chưa đọc.
- `handleAiRagQuery`, `NexoraRagService`, AI handler/API giữ nguyên byte-by-byte.
- Thêm test ServerConfig, ServerLog, RequestStatistics, VideoRelayServer, CallService, FileTransferTracking.

## 2026-12-10 — M2: Phiên đăng nhập và kiểm tra MySQL

- Xác nhận MySQL 8.4.11 hoạt động sau khi chủ dự án bật Docker; 3 test schema/index/UserDAO chỉ đọc đạt.
- Phiên có hạn tuyệt đối 12 giờ mặc định, có tùy chỉnh VM option; hỗ trợ thu hồi theo user và dọn/đóng socket hết phiên.
- Kiểm tra tài khoản ACTIVE phía Server, chặn token bị thu hồi trong lúc chờ DB và dọn token mới nếu đăng nhập bị khóa/lỗi DB.
- Khóa tài khoản thu hồi mọi token, disconnect TCP và ghi log quản trị; mở khóa yêu cầu đăng nhập lại.
- Đồng bộ membership socket/token, online theo kết nối hợp lệ, lọc event theo phiên và đóng socket dùng chung token sau logout.
- Kết thúc call/audio relay khi người dùng mất kết nối cuối cùng; kiểm tra ACTIVE cho upload/download bài viết.
- Hoàn thiện validation độ dài đăng ký; giữ PBKDF2 và giao thức frame cũ.
- Build/package thành công, 31 test đạt khi bật MySQL. Không thay dữ liệu/schema hoặc xử lý AI riêng; GUI và nghiệp vụ ghi MySQL chưa được nghiệm thu.

## 2026-12-10 — M1: Giám sát mạng và vòng đời socket Server

- Thêm trang giám sát TCP/UDP theo ServerTheme, dữ liệu thật mỗi giây và ngắt kết nối quản trị theo connection ID.
- Đếm request/response, byte TCP và packet/byte/lỗi UDP bằng LongAdder.
- Giới hạn TCP worker 128 và File worker 16, không xếp hàng socket vô hạn.
- File stop đóng các socket đang truyền; áp dụng read timeout 30 giây.
- Chặn chạy lại đối tượng đã dừng; trì hoãn bind UDP tới start; giải phóng TCP khi UDP bind thất bại.
- Giữ peer khi đăng ký relay call lặp.
- Bắt lỗi cấu hình thiếu AI internal secret trong controller khởi động; không thay đổi API hoặc xử lý AI.
- Thêm 9 kiểm thử socket thật với JUnit test scope; build/package thành công.
- Ghi audit ban đầu, phần chưa hoàn thiện và hướng dẫn chạy trong README/IMPLEMENTATION_PROGRESS.

Tại thời điểm M1, MySQL localhost:3308 chưa kết nối được; vấn đề môi trường đã được giải quyết ở M2. Chưa hoàn tất toàn bộ yêu cầu nâng cấp hoặc QA GUI/LAN/media. Không thay đổi database hoặc logic Nexora AI.
