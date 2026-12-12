# StudyConnect — Tiến độ triển khai

Cập nhật: 12/12/2026. Trạng thái tổng thể: **đã tích hợp M3–M5 vào máy chính; đang nghiệm thu M6, chưa nghiệm thu toàn dự án**.

## CI/CD VPS — đã soạn và kiểm thử cục bộ, chưa triển khai

Workflow `.github/workflows/deploy.yml` build/test Common+Server, đóng gói runtime bằng profile `deploy-dist`, chỉ push main hoặc manual main mới SSH deploy. Phiên XFCE được ghi từ desktop thật; preflight kiểm tra trước stop, systemd user service chạy Admin `--auto-start`, health kiểm đúng release/PID/4 listener/PING/JDBC và giữ listener AI 8081 nếu đã hoạt động trước đó. Rollback đổi code release trước, không đổi DB/config/upload. Tài liệu setup một lần: `docs/CICD_SETUP.md`.

Kiểm chứng: 12 test Python safety/rollback/protocol/archive đạt, Bash syntax đạt. `mvn -B -ntp '-Pisolated-build,deploy-dist' -pl 'common,server' -am verify '-Dstudyconnect.test.gui=true'`: BUILD SUCCESS, 54 test phát hiện, 47 đạt, 7 test DB/E2E opt-in bỏ qua. Runtime dependencies đã được đóng gói thật. Chưa SSH vào VPS, chưa chạy workflow/deploy, chưa commit/push theo yêu cầu phiên này. Bước tiếp theo là chủ dự án bootstrap từ XFCE và kiểm thử deploy/rollback thật; không coi unit test mô phỏng service là bằng chứng VPS hoạt động.

Mốc bàn giao Git: chủ dự án đã yêu cầu commit/push toàn bộ đợt tích hợp và các bản sửa Client lên `origin/main`. Phiên tiếp theo lấy HEAD mới nhất của `main`; `66237a1` chỉ là nền lịch sử. Chat nhóm, gọi nhóm, nhóm học tập và thư viện tài liệu chưa được triển khai trong đợt này.

## M6 — Tích hợp bàn giao và kiểm thử trên máy chính (12/12/2026)

**Bản sửa hướng camera:** người dùng xác nhận bên nhận thấy chữ đảo trái/phải nhưng preview nhỏ bình thường, yêu cầu sửa trực tiếp không thêm nút. `CameraCapture.takeFrame` tạo bản sao lật ngang trước khi gửi, khớp hướng preview; không thay raw frame đang dùng bởi preview và không lật lại khi nhận. `CameraCaptureTest` có 3 test, kiểm tra trái/phải, không lật trên/dưới, không đổi kích thước/nguồn và null frame. `mvn -o -Pisolated-build -pl client -am package`: **BUILD SUCCESS, 51 test Client đạt, 0 lỗi/bỏ qua**; log `.integration-backups/camera-orientation-fix.log`. Class IDE đã cập nhật sau backup `.integration-backups/camera-orientation-ide-before.zip`. Chưa xác minh bằng hai camera thật sau bản sửa; cần Stop/Run Client rồi gọi lại. Server, DB, AI và giao diện không đổi.

**Bản sửa tiếp theo cho lỗi bấm Gửi:** xác nhận hai tiến trình IntelliJ vẫn chạy từ `target/classes`, trong đó có Client mới mở nhưng dùng output cũ. Bỏ enum switch trong `MessageBubble.statusText` để không phụ thuộc class tổng hợp `MessageBubble$1`. Mở rộng smoke test thao tác thật trên Swing (tải lịch sử, nút Gửi, Enter, render trạng thái SENDING/SENT/DELIVERED/READ/FAILED); đây là kiểm tra UI/callback, không phải gửi thêm tin vào DB. Build Common+Client đạt 48 test. Sau sao lưu `.integration-backups/message-send-ide-before.zip`, cập nhật ba class MessageBubble và hai SVG vào output IDE; chạy smoke bằng Java 21 với `client/target/classes;common/target/classes` ưu tiên trước JAR: đạt. Không clean, không tự tắt các Client hay Server; cần Stop/Run lại Client đã giữ lỗi nạp class. Log `.integration-backups/message-send-fix.log`.

**Bổ sung sau M6:** xử lý log Client thiếu icon và `NoClassDefFoundError`. Thêm hai SVG `graduation-cap`/`sun`; profile `isolated-build` và launcher `run-client.ps1` tách output build khỏi classpath IDE đang chạy, dùng JAR runtime riêng theo SHA-256. Build/package Common+Client đạt **48 test Client**; smoke test từ JAR trên Java 17 và Java 21 nạp/render đủ icon và các component từng lỗi. Không đổi DB/AI; không ghi đè `target/classes` của Client đang mở. Cần đóng và chạy lại Client cũ để loại bỏ class đã nạp trước đó. Chi tiết ở README/HANDOVER; đây là kiểm tra Client bổ sung, không phải chạy lại toàn bộ bộ test MySQL M6.

