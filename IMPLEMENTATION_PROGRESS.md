# StudyConnect — Tiến độ triển khai

Cập nhật: 10/12/2026. Trạng thái tổng thể: **đang triển khai, chưa đạt nghiệm thu toàn dự án**.

## Quy tắc tiếp tục

- Giữ Client/Server/Common, Java 17, Swing/FlatLaf, TCP/UDP, JDBC/MySQL.
- Không sửa NexoraRagService, các handler/API AI, workflow n8n, FastAPI, RAG hoặc UI AI Client.
- Không xóa dữ liệu, tự chạy migration hoặc merge. Chỉ commit/push khi được chủ dự án yêu cầu; yêu cầu push đã được xác nhận trong hội thoại sau M2.
- Kiểm tra lại Git status trước mỗi phiên. Working tree ban đầu sạch; các thay đổi hiện tại thuộc milestone dưới đây.
- Không xem việc có class, DTO hoặc nút bấm là bằng chứng chức năng đã hoàn thiện.

## Audit ban đầu

Đã lập inventory toàn repository (165 tệp được rg liệt kê ban đầu), xác định 3 module và đọc schema chính cùng V2/V3/V4. Đã đọc sâu các luồng TCP, session, xác thực, gọi thoại, File Server, DAO/service nội dung và các giao diện Server liên quan đến milestone. **Audit chi tiết toàn bộ từng class Client và các trường hợp tích hợp vẫn chưa hoàn tất**; cần tiếp tục đọc trước khi sửa các phần đó.

| Khu vực | Bằng chứng hiện có | Phần thiếu/lỗi cần tiếp tục |
| --- | --- | --- |
| Server UI | DashboardPanel, UserManagementPanel, PostManagementPanel, ServerTheme | Chưa đủ 9 menu; comments/messages/audit còn placeholder |
| Dashboard | Snapshot, CPU/RAM/thread, kết nối, bài viết hôm nay | Chưa đủ uptime, tổng bài viết, trạng thái độc lập từng dịch vụ; lỗi DB có thể làm mất cả snapshot |
| Tài khoản | AuthService, PBKDF2, UserDAO, token UUID | Session không hết hạn; khóa tài khoản chưa thu hồi token/ngắt phiên; online theo session có thể sai |
| Nội dung | Post/Comment DAO/service, likes có khóa chính kép | Truy vấn bài viết/bình luận chưa áp dụng đầy đủ status; chưa CRUD/kiểm duyệt/sự kiện đồng bộ đầy đủ |
| Tin nhắn | MessageDAO, client_message_id unique, trạng thái, history phân trang | Cần ràng buộc chủ sở hữu UUID khi retry; các action peer/sync khai báo chưa đồng nghĩa có handler; chưa xác nhận hybrid end-to-end |
| Thoại | CallService, AudioRelayServer, AudioCallService, CallController | Chưa xử lý đầy đủ timeout/mất kết nối/lịch sử; relay nhận peer bằng call ID, cần rà soát xác thực media |
| Video | VideoCallFrame, signaling VIDEO | VideoTransport rỗng; VideoRelayServer chỉ có mã comment; chưa có camera/truyền hình ảnh thực |
| Hồ sơ/Follow | ProfilePanel, UserDTO | Chưa thấy bảng follow/action follow trong schema/protocol hiện tại; cần hoàn thiện chỉnh sửa hồ sơ/password/avatar |
| Thông báo | ServerEvent và NotificationBadge | Chưa có hệ thống lưu thông báo/read/unread hoàn chỉnh |
| Tệp | Upload/download, giới hạn đuôi/kích thước, token, attachment DAO | Chưa có quản trị tệp/tiến độ phiên/xóa orphan; cần rà soát symlink và metadata/commit khi trả response lỗi |
| DB | database.sql, V2 hybrid messages, V3 likes, V4 AI attachments | Chưa có migration runner/version ledger; V2 không được chạy lại trên schema mới đã có cột |
| AI | Tích hợp hiện có và dịch vụ ngoài | Giữ nguyên; trang quản trị AI chưa triển khai |
| Hạ tầng | Thread/socket, log tại Dashboard | Cần cấu hình lưu/đọc, DB timeout/pool, bounded log, shutdown toàn bộ dịch vụ ngoài EDT |

