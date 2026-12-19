# Changelog

## 2026-12-20 — Đợt nâng cấp toàn diện GĐ1–GĐ9 (chưa push, chưa triển khai)

Mỗi giai đoạn là commit cục bộ trên nhánh riêng; chi tiết và kết quả test ở `IMPLEMENTATION_PROGRESS.md`. Migration
V10–V15 chỉ chạy trên MySQL thử nghiệm cục bộ, **chưa áp dụng lên database thật**.

- **GĐ1 — RBAC, audit, bảo mật đăng nhập**:
  - 4 vai trò hệ thống, quyền chi tiết kiểm ở Server; SUPER_ADMIN đầu tiên chỉ tạo từ GUI Server.
  - Nhật ký kiểm toán không sửa/xóa được; khóa đăng nhập theo tài khoản/IP.
  - Sửa luồng AI ưu tiên cao (V10).
- **GĐ2 — Kiểm duyệt**: báo cáo vi phạm, Moderator Center ở Client (hiện theo quyền), xử lý/ẩn/xóa mềm, hạn chế quyền
  có thời hạn (V11).
- **GĐ3 — Tài liệu**: đếm lượt tải/xem chống gian lận, quota, chống trùng SHA-256, bảng xếp hạng tuần/tháng/toàn thời
  gian, thống kê ở Client và GUI Server (V12).
- **GĐ4 — Nexora AI**:
  - Hội thoại lưu ở Server, hàng đợi AI có ngắt mạch, RAG lọc theo quyền.
  - Extractor + OCR theo trang, workflow n8n v3 (V13).
- **GĐ5 — Học tập với AI**: tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý tài liệu, thống kê học tập (V14).
- **GĐ6 — AI hỗ trợ quản trị**:
  - Nexora gợi ý kiểm duyệt (người quyết định), phân tích bảo mật theo luật + báo cáo AI, dashboard AI.
  - Đủ 8 workflow n8n (V15).
- **GĐ7 — Sao lưu và bảo mật**:
  - Sao lưu/khôi phục có kiểm chứng, chế độ bảo trì.
  - TLS tùy chọn cho TCP/File, mã hóa media UDP (giao thức v4), giới hạn kết nối theo IP, kiểm nội dung tệp.
  - Trung tâm bảo mật, compose AI stack, `docs/SECURITY_AUDIT.md`.
- **GĐ8 — Giao diện**:
  - Design token chung Client/Server, chế độ Sáng/Tối đổi ngay.
  - Trạng thái tải/trống/lỗi thống nhất; bảng quản trị có phân trang, menu chuột phải, "Thử lại".
  - Mục Nexora AI gộp Trò chuyện + Học tập.
  - Test chụp màn hình ở 2 kích thước × 2 tỉ lệ phóng.
- **GĐ9 — Hồi quy và bàn giao**:
  - Hồi quy toàn bộ trên MySQL thử nghiệm: lần đầu chạy được cả 9 test E2E và test chỉ đọc DB (trước đây luôn bỏ qua).
  - Thêm test chứng minh database chặn sửa/xóa nhật ký kiểm toán.
  - Sửa lỗi phát hiện khi đối chiếu tài liệu với mã:
    - Health check triển khai thử lại qua TLS khi `server.tls.mode=required` (trước đây mọi lần deploy sẽ rollback).
    - Server không gửi tài liệu định dạng extractor không đọc (GIF) sang máy AI.
    - Extractor cảnh báo khi trang quét trong PDF bị bỏ qua vì máy chưa cài OCR.
    - `.gitignore` chặn thư mục sao lưu và keystore TLS.
    - Client Nexora không còn kẹt "đang chờ" khi phản hồi đến sau sự kiện kết thúc của cùng job (n8n bị ngắt mạch).
  - Tài liệu theo §46: `docs/ARCHITECTURE.md`, `DEPLOYMENT_GUIDE.md`, `SECURITY_GUIDE.md`, `N8N_WORKFLOWS.md`,
    `OCR_GUIDE.md`, `TESTING_GUIDE.md`, README mới, phần bàn giao trong `HANDOVER.md`.