Các mục M1–M5 phía dưới là lịch sử triển khai. Kết quả mới của máy chính được ghi tại mục này.

- Git ban đầu: `main`, HEAD `66237a1`, origin `https://github.com/DatrixDev/StudyConnect.git`; không có thay đổi tracked, chỉ có thư mục bàn giao chưa track. Git trong bản bàn giao cũng có HEAD `66237a1`, các milestone nằm trong working tree.
- Gốc bàn giao: `Đạt Lỏ/StudyConnect`; đã duyệt toàn bộ cây thư mục, phân loại source/resources/tests/docs và loại `.git`, `.idea`, `target`, cache/runtime. Đã đối chiếu 139 file thêm/sửa/xóa với baseline và máy chính; không có xung đột logic hai nhánh do mã tracked máy chính còn đúng baseline.
- Tích hợp M3 backend/cấu hình/DAO/protocol/V5, M4 chín menu quản trị, M5 Client/reconnect/hồ sơ/follow/thông báo/nội dung/chat/video. Ba file xóa đã kiểm tra: `AudioTransport`, `UDPClient` là lớp rỗng; `PostManagementPanel` được thay bằng `ContentPanel`.
- Sao lưu trước tích hợp: `.integration-backups/20261212-004633/before-integration.zip`; cùng thư mục có `inventory.json`, `review.diff`, `handover-tree.txt`. Giữ nguyên thư mục/ZIP bàn giao, bỏ qua trong Git; chuẩn hóa lại newline theo từng file gốc để giảm diff không liên quan.
- Giữ nguyên byte các file AI riêng, FastAPI, `database.properties`, Docker Compose, migration V4; hai hàm `handleAiRagQuery` và `uploadAiPdf` cũng khớp byte với bản sao lưu. Không ghi đè `server-data` hay secret.
- MySQL Docker `studyConnect-mysql`, MySQL **8.4.11**, host **3308**. Ban đầu đọc schema xác nhận thiếu cả ba bảng V5. Sau khi chủ dự án xác nhận, tạo/kiểm tra dump rồi áp dụng V5 thành công: ba bảng InnoDB/utf8mb4 và sáu FK tới `users`. Không chạy lại V2/V3/V4, không có migration tự động.
- Dump: `.integration-backups/20261212-004633/studyconnect-before-v5.sql`, 21.582 byte, SHA-256 `4223c8aa6103a5d16c8ea291a548b88a2f96f00405d0e1dbd748988162b4aacd`. Không xóa database, volume hay bản ghi có sẵn.

### Bản sửa sau tích hợp

`FileUploadHandler` trước đây xóa tệp sau khi DB đã commit nếu lỗi xảy ra khi trả phản hồi. Nay giữ lại file bài viết/avatar đã có metadata tham chiếu, chỉ dọn file chưa được lưu DB. Avatar đánh dấu đã lưu ngay sau UPDATE, trước truy vấn đọc lại UserDTO. Transfer vẫn báo lỗi nếu Client không nhận được phản hồi; không giả báo thành công. Thêm `CommittedUploadTest` dùng MySQL thật và lỗi output có kiểm soát để bảo vệ tình huống này. Không thay nhánh upload AI.

### Kiểm chứng và phạm vi

- Build ba module bằng dependency webcam thật; Client fat JAR có 101 class webcam, không dùng stub từ máy bàn giao.
- Lần đầu `mvn clean package '-Dstudyconnect.test.mysql=true'`: **96 test đạt**, không bỏ qua; ba test đọc MySQL thật đạt.
- Sau bổ sung: **100 test đạt**, gồm hai test truy vấn admin/V5 thật, một workflow hai kết nối TCP/MySQL và một test Swing chuyển/render đủ chín menu tại 1280×720. Log: `.integration-backups/full-verification.log`.
- Workflow thật: đăng ký/đăng nhập/đăng xuất/đổi mật khẩu/khôi phục phiên; sửa hồ sơ; follow retry; đọc/đánh dấu thông báo; tạo/sửa/thích/bình luận/xóa mềm; chặn sửa bài người khác; admin ẩn/khôi phục; chat retry giữ cùng ID; upload/download tệp và avatar so byte; signaling AUDIO/VIDEO và lịch sử; đổi role và từ chối đăng nhập tài khoản khóa.
- Kiểm thử ghi tạo tài khoản `qa_*` riêng và giữ lại dữ liệu QA, không dùng dữ liệu cứng thay cho chức năng thật. Các bài/bình luận QA được xóa mềm theo API. Tệp QA nằm trong `server/.integration-backups/qa-files/`, được Git bỏ qua; không ghi đè upload hiện có. Tài khoản của các test mở rộng được khóa sau khi chạy; tên cụ thể nằm trong log.
- Khi tiếp tục phiên, Docker Desktop đã dừng; regression có một lần `Connection refused` trước bước kiểm thử. Đã khởi động lại Docker Desktop và chạy lại, không thay cấu hình/kết nối để che lỗi môi trường.
- Kết quả cuối sau bản sửa: `mvn -o clean package '-Dstudyconnect.test.mysql=true' '-Dstudyconnect.test.e2e=true' '-Dstudyconnect.test.gui=true'` → **BUILD SUCCESS**, Common/Client/Server thành công; **101 test (47 Client + 54 Server), 0 failure/error/skipped**. Regression bảo toàn upload đạt. Log: `.integration-backups/final-verification.log`; báo cáo XML/txt tại `client/target/surefire-reports` và `server/target/surefire-reports`.
- Đối chiếu SHA-256 từng tuple dữ liệu trong dump trước V5 với dump đọc sau kiểm thử: **42 bản ghi gốc ở 5 bảng có dữ liệu đều còn nguyên**. Bảy tài khoản QA do phiên này tạo đã được khóa, không xóa. Bằng chứng: `.integration-backups/20261212-004633/data-preservation.json`.