Thành phần tái sử dụng: ServerTheme/card/button/table/sidebar/header; DashboardSnapshot và connection snapshots; SwingWorker trong ServerController; Request/Response/ServerEvent; DAO/service và component Client hiện có. Milestone hiện tại không thay đổi giao thức trên đường truyền.

## M1 — Nền tảng giám sát mạng Server

Trạng thái: **đã triển khai và kiểm thử tự động tầng mạng; còn QA GUI thực tế**.

- TCP pool tối đa 128 worker; File pool tối đa 16 worker, không có hàng đợi socket không giới hạn. Kết nối vượt giới hạn bị đóng, không sinh worker mới.
- TCP/File có guard chạy một lần và dừng trước khởi động; đối tượng mới dùng cho lần khởi động kế tiếp.
- UDP chỉ bind khi start; lỗi bind giải phóng TCP listener; không giữ cổng chỉ vì tạo TCPServer.
- File Server theo dõi và đóng socket đang đọc khi stop; timeout đọc 30 giây cho phiên truyền tệp.
- Bộ đếm LongAdder thread-safe cho TCP byte nhận/gửi, request/response và UDP packet/byte/lỗi I/O.
- Mỗi kết nối có ID UUID ổn định, snapshot chứa IP/port/user ID/thời điểm/bộ đếm.
- Trang Giám sát mạng dùng ServerTheme, tab TCP/UDP, tự làm mới mỗi giây bằng dữ liệu bộ nhớ, không query MySQL trên EDT.
- Ngắt kết nối TCP đã chọn bằng worker nền, có log thao tác local admin.
- UDP hiển thị tốc độ B/s tính từ hai mẫu và thời gian thực. Không giả lập packet loss.
- Đăng ký lặp call relay giữ nguyên peer đang có.
- Controller xử lý lỗi thiếu cấu hình AI internal secret ở ranh giới khởi động, tránh exception thoát khỏi action Swing; không sửa logic/API AI.
- Thêm JUnit Jupiter **test scope** và Surefire cho kiểm thử tích hợp socket; không thêm dependency runtime.

### Kiểm thử thực tế M1

Môi trường Java 17.0.20.1, Maven 3.10.0, Windows. Đã chạy baseline `mvn clean compile`: SUCCESS.

Sau thay đổi đã chạy `mvn -o clean compile`, `mvn -o test`, `mvn -o package`; sau bổ sung kiểm thử lỗi bind/rà soát cuối chạy lại `mvn -o clean compile test package`: **BUILD SUCCESS, 9 tests, 0 failure/error/skipped**. Common và Client hiện chưa có test tự động.

9 test: TCP frame PING và số byte chính xác; 8 Client đồng thời; từ chối vượt giới hạn và giải phóng TCP/UDP port; TCP stop-before-run; lỗi UDP bind giải phóng TCP; File đóng phiên đang chờ và từ chối vượt giới hạn; File stop-before-run; chuyển tiếp UDP giữa 2 socket thật và bộ đếm; tạo relay không chiếm cổng.

MySQL: đã chạy DatabaseTest (chỉ đọc) và kiểm tra lại ngoài sandbox; **Communications link failure / Connection refused tại localhost:3308**. DatabaseTest hiện bắt exception rồi thoát mã 0; mã thoát này không được coi là test thành công. Không tạo/xóa database, không chạy migration, không khởi động container thay người dùng.

GUI: chưa mở ServerFrame để QA trực quan/resize. Chưa kiểm thử LAN, camera/microphone, đăng ký/đăng nhập, account lock, nội dung, follow, chat, notification, upload/download thành công hay phục hồi kết nối. Datagram test không phải kiểm thử nghe thoại hoặc video giữa hai Client.

Giới hạn M1: bộ đếm TCP theo kết nối đang mở, chưa lưu lịch sử; số byte là payload giao thức ứng dụng, không gồm header mạng và không chứng minh receiver đã nhận; số liệu UDP là lần chạy hiện tại; chưa có đo loss/ordering; callback presence/shutdown toàn hệ thống vẫn cần tách tác vụ DB/mạng khỏi EDT. Chưa có bảng settings điều chỉnh giới hạn/timeout; giá trị mặc định nằm trong network class.

## Milestone tiếp theo — giữ nguyên toàn bộ phạm vi yêu cầu