## 2026-12-14 — Bố cục tiêu đề Tin nhắn

- Đưa tiêu đề lên một hàng riêng; Tạo nhóm và Lịch sử cuộc gọi nằm hàng dưới, chia đều chiều rộng. Giữ nguyên xử lý nút và nghiệp vụ.
- Build/package Common+Client thành công, 77 test đạt. Render cột hội thoại rộng 340px ở mức scale 100% và 150% xác nhận tiêu đề/nút không chồng nhau; không thay output IDE đang chạy.

## 2026-12-14 — Tích hợp G1–G4 vào dự án chính

- Hợp nhất 118 thay đổi từ `Đạt Lỏ/StudyConnect`, nền bàn giao `07d66ae`, vào mã chính `b5a7827`; 9 file xung đột được xử lý sau khi đối chiếu từng đoạn. Thêm chat nhóm, gọi nhóm, nhóm học tập, thư viện tài liệu và kiểm thử tương ứng.
- Giữ nguyên CI/CD, profile `deploy-dist`, `--auto-start`/shutdown hook, địa chỉ VPS, cấu hình DB, camera và mã AI. README chính được giữ trống theo thay đổi có sẵn; hướng dẫn mới nằm ở `docs/GROUP_FEATURES_GUIDE.md`.
- Build/package cả ba module thành công: Client 77 đạt; Server 108 test, 99 đạt, 9 bỏ qua vì cần MySQL/E2E; không lỗi. Profile đóng gói deploy và tạo bundle Server/Common cũng thành công, chưa deploy.
- V6–V9 chỉ tích hợp file SQL, chưa áp dụng. Chưa nghiệm thu DB thật, ba GUI Client, thiết bị/LAN/VPS. Chưa commit/push; thư mục bàn giao giữ nguyên và không đưa vào Git.

## 2026-12-12 — CI/CD Server cho VPS XFCE

- Thêm workflow build/test Common+Server khi đổi source/infra; push main mới deploy, PR chỉ kiểm thử. Runtime distribution gồm Server và dependencies, loại database.properties khỏi JAR.
- Triển khai qua SSH host key đã xác minh; release/symlink, flock, kiểm tra phiên XFCE trước stop, health theo PID/TCP PING/UDP listener/JDBC chỉ đọc, giữ yêu cầu AI HTTP nếu bản trước có; rollback code khi lỗi. Không tự chạy migration hay đụng config/uploads/volumes.
- Thêm `--auto-start` dùng luồng Khởi động hiện có và shutdown hook đóng dịch vụ khi systemd gửi SIGTERM. Không thay logic nghiệp vụ/AI.
- Hướng dẫn VPS một lần tại docs/CICD_SETUP.md. Cục bộ: 12 test deployment safety đạt, Bash syntax đạt; build/profile runtime thành công, 47 test Server đạt, 7 test MySQL/E2E bỏ qua. Chưa SSH, chạy workflow, deploy, commit hoặc push.

## 2026-12-13 — G5: Hồi quy và bàn giao G1–G4

- Hồi quy cuối: `mvn -B -Pisolated-build clean package "-Dstudyconnect.test.gui=true"` → **BUILD SUCCESS**. Client **77 test**, 0 lỗi/bỏ qua. Server **108 test**: 99 đạt, **9 bỏ qua vì cần MySQL/E2E** (DatabaseReadOnly 3, MilestoneReadOnly 2, GroupFeaturesReadOnly 2, CommittedUpload 1, MySqlWorkflow 1). `ServerMenuSmokeTest` chạy thật (2/2). Fat JAR Client chứa 101 class `webcam-capture` thật. Log `.integration-backups/g-logs/g5-regression.log`.
- Trang **Cài đặt Server** thêm ba ô: số người tối đa mỗi cuộc gọi nhóm, thư mục và dung lượng tối đa của thư viện tài liệu. Ô cũ đổi nhãn thành "Tệp đính kèm bài viết tối đa (MB)" cho rõ.
- README/HANDOVER/IMPLEMENTATION_PROGRESS: migration V6–V9 chờ xác nhận, giới hạn gọi nhóm, định dạng tài liệu, lệnh đã chạy và phần chưa chạy, checklist nghiệm thu, hướng dẫn cập nhật VPS không mất DB/server-data/cấu hình AI. Không commit/push.