### Phần chưa nghiệm thu và milestone tiếp theo

M7: QA tương tác đầy đủ hai ứng dụng Client và Server, resize/DPI, trạng thái trực tiếp khi khóa/đổi role và lỗi kết nối; kiểm tra Settings lưu/tải lại trên cấu hình riêng. Test Swing hiện chỉ xác nhận dựng/chuyển/render chín trang, không chứng minh mọi nút đã được bấm bằng người dùng. Test hai TCP peer hiện xác nhận backend/giao thức, chưa thay thế thao tác hai GUI Client.

Tiếp theo cần hai máy/thiết bị thật cho LAN, camera/micro, mất mạng/NAT và cuộc gọi media hai chiều. Signaling/lịch sử và relay datagram đã có test, chưa coi là nghiệm thu nghe/nhìn thiết bị. AI/n8n/RAG/FastAPI giữ nguyên và chưa kiểm thử end-to-end. API nhóm học tập/tài liệu/lịch học và tiểu sử còn thiếu như bàn giao, không đưa dữ liệu giả vào UI. V5 đã áp dụng trên máy này; không có migration mới đang chờ xác nhận. Không commit/push tự động.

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

## M3 — Backend Server (Phase A) — HOÀN THÀNH

Nền: commit `66237a1`, chưa commit thay đổi nào. Trạng thái hiện tại: **IMPLEMENTED, BUILD PASSED, UNIT TEST PASSED (43 test, 0 failure, 3 skipped MySQL)**; phần ghi DB: **NOT RUN - MYSQL REQUIRED**.

Đã làm: `ServerConfig` (server-data/config/server.properties), `ServerLog` (bộ nhớ có giới hạn + file xoay vòng + bắt console), `DatabaseConnection` theo cấu hình/timeout, migration `V5__follows_notifications_calls.sql` (+ cập nhật `database.sql`), DAO/Service theo dõi, thông báo, lịch sử cuộc gọi, hồ sơ; sửa/xóa mềm bài viết/bình luận; lọc nội dung không VISIBLE khỏi Client; `UDPServer` + `VideoRelayServer` thật; `CallService` có timeout đổ chuông, watchdog media, lịch sử; `RequestRouter` mới (giữ nguyên `handleAiRagQuery`), `RequestStatistics`; `TCPServer`/`FileTransferServer` theo cấu hình, theo dõi phiên truyền tệp, upload/tải ảnh đại diện; chặn dùng lại `clientMessageId` của người khác.

Phase B (9 menu quản trị) — **IMPLEMENTED, BUILD PASSED, UNIT TEST PASSED (44 test, 3 skipped)**; đã chạy giao diện trên máy không có MySQL và chụp kiểm tra cả 9 trang (trạng thái lỗi DB hiển thị "--"/thông báo lỗi, không có số liệu giả). `ServerController` viết lại: vòng đời dịch vụ theo `ServerConfig`, mọi truy vấn DB chạy trong `SwingWorker`, thao tác quản trị dùng API của `RequestRouter` khi Server chạy. Thành phần dùng chung: `DataTablePanel`, `WrapLayout`, `InfoCardPanel`. Đã xóa `PostManagementPanel` (thay bằng `ContentPanel`).

(Phase B được ghi chi tiết ở M4 bên dưới.)

## M4 — 9 menu quản trị Server (Phase B) — HOÀN THÀNH