**Cập nhật sau M2:** MySQL đã hoạt động và mục session/revoke/account lock cơ bản dưới đây đã triển khai; danh sách này tiếp tục dùng để theo dõi các yêu cầu còn lại, không có nghĩa mọi hạng mục đều chưa bắt đầu.

1. Hoàn tất audit chi tiết còn lại, xác minh MySQL/schema đang triển khai bằng thao tác chỉ đọc.
2. Server backend: session expiry/revoke, quyền tài khoản, account lock/disconnect; quản lý cấu hình bind/ports/pool/timeout/storage/DB không hardcode secret; shutdown/service lifecycle đầy đủ.
3. Migration an toàn cho follow/notification/call/audit nếu phân tích xác nhận cần; không chạm schema AI.
4. Server nội dung: tabs bài viết/bình luận/likes, trạng thái/khôi phục, sự kiện đồng bộ; account detail/role/statistics.
5. Server giao tiếp/tệp: metadata chat, call sessions/end/history, video relay thực; file inventory/reference/access/progress/error.
6. Hoàn tất 9 menu: Tổng quan, Giám sát mạng, Người dùng, Nội dung, Giao tiếp, Tệp, Nexora AI (UI-only), Nhật ký, Cài đặt. Log lọc/export/rotation/bounded memory. Không tạo menu có nút giả.
7. Client lần lượt: tài khoản/hồ sơ/follow; feed CRUD/comment; chat retry/idempotency/reconnect; thoại; camera/video UDP với fragmentation/order/limits/audio; notification; transfer; connection recovery. Giữ nguyên AI Client.
8. Đồng bộ protocol, kiểm thử tích hợp MySQL/nhiều Client/localhost/LAN/thiết bị, xử lý lỗi, QA giao diện, rà soát mã và cập nhật tài liệu nghiệm thu.

## Tệp đã thay đổi trong M1

Sửa: `server/pom.xml`; `ServerController.java`; `FileTransferServer.java`; `ClientConnectionManager.java`; `ClientHandler.java`; `TCPServer.java`; `AudioRelayServer.java`; `ServerFrame.java`.

Thêm: `NetworkMonitoringPanel.java`; `server/src/test/java/com/studyconnect/server/network/tcp/TCPServerTest.java`; `server/src/test/java/com/studyconnect/server/network/file/FileTransferServerTest.java`; `server/src/test/java/com/studyconnect/server/network/udp/AudioRelayServerTest.java`; `README.md`; `IMPLEMENTATION_PROGRESS.md`; `CHANGELOG.md`.

Không xóa tệp; không sửa Client/Common hoặc SQL/AI. Không commit/push/merge.

## M2 — Xác thực Server và xác minh MySQL

Trạng thái: **đã triển khai, build/package và kiểm thử tự động; chưa nghiệm thu GUI/tài khoản thật end-to-end**.

### Database đã hoạt động

Sau khi chủ dự án bật Docker, DatabaseTest kết nối thành công `localhost:3308/studyconnect`, MySQL 8.4.11, JDBC 8.4.0. Có các bảng `users`, `posts`, `comments`, `post_likes`, `messages`, `post_attachments` và bốn bảng AI. Chỉ đọc danh sách/metadata và dữ liệu tài khoản cần kiểm tra; không đọc nội dung AI, không chạy migration hoặc ghi/xóa dữ liệu.

3 kiểm thử MySQL đã chạy thực tế: kết nối/các cột yêu cầu; unique index `messages.client_message_id` và cặp likes; truy vấn UserDAO/trạng thái tài khoản. Không cần migration cho milestone này.

### Thay đổi