## 2026-12-13 — G4: Thư viện tài liệu và tích hợp quản trị

- Client: mục **Tài liệu** và tab **Tài liệu** trong nhóm học tập. Có tìm/lọc (môn, loại, phạm vi), phân trang, tải lên (tiêu đề, mô tả, môn, công khai hoặc nhóm), tải về có tiến độ và Hủy, xem trước, sửa, xóa mềm, báo cáo. Có trạng thái trống/đang tải/lỗi/Server chưa hỗ trợ.
- Server: action `DOCUMENT_SEARCH/GET/UPDATE/DELETE/REPORT`; File Server thêm `UPLOAD_DOCUMENT`, `DOWNLOAD_DOCUMENT`, `PREVIEW_DOCUMENT`, kiểm token, quyền, tên, định dạng và dung lượng trước khi nhận byte, rồi kiểm chữ ký nội dung sau khi nhận; sự kiện `DOCUMENT_UPDATED` không kèm nội dung. Quyền nhóm đọc trực tiếp danh sách thành viên chat nhóm; đoán ID nhận "không tìm thấy". Tệp đã được DB tham chiếu không bị xóa khi lỗi gửi phản hồi. Không đụng Nexora AI.
- Quản trị trong 9 menu cũ: Người dùng → Nhóm & vai trò; Nội dung → Nhóm học tập, Thảo luận nhóm (chỉ metadata), Tài liệu (Ẩn/Hiện lại/Xóa mềm), Báo cáo tài liệu; Giao tiếp → Nhóm chat (không nội dung tin nhắn), Gọi nhóm (đang diễn ra, người tham gia, lịch sử, kết thúc); Tệp → Thư viện tài liệu, tên phiên truyền mới. Mọi thao tác ghi nhật ký ADMIN.
- Migration **V9** `V9__document_library.sql` (`documents`, `document_reports`) — **chưa chạy, chờ xác nhận**; cần V6, V8. Cấu hình mới `storage.library.dir`, `storage.max.library.mb` (mặc định 25).

## 2026-12-12 — G3: Nhóm học tập

- Mục **Nhóm học tập**: tìm/lọc, tạo/sửa (môn/lớp/chủ đề, công khai/riêng tư, tự do/duyệt/chỉ mời), thảo luận một cấp, thành viên và vai trò, yêu cầu/lời mời, mở trò chuyện nhóm ở mục Tin nhắn. Liên kết đúng một nhóm chat, không có danh sách thành viên thứ hai; nội dung riêng tư không vào Bảng tin/tìm kiếm.
- Migration **V8** `V8__study_groups.sql` — **chưa chạy, chờ xác nhận**; cần V6.

## 2026-12-12 — G2: Gọi thoại/video nhóm

- Mời, nhận/từ chối, tham gia cuộc đang diễn ra, mic/camera, rời/kết thúc theo quyền, lịch sử. Tối đa **6 người** (cấu hình 3–8). Dùng lại relay UDP 50000/50001 với gói `0xA7`, mã xác thực media riêng từng người kèm kiểm IP, không phát lại tiếng của chính mình, video gắn đúng người gửi. Giữ cuộc gọi 1–1 và quy ước hướng camera; không thêm nút lật.
- Migration **V7** `V7__group_calls.sql` — **chưa chạy, chờ xác nhận**.

## 2026-12-12 — G1: Chat nhóm trong mục Tin nhắn

- Giao thức v2 (`CLIENT_HELLO`) tương thích Client/Server cũ; tạo/đổi tên nhóm, vai trò, thêm/xóa, rời, chuyển quyền chủ nhóm; lịch sử phân trang theo thời điểm tham gia; đã nhận/đã xem từng người; gửi lại không trùng theo (người gửi, `clientMessageId`, nhóm); đồng bộ sau kết nối lại. Người ngoài/người bị xóa không đọc, gửi hay nhận sự kiện.
- Migration **V6** `V6__group_conversations.sql` — **chưa chạy, chờ xác nhận**.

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
