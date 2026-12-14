# H??ng d?n G1?G4 t? b?n b?n giao Claude

Ch?y c?c l?nh t?i th? m?c g?c d? ?n. Khi tri?n khai VPS, ?u ti?n [CICD_SETUP.md](CICD_SETUP.md); kh?ng ?p d?ng h??ng d?n source c? ?? ghi ?? CI/CD ho?c c?u h?nh hi?n t?i. Migration V6?V9 ch?a ???c ph?p t? ch?y.

# StudyConnect

Ứng dụng học tập Client–Server bằng Java 17, Maven, Swing/FlatLaf, TCP/UDP và MySQL/JDBC, gồm `client`, `server`, `common`. Nexora AI sử dụng tích hợp hiện có với n8n/RAG/FastAPI.

**Dự án đang được hoàn thiện theo milestone.** Xem [IMPLEMENTATION_PROGRESS.md](../IMPLEMENTATION_PROGRESS.md) để biết chính xác chức năng đã triển khai, lỗi còn tồn tại và kiểm thử chưa chạy; [CHANGELOG.md](../CHANGELOG.md) ghi các thay đổi. Chưa đạt nghiệm thu đầy đủ theo yêu cầu nâng cấp.

**Đợt G1–G5, 13/12/2026:** đã có chat nhóm (G1), gọi thoại/video nhóm (G2), nhóm học tập (G3), thư viện tài liệu và tích hợp quản trị (G4). Build/package ba module thành công. **Client 77 test; Server 108 test, 99 đạt, 9 bỏ qua (cần MySQL/E2E); GUI smoke 9 menu đạt.** Bốn migration **V6–V9 chưa chạy, cần chủ dự án xác nhận** trước khi áp dụng trên DB đang dùng. Chưa chạy MySQL thật và chưa nghiệm thu nhiều GUI/thiết bị. Xem mục [Nhóm, gọi nhóm, nhóm học tập, tài liệu](#nhóm-gọi-nhóm-nhóm-học-tập-tài-liệu-g1g4) và [HANDOVER.md](../HANDOVER.md).

**Máy chính, 12/12/2026:** đã tích hợp M3–M5 từ bản bàn giao, áp dụng V5 sau xác nhận và sao lưu MySQL. Clean build/package cả ba module bằng thư viện webcam thật thành công; **101 test đạt (47 Client + 54 Server), không lỗi/bỏ qua** khi bật MySQL/E2E/GUI. Đã sửa bảo toàn file/avatar đã commit khi phản hồi upload lỗi. Xem [HANDOVER.md](../HANDOVER.md) phần M6 cho bằng chứng, backup, dữ liệu QA được giữ lại và phạm vi chưa nghiệm thu (GUI tương tác đầy đủ, LAN/camera/micro, AI end-to-end).

## Build và kiểm thử

Cài JDK 17, Maven; chạy tại thư mục gốc:

```powershell
mvn clean compile
mvn test
mvn package
```

Nếu cache Maven đã có đầy đủ dependency, có thể thêm `-o` để chạy offline. Lần build đầu sau M5 cần mạng để Maven tải `com.github.sarxos:webcam-capture:0.3.12` (camera cho gọi video). JUnit dùng cho test Server và Client. Báo cáo nằm tại `server/target/surefire-reports` và `client/target/surefire-reports`.

Kết quả ngày 11/12/2026 sau M5 (không có MySQL): Server **49 test, 0 lỗi, 3 bỏ qua** (MySQL); Client **47 test, 0 lỗi**. Xem [HANDOVER.md](../HANDOVER.md) mục 12 cho chi tiết lệnh đã chạy và phần chưa chạy.

Kết quả trước đó, ngày 10/12/2026 sau M2: build/package ba module thành công; **31 test đạt** khi bật kiểm thử MySQL. Trong đó 3 test đọc database thật, các test xác thực/race dùng DAO riêng trong bộ nhớ; không ghi dữ liệu MySQL hiện có. Test mạng dùng cổng động và đóng socket sau khi chạy. Chưa có test tự động Client/Common. Kiểm thử UDP xác nhận relay datagram, chưa xác nhận thiết bị âm thanh/video.

Để chạy kèm kiểm thử MySQL chỉ đọc (PowerShell cần quote tham số có dấu chấm):

```powershell
mvn test '-Dstudyconnect.test.mysql=true'
```

Nếu không bật tham số này, các test đọc MySQL sẽ được bỏ qua. Bộ unit test không yêu cầu database; các workflow ghi DB có cờ E2E riêng bên dưới.

Từ M6, thêm 2 test `MilestoneReadOnlyTest` dùng cùng cờ MySQL, cần schema đã có V5; không ghi dữ liệu. Kiểm thử ghi DB và Swing phải bật riêng:

```powershell
mvn clean package '-Dstudyconnect.test.mysql=true' '-Dstudyconnect.test.e2e=true' '-Dstudyconnect.test.gui=true'
```

`studyconnect.test.e2e=true` tạo tài khoản/nội dung QA trên database cấu hình hiện tại và giữ lại dữ liệu QA; tài khoản được khóa sau lần chạy thành công. Tệp QA lưu dưới `server/.integration-backups/qa-files/` khi chạy reactor từ thư mục gốc. Không bật cờ này nếu chỉ muốn kiểm tra đọc database. `studyconnect.test.gui=true` dựng/chuyển/render chín menu Swing, chưa thay thế nghiệm thu thủ công.

## MySQL

Từ M3, cấu hình Server nằm ở `server-data/config/server.properties` (tạo khi bấm **Lưu cấu hình** trong menu **Cài đặt Server**; thư mục này đã được `.gitignore`). Khi chưa có file, giá trị DB mặc định lấy từ `server/src/main/resources/database.properties` (MySQL `localhost:3308`, database `studyconnect`, user `root`). Mật khẩu DB: ưu tiên biến môi trường `STUDYCONNECT_DB_PASSWORD`; nếu nhập trong giao diện thì được lưu vào file cấu hình cục bộ và không bao giờ hiển thị lại. Nút **Kiểm tra kết nối database** thử kết nối bằng giá trị đang nhập trước khi lưu. Không commit file cấu hình có mật khẩu.

`docker-compose.yml` hiện ánh xạ host `3308` sang MySQL `3306` và lưu dữ liệu trong volume `studyconnect_data`. Có thể dùng `docker compose up -d mysql` khi muốn khởi động dịch vụ này; **không dùng `docker compose down -v` với dữ liệu cần giữ**. Máy chính đã được kiểm tra với MySQL 8.4.11; lần tiếp tục M6 đã khởi động lại Docker Desktop để phục hồi kết nối.

- Database mới: xem `server/src/main/resources/database.sql` để khởi tạo schema bằng công cụ MySQL của bạn.
- Database có sẵn: sao lưu và đối chiếu schema trước khi áp dụng migration. Không tạo lại DB.
- V2 dành cho bảng messages cũ; không chạy lại trên schema mới đã có `client_message_id`, `status`, v.v.
- V3 tạo bảng likes với khóa chính `(post_id, user_id)` để tránh trùng.
- V4 thuộc AI, giữ nguyên và do chủ dự án quản lý. Không tự thay đổi migration AI.
- V5 (`V5__follows_notifications_calls.sql`, M3) tạo `user_follows`, `notifications`, `call_history`; chỉ thêm bảng mới, không sửa bảng cũ. Cần chạy thủ công trên DB có sẵn (sau khi sao lưu) trước khi dùng theo dõi/thông báo/lịch sử cuộc gọi; `database.sql` đã bao gồm V5 cho DB mới.
- Máy chính này đã áp dụng V5 ngày 12/12/2026 sau xác nhận và sao lưu; không cần chạy lại. Chỉ có ba bảng mới; đối chiếu hash sau test xác nhận 42 bản ghi cũ còn nguyên. Không tự áp dụng migration trên máy khác.
- V6 (`V6__group_conversations.sql`, G1), V7 (`V7__group_calls.sql`, G2), V8 (`V8__study_groups.sql`, G3), V9 (`V9__document_library.sql`, G4): chỉ `CREATE TABLE IF NOT EXISTS` bảng mới, có FK/index/unique, không sửa bảng cũ hay bảng AI. **Chưa chạy trên DB nào — chờ chủ dự án xác nhận.** Thứ tự bắt buộc V6 → V7 → V8 → V9 (V8 cần V6, V9 cần V6+V8). `database.sql` đã gộp cả bốn cho DB mới. Cách áp dụng an toàn: HANDOVER, mục "Migration chờ xác nhận".
- Hiện chưa có migration runner tự động; Server không tự chạy migration.

Chạy class `com.studyconnect.server.model.database.DatabaseTest` trong IDE để kiểm tra kết nối và liệt kê bảng (chỉ đọc). Class hiện bắt lỗi và có thể thoát mã 0 khi thất bại; phải đọc kết quả. Sau khi chủ dự án bật Docker: **đã kết nối localhost:3308/studyconnect, MySQL 8.4.11**. Các test đã xác minh cột cần thiết, unique index messages/likes và truy vấn người dùng; chưa kiểm thử luồng ghi/đăng nhập GUI trên tài khoản MySQL thật.

## Chạy Server và Client

Trên Windows, để tránh class/resource bị thay thế khi IDE/Maven đang build, có thể chạy Client từ bản JAR riêng:

```powershell
.\run-client.ps1
# LAN hoặc cổng tùy chỉnh:
.\run-client.ps1 -ServerHost 192.168.1.10 -TcpPort 2006 -FilePort 2007
```

Script dùng profile `isolated-build`, chạy test và package Client/Common trong `.verification-build`, rồi kiểm tra/copy JAR theo SHA-256 vào `.runtime` trước khi chạy. Dùng `-SkipBuild` khi muốn mở thêm Client từ bản đã build. Không dọn các thư mục này khi Client còn chạy. Nếu Client cũ báo `NoClassDefFoundError` sau build, đóng Client cũ và chạy lại; JVM đang mở không tự thay được các class đã nạp. Trong IDE dùng cùng JDK 17 cho Project SDK/Maven và dừng ứng dụng trước `clean`/Rebuild tác động tới `target/classes`.

Trong IntelliJ IDEA/Eclipse, import Maven project gốc, dùng Java 17:

1. Run `com.studyconnect.server.ServerApplication` thuộc module server, working directory là thư mục gốc repository.
2. Tại **Tổng quan hệ thống**, nhấn **Khởi động** (cổng lấy từ **Cài đặt Server**, mặc định TCP `2006`, File `2007`, UDP thoại `50000`, UDP video `50001`).
3. Run `com.studyconnect.client.ClientApplication` thuộc module client. Program arguments: `[host] [cổng TCP] [cổng File]`, ví dụ để trống, `localhost` hoặc `192.168.1.10 2006 2007` khi đã đổi cổng trên Server.
4. Mở thêm một Run Configuration Client cho mỗi cửa sổ cần chạy, bật cho phép nhiều instance.

Client đã được đóng gói kèm dependency:

```powershell
java -jar client/target/client-1.0-SNAPSHOT-jar-with-dependencies.jar localhost
```

Chạy lệnh này ở các terminal riêng để mở nhiều Client. Server JAR hiện là thin JAR, chưa có manifest/dependency bundle tương tự Client. Nếu muốn chạy Server ngoài IDE:

```powershell
mvn -pl common install -DskipTests
mvn -f server/pom.xml dependency:copy-dependencies -DincludeScope=runtime
java -cp "server/target/server-1.0-SNAPSHOT.jar;server/target/dependency/*" com.studyconnect.server.ServerApplication
```

Có thể thêm cổng sau host: `java -jar client/target/client-1.0-SNAPSHOT-jar-with-dependencies.jar localhost 2006 2007`. Các lệnh chạy GUI ngoài IDE trên là hướng dẫn, chưa được xác minh bằng phiên GUI thực tế này. Trên Linux/macOS thay dấu `;` trong classpath bằng `:`. Giữ working directory tại repository để đường dẫn `server-data/uploads/posts` nhất quán.

## Localhost và LAN

Trên LAN, chạy Server trên máy có MySQL được cấu hình phù hợp; lấy IP LAN của máy Server, ví dụ thay `SERVER_LAN_IP` bằng IP thực:

```powershell
java -jar client/target/client-1.0-SNAPSHOT-jar-with-dependencies.jar SERVER_LAN_IP
```

Cho phép các cổng cần thiết qua firewall của máy Server (TCP 2006, 2007; UDP 50000, 50001 theo mặc định). Client nhận cổng TCP/File qua tham số dòng lệnh; cổng UDP thoại/video được Server gửi kèm thông tin cuộc gọi nên Client không cần cấu hình. Chưa kiểm thử LAN hoặc hai máy có camera/microphone thật (NOT RUN - HARDWARE REQUIRED).

| Dịch vụ | Cổng mặc định | Ghi chú |
| --- | --- | --- |
| TCP ứng dụng | TCP 2006 | Đổi trong Cài đặt Server, áp dụng khi khởi động lại |
| File Server | TCP 2007 | Đổi trong Cài đặt Server |
| Audio Relay | UDP 50000 | Đổi trong Cài đặt Server; Client nhận qua CallDTO |
| Video Relay | UDP 50001 | Đổi trong Cài đặt Server; Client nhận qua CallDTO |
| MySQL Docker | TCP 3308 → 3306 | Không cần mở cho Client |
| AI internal HTTP | TCP 8081 | Giữ nguyên tích hợp, cần secret hiện có |
| n8n webhook | HTTP 5678 theo URL gốc | Có cấu hình hiện có `NEXORA_RAG_URL` |

Nexora AI giữ nguyên. Nếu chưa có `STUDYCONNECT_AI_INTERNAL_SECRET`, controller ghi lỗi khởi động dịch vụ AI internal, không giả lập trạng thái thành công. Tích hợp AI chưa được kiểm thử hoặc sửa trong milestone này.

## Giám sát mạng M1

Trang **Giám sát mạng** có TCP/UDP, tái sử dụng bảng, button và màu ServerTheme. TCP hiển thị user ID/username nếu đã xác thực, IP/port, thời điểm/thời lượng, request/response, byte và ngắt kết nối đã chọn. Username phụ thuộc cache tải người dùng từ DB; khi DB lỗi vẫn xem được IP/user ID/bộ đếm.

UDP hiển thị packet/byte/lỗi I/O, phiên relay và B/s từ mẫu thực. Chưa có sequence/ack để đo loss nên không hiển thị phần trăm loss. Byte đo ở tầng ứng dụng, không gồm header IP/TCP/UDP và không đồng nghĩa xác nhận nhận từ peer. TCP mất bộ đếm khi kết nối đóng; UDP đặt lại khi tạo Server mới.

Giới hạn mặc định: 128 worker TCP, 16 phiên File đồng thời, File read timeout 30 giây. Khi vượt giới hạn, kết nối mới bị đóng. Từ M4 có thể chỉnh trong Cài đặt Server. M6 đã kiểm tra dựng/chuyển/render chín menu; kiểm thử tương tác đầy đủ tiếp tục theo tài liệu tiến độ.

## Phiên đăng nhập M2

Phiên có thời hạn tuyệt đối mặc định **720 phút (12 giờ)**; kiểm tra token không tự gia hạn. Từ M4 đổi trong **Cài đặt Server** (áp dụng ngay); VM option `-Dstudyconnect.session.timeout.minutes` chỉ còn là giá trị mặc định khi chưa có file cấu hình.

Server kiểm tra tài khoản ACTIVE khi xử lý request đã xác thực và bắt đầu upload/download bài viết. Khóa tài khoản trong giao diện Server sẽ cập nhật trạng thái, thu hồi tất cả token và ngắt kết nối TCP của tài khoản; mở khóa yêu cầu đăng nhập lại. Lần đăng nhập đang chạy cũng kiểm tra trạng thái lần cuối trước khi cấp kết quả. Phiên đã thu hồi không được dùng để nhận event tiếp.

Trạng thái online dựa trên socket đã xác thực với token còn hạn. Worker nền kiểm tra phiên mỗi 30 giây và đóng kết nối hết hạn; request/event kiểm tra token ngay tại thời điểm sử dụng. Khi kết nối cuối cùng của người dùng kết thúc, Server kết thúc cuộc gọi và bỏ phiên relay tương ứng. Từ M3–M5 đã có lịch sử cuộc gọi, Client báo hết phiên và tự kết nối lại; M6 đã kiểm tra khôi phục phiên qua TCP/MySQL. Thao tác tệp đã bắt đầu trước khi khóa chưa có cơ chế hủy theo tài khoản.

M2 không thay schema, giao thức frame, cách hash mật khẩu hay API/pipeline AI. AI tiếp tục dùng kiểm tra phiên chung của hệ thống; không có thay đổi logic AI riêng.

## Nhóm, gọi nhóm, nhóm học tập, tài liệu (G1–G4)

- **Chat nhóm (G1)** nằm trong mục Tin nhắn: tạo nhóm (3–50 người), đổi tên, vai trò chủ nhóm/quản trị viên/thành viên, thêm/xóa, rời, chuyển quyền, lịch sử phân trang, đã nhận/đã xem từng người, gửi lại không trùng. Người tham gia sau chỉ thấy tin từ lúc được thêm.
- **Gọi nhóm (G2):** thoại/video, tối đa **6 người** mỗi cuộc (`server.group.call.max.participants`, 3–8). Dùng lại UDP 50000/50001, không cần mở cổng mới.
- **Nhóm học tập (G3):** mục riêng (không phải chat thứ hai), liên kết một nhóm chat. Có công khai/riêng tư, tham gia tự do, cần duyệt hoặc chỉ qua lời mời; thảo luận và tài liệu chỉ thành viên xem.
- **Tài liệu (G4):** mục riêng và tab trong nhóm học tập. Tối đa 25 MB/tệp (`storage.max.library.mb`, 1–200), lưu tại `storage.library.dir` (mặc định `server-data/uploads/library`).

| Loại | Đuôi tệp | Xem trước trong ứng dụng |
| --- | --- | --- |
| PDF | pdf | Không — tải về để mở |
| Word | doc, docx | docx: chỉ phần chữ; doc: không |
| Trình chiếu | ppt, pptx | pptx: chỉ phần chữ; ppt: không |
| Bảng tính | xls, xlsx, csv | csv: 256 KB đầu; xls/xlsx: không |
| Văn bản | txt, md | 256 KB đầu |
| Hình ảnh | png, jpg, jpeg, gif | Có (ảnh ≤10 MB) |

**Tương thích giao thức:** Client mới gửi `CLIENT_HELLO` (giao thức v2). Server mới vẫn phục vụ Client cũ cho các chức năng cũ và không gửi sự kiện mới cho Client cũ. Client mới gặp Server cũ thì tự tắt các mục nhóm/gọi nhóm/nhóm học tập/tài liệu và ghi rõ lý do. Muốn dùng G1–G4 thì phải cập nhật **cả Server và Client**, đồng thời đã áp dụng V6–V9.

Kiểm thử MySQL cho G1–G4 (chỉ đọc, chỉ sau khi đã áp dụng V6–V9):

```powershell
mvn test '-Dstudyconnect.test.mysql.groups=true' '-Dtest=GroupFeaturesReadOnlyTest' '-Dsurefire.failIfNoSpecifiedTests=false'
```

Đưa lên VPS: xem HANDOVER, mục "Cập nhật VPS". Host và cổng luôn lấy từ cấu hình hoặc tham số, không hardcode.

## Quản trị Server và Client M3–M5

- G1–G4 chỉ thêm tab trong các menu sẵn có (Người dùng → Nhóm & vai trò; Nội dung → Nhóm học tập/Thảo luận nhóm/Tài liệu/Báo cáo tài liệu; Giao tiếp → Nhóm chat/Gọi nhóm; Tệp → Thư viện tài liệu), không thêm menu. Bảng quản trị không hiển thị nội dung tin nhắn hay bài thảo luận.
- Server có 9 menu quản trị (Tổng quan hệ thống, Giám sát mạng, Quản lý người dùng, Quản lý nội dung, Quản lý giao tiếp, Quản lý tệp, Quản lý Nexora AI — chỉ đọc, Nhật ký hệ thống, Cài đặt Server). Không có DB, các số liệu hiển thị `--` hoặc thông báo lỗi, không hiển thị số liệu giả.
- Client: tự kết nối lại và khôi phục phiên khi mất mạng; bị khóa/hết phiên thì quay về đăng nhập kèm lý do; đăng xuất ở thanh trên cùng; hồ sơ, đổi mật khẩu, ảnh đại diện; theo dõi; thông báo; sửa/xóa bài viết, xóa bình luận; tiến độ tải lên/tải xuống; gửi lại tin nhắn lỗi; gọi video bằng camera thật; lịch sử cuộc gọi.
- Trường data của frame TCP hỗ trợ dữ liệu trên 64 KB (dữ liệu ngắn giữ nguyên định dạng cũ).
- Hướng dẫn bàn giao, checklist nghiệm thu và lỗi đã biết: [HANDOVER.md](../HANDOVER.md).