Trạng thái: **IMPLEMENTED, BUILD PASSED, UNIT TEST PASSED**; giao diện đã chạy thật trên máy không có MySQL; thao tác ghi DB: **NOT RUN - MYSQL REQUIRED**; nghiệm thu đầy đủ: **PENDING MANUAL QA**.

- Sidebar đúng 9 menu theo yêu cầu; trang Người dùng (Tài khoản/Theo dõi), Nội dung (Bài viết/Bình luận/Lượt thích), Giao tiếp (Tin nhắn/Gọi thoại/Gọi video), Tệp (Danh sách tệp/Phiên truyền tải), Nexora AI (Tổng quan/Yêu cầu AI/Tài liệu/Dịch vụ/Nhật ký AI — chỉ đọc).
- `ServerController` viết lại: khởi động/dừng toàn bộ dịch vụ ngoài EDT theo `ServerConfig`; yêu cầu Dừng/đóng cửa sổ trong lúc đang khởi động được xếp chờ rồi dừng sạch, sau đó thoát tiến trình; mọi truy vấn DB trong `SwingWorker`; số liệu lỗi hiển thị `--`.
- Kiểm duyệt (ẩn/khôi phục/xóa mềm, có xác nhận), khóa/mở khóa (gửi `SESSION_REVOKED`), đổi vai trò, kết thúc cuộc gọi, xuất/xóa nhật ký, lưu/tải lại cấu hình, kiểm tra kết nối DB.
- Chạy thử vòng đời thật (bind 127.0.0.1, cổng riêng): Khởi động → TCP/File/UDP thoại/UDP video xanh, AI HTTP đỏ (thiếu `STUDYCONNECT_AI_INTERNAL_SECRET`), MySQL đỏ (không có DB) → Dừng → tất cả đỏ, nhật ký ghi đủ.

## M5 — Client (Phase C) — HOÀN THÀNH PHẦN MÃ, CHỜ NGHIỆM THU

Trạng thái: **IMPLEMENTED, BUILD PASSED, UNIT TEST PASSED (Client 47 test)**; luồng với Server + MySQL thật: **NOT RUN - MYSQL REQUIRED**; camera/micro: **NOT RUN - HARDWARE REQUIRED**; tổng thể: **PENDING MANUAL QA**.

### Đã làm

- Kết nối/phiên: `ConnectionMonitor` (PING 20 giây, kết nối lại 1–30 giây, `RESUME_SESSION`), xử lý `SESSION_REVOKED`, hết phiên, đăng xuất; không tạo trùng kết nối/luồng (một scheduler, kiểm tra luồng đọc hiện hành); không chặn EDT.
- Tin nhắn: gửi lại tin lỗi cùng `clientMessageId`, đồng bộ lại sau khi kết nối lại (giữ tin lỗi), chống trùng theo khóa tin nhắn; bỏ nút trang trí; bảng emoji; lịch sử cuộc gọi.
- Hồ sơ, đổi mật khẩu, ảnh đại diện, theo dõi, tìm người dùng, thông báo, sửa/xóa bài viết, xóa bình luận, cập nhật trực tiếp khi bị kiểm duyệt, tiến độ truyền tệp; bỏ dữ liệu giả.
- Gọi video thật (`VideoTransport`, `VideoFrameAssembler`, `CameraCapture`), `VideoCallFrame`/`IncomingCallDialog` viết lại, thiếu thiết bị vẫn gọi được; xóa 2 lớp rỗng `UDPClient`, `AudioTransport`.
- Server bổ sung trong M5: frame TCP hỗ trợ data > 64 KB (`FrameData`, tương thích ngược), ẩn email người khác, watchdog media theo từng bên, hủy cuộc gọi khi lỗi DB lúc bắt đầu, nhật ký UTF-8, IP Dashboard.

### Kiểm thử

- `mvn -o clean test` (ba module, thư viện webcam dùng stub API cục bộ ngoài repo vì máy không có mạng cho Maven): **BUILD SUCCESS**; Server **49 test, 0 lỗi, 3 bỏ qua (MySQL)**; Client **47 test, 0 lỗi**.
- `mvn -o package -pl common,server -DskipTests`: **BUILD SUCCESS**. Package Client: **NOT RUN** trên máy này (thiếu `maven-assembly-plugin` trong cache offline và thư viện webcam thật).
- Giao diện: chụp kiểm tra 9 trang Server, khung Tin nhắn, bảng tin, hồ sơ, thông báo, cửa sổ gọi (render offscreen).
- Đã xác minh `handleAiRagQuery` (Server) và `uploadAiPdf` (Client) giống hệt commit nền; không sửa tệp AI, migration V4, `NexoraRagService`.

### Còn lại

Xem [HANDOVER.md](HANDOVER.md) mục 13–14: chạy V5 và test MySQL trên máy chính, nghiệm thu checklist, thử gọi thật trong LAN.