- SessionManager có hạn tuyệt đối mặc định 720 phút, tùy chỉnh bằng VM option `studyconnect.session.timeout.minutes`; token không tự gia hạn khi được kiểm tra.
- Thu hồi một token hoặc toàn bộ token theo user; dọn token hết hạn thread-safe. TCP worker nền 30 giây dọn/đóng các kết nối đã hết phiên và dừng cùng Server.
- Request đã xác thực kiểm tra user ACTIVE trong DB, đồng thời kiểm tra lại token sau truy vấn để chặn thu hồi xảy ra trong lúc chờ DB.
- Token mới được tạo trước lần kiểm tra trạng thái cuối; nếu tài khoản bị khóa hoặc DB lỗi, token mới được thu hồi. Không thay hash PBKDF2.
- Đăng ký/đăng nhập thành công gắn ngay tài khoản/token với socket; không cần chờ request nghiệp vụ đầu tiên mới online.
- Gắn/bỏ membership được đồng bộ bằng khóa ngắn; callback DB/mạng chạy ngoài khóa. Không gắn token của user khác hoặc tái xác thực connection đã unregister.
- Không phát event cho kết nối có token đã hết hạn/thu hồi; logout làm đóng các socket khác dùng chung token. Online trên trang quản lý dựa vào kết nối hợp lệ, không dựa vào số token còn lưu.
- Thao tác khóa tài khoản dùng AuthService: cập nhật DB thành công rồi thu hồi token, disconnect TCP theo user trong worker nền, ghi log admin. Mở khóa không khôi phục token cũ.
- Upload/download bài viết kiểm tra user ACTIVE ngay khi bắt đầu. Không sửa nhánh upload AI.
- Kết thúc cuộc gọi, giải phóng active-call membership và audio relay khi người dùng mất kết nối cuối cùng/logout/hết phiên; thay danh tính trên socket cũng xử lý người dùng cũ offline.
- Kiểm tra độ dài dữ liệu đăng ký theo giới hạn cột; email chuẩn hóa bằng Locale.ROOT.

### Kiểm thử và giới hạn

Đã chạy `mvn -o clean compile test '-Dstudyconnect.test.mysql=true'`: 27 test đạt tại thời điểm đầu; sau bổ sung kiểm tra race và socket revoked token, chạy `mvn -o clean package '-Dstudyconnect.test.mysql=true'`: **BUILD SUCCESS, 31 tests, 0 failure/error/skipped**, gồm compile/test/package cả 3 module.

Phân bố cuối: DatabaseReadOnlyTest 3; FileTransferServerTest 3; SessionManagerTest 5; ClientConnectionManagerTest 4; TCPServerTest 6; AudioRelayServerTest 2; AuthServiceTest 8. Báo cáo tại `server/target/surefire-reports`. Các lỗi SQL/bind/socket xuất hiện trong log test là tình huống lỗi được chủ động kiểm tra, không phải test thất bại.

Test hết hạn dùng đồng hồ điều khiển, không chờ 12 giờ. Test xác thực dùng DAO test trong bộ nhớ để mô phỏng khóa giữa luồng và DB lỗi; **không phải chứng minh đăng nhập/khóa qua GUI với tài khoản MySQL thật đã chạy thành công**. TCP/File có kiểm thử socket thật từ chối token thu hồi. MySQL thật chỉ kiểm thử đọc. Chưa QA nút khóa/mở khóa trên GUI, thiết bị thoại/video, LAN, upload/download thành công hay các nghiệp vụ ghi DB.

Giới hạn: request đã được cấp quyền và thao tác tệp đang truyền trước thời điểm khóa chưa được hủy theo tài khoản; không có refresh-token/session persistence; thông báo hết phiên và reconnect Client còn ở milestone Client. Call history/missed-call/ringing timeout và bảo mật peer UDP tiếp tục cần hoàn thiện. Callback presence, Server Start/Stop toàn hệ thống và DB timeout/pool vẫn cần xử lý để tránh chờ trên EDT. Chưa thay đổi giao diện hiển thị role/detail/statistics của người dùng.

### Tệp M2

Sửa thêm: `SessionManager.java`, `AuthService.java`, `UserDAO.java`, `RequestRouter.java`, `FileUploadHandler.java`, `CallService.java`; tiếp tục sửa `ServerController.java`, `ClientConnectionManager.java`, `TCPServer.java`, các test TCP/File và ba tài liệu.

Thêm: `server/src/test/java/com/studyconnect/server/network/session/SessionManagerTest.java`; `server/src/test/java/com/studyconnect/server/network/tcp/ClientConnectionManagerTest.java`; `server/src/test/java/com/studyconnect/server/service/AuthServiceTest.java`; `server/src/test/java/com/studyconnect/server/model/database/DatabaseReadOnlyTest.java`.

Không sửa Client/Common, SQL, API/webhook/prompt/model/pipeline AI. Các nơi AI kiểm tra session tiếp tục sử dụng SessionManager chung đã có thời hạn. Không xóa dữ liệu, không commit/push/merge. Tiếp theo: cấu hình/DB timeout/service lifecycle Server, rồi quản trị người dùng/nội dung theo các mục chưa hoàn thành ở trên.
