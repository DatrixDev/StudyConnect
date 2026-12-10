# StudyConnect

Ứng dụng học tập Client–Server bằng Java 17, Maven, Swing/FlatLaf, TCP/UDP và MySQL/JDBC, gồm `client`, `server`, `common`. Nexora AI sử dụng tích hợp hiện có với n8n/RAG/FastAPI.

**Dự án đang được hoàn thiện theo milestone.** Xem [IMPLEMENTATION_PROGRESS.md](IMPLEMENTATION_PROGRESS.md) để biết chính xác chức năng đã triển khai, lỗi còn tồn tại và kiểm thử chưa chạy; [CHANGELOG.md](CHANGELOG.md) ghi các thay đổi. Chưa đạt nghiệm thu đầy đủ theo yêu cầu nâng cấp.

## Build và kiểm thử

Cài JDK 17, Maven; chạy tại thư mục gốc:

```powershell
mvn clean compile
mvn test
mvn package
```

Nếu cache Maven đã có đầy đủ dependency, có thể thêm `-o` để chạy offline. JUnit chỉ dùng trong test Server. Báo cáo nằm tại `server/target/surefire-reports`.

Kết quả ngày 10/12/2026 sau M2: build/package ba module thành công; **31 test đạt** khi bật kiểm thử MySQL. Trong đó 3 test đọc database thật, các test xác thực/race dùng DAO riêng trong bộ nhớ; không ghi dữ liệu MySQL hiện có. Test mạng dùng cổng động và đóng socket sau khi chạy. Chưa có test tự động Client/Common. Kiểm thử UDP xác nhận relay datagram, chưa xác nhận thiết bị âm thanh/video.

Để chạy kèm kiểm thử MySQL chỉ đọc (PowerShell cần quote tham số có dấu chấm):

```powershell
mvn test '-Dstudyconnect.test.mysql=true'
```

Nếu không bật tham số này, 3 test MySQL sẽ được bỏ qua; các test còn lại không yêu cầu database.

## MySQL

Cấu hình hiện tại đọc từ `server/src/main/resources/database.properties`: MySQL `localhost:3308`, database `studyconnect`, user `root`, password trống theo môi trường phát triển gốc. Khi dùng DB riêng, thay bằng tài khoản/mật khẩu của môi trường của bạn và không commit secret. Cơ chế cấu hình bằng môi trường/settings chưa được hoàn thiện ở milestone này.

`docker-compose.yml` hiện ánh xạ host `3308` sang MySQL `3306` và lưu dữ liệu trong volume `studyconnect_data`. Có thể dùng `docker compose up -d mysql` khi muốn khởi động dịch vụ này; **không dùng `docker compose down -v` với dữ liệu cần giữ**. Phiên triển khai này không chạy Docker hoặc thay đổi DB.

- Database mới: xem `server/src/main/resources/database.sql` để khởi tạo schema bằng công cụ MySQL của bạn.
- Database có sẵn: sao lưu và đối chiếu schema trước khi áp dụng migration. Không tạo lại DB.
- V2 dành cho bảng messages cũ; không chạy lại trên schema mới đã có `client_message_id`, `status`, v.v.
- V3 tạo bảng likes với khóa chính `(post_id, user_id)` để tránh trùng.
- V4 thuộc AI, giữ nguyên và do chủ dự án quản lý. Không tự thay đổi migration AI.
- Hiện chưa có migration runner tự động; chưa thêm migration mới trong M1.

Chạy class `com.studyconnect.server.model.database.DatabaseTest` trong IDE để kiểm tra kết nối và liệt kê bảng (chỉ đọc). Class hiện bắt lỗi và có thể thoát mã 0 khi thất bại; phải đọc kết quả. Sau khi chủ dự án bật Docker: **đã kết nối localhost:3308/studyconnect, MySQL 8.4.11**. Các test đã xác minh cột cần thiết, unique index messages/likes và truy vấn người dùng; chưa kiểm thử luồng ghi/đăng nhập GUI trên tài khoản MySQL thật.

## Chạy Server và Client

Trong IntelliJ IDEA/Eclipse, import Maven project gốc, dùng Java 17:

1. Run `com.studyconnect.server.ServerApplication` thuộc module server, working directory là thư mục gốc repository.
2. Tại Tổng quan, giữ cổng TCP `2006` và nhấn khởi động.
3. Run `com.studyconnect.client.ClientApplication` thuộc module client. Program arguments để trống hoặc nhập `localhost`.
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

Các lệnh chạy GUI ngoài IDE trên là hướng dẫn, chưa được xác minh bằng phiên GUI thực tế này. Trên Linux/macOS thay dấu `;` trong classpath bằng `:`. Giữ working directory tại repository để đường dẫn `server-data/uploads/posts` nhất quán.

## Localhost và LAN

Trên LAN, chạy Server trên máy có MySQL được cấu hình phù hợp; lấy IP LAN của máy Server, ví dụ thay `SERVER_LAN_IP` bằng IP thực:

```powershell
java -jar client/target/client-1.0-SNAPSHOT-jar-with-dependencies.jar SERVER_LAN_IP
```

Cho phép các cổng cần thiết qua firewall của máy Server. Client hiện cố định TCP/File `2006/2007`; đổi TCP trên Dashboard chưa tự cập nhật Client. UDP thoại hiện dùng `50000`. Chưa kiểm thử LAN hoặc hai Client có thiết bị camera/microphone. Không coi signaling VIDEO đang có là gọi video hoàn chỉnh.

| Dịch vụ | Cổng mặc định | Ghi chú |
| --- | --- | --- |
| TCP ứng dụng | TCP 2006 | Dashboard chọn cổng Server |
| File Server | TCP 2007 | Server dùng TCP ứng dụng + 1 |
| Audio Relay | UDP 50000 | Giữ cổng hiện có |
| Video Relay | Chưa triển khai | Chưa cấp cổng hoặc truyền hình ảnh thực |
| MySQL Docker | TCP 3308 → 3306 | Không cần mở cho Client |
| AI internal HTTP | TCP 8081 | Giữ nguyên tích hợp, cần secret hiện có |
| n8n webhook | HTTP 5678 theo URL gốc | Có cấu hình hiện có `NEXORA_RAG_URL` |

Nexora AI giữ nguyên. Nếu chưa có `STUDYCONNECT_AI_INTERNAL_SECRET`, controller ghi lỗi khởi động dịch vụ AI internal, không giả lập trạng thái thành công. Tích hợp AI chưa được kiểm thử hoặc sửa trong milestone này.

## Giám sát mạng M1

Trang **Giám sát mạng** có TCP/UDP, tái sử dụng bảng, button và màu ServerTheme. TCP hiển thị user ID/username nếu đã xác thực, IP/port, thời điểm/thời lượng, request/response, byte và ngắt kết nối đã chọn. Username phụ thuộc cache tải người dùng từ DB; khi DB lỗi vẫn xem được IP/user ID/bộ đếm.

UDP hiển thị packet/byte/lỗi I/O, phiên relay và B/s từ mẫu thực. Chưa có sequence/ack để đo loss nên không hiển thị phần trăm loss. Byte đo ở tầng ứng dụng, không gồm header IP/TCP/UDP và không đồng nghĩa xác nhận nhận từ peer. TCP mất bộ đếm khi kết nối đóng; UDP đặt lại khi tạo Server mới.

Giới hạn mặc định: 128 worker TCP, 16 phiên File đồng thời, File read timeout 30 giây. Khi vượt giới hạn, kết nối mới bị đóng. Chưa có trang cấu hình các giá trị này. Trang mới chưa QA GUI thực tế; các menu quản trị còn lại tiếp tục theo milestone trong tài liệu tiến độ.

## Phiên đăng nhập M2

Phiên có thời hạn tuyệt đối mặc định **720 phút (12 giờ)**; kiểm tra token không tự gia hạn. Có thể đặt VM option Server `-Dstudyconnect.session.timeout.minutes=60` trước khi khởi động để dùng 60 phút; giá trị phải dương. Chưa có trang settings cho tùy chọn này.

Server kiểm tra tài khoản ACTIVE khi xử lý request đã xác thực và bắt đầu upload/download bài viết. Khóa tài khoản trong giao diện Server sẽ cập nhật trạng thái, thu hồi tất cả token và ngắt kết nối TCP của tài khoản; mở khóa yêu cầu đăng nhập lại. Lần đăng nhập đang chạy cũng kiểm tra trạng thái lần cuối trước khi cấp kết quả. Phiên đã thu hồi không được dùng để nhận event tiếp.

Trạng thái online dựa trên socket đã xác thực với token còn hạn. Worker nền kiểm tra phiên mỗi 30 giây và đóng kết nối hết hạn; request/event kiểm tra token ngay tại thời điểm sử dụng. Khi kết nối cuối cùng của người dùng kết thúc, Server kết thúc cuộc gọi và bỏ phiên audio relay tương ứng. Chưa bổ sung lịch sử cuộc gọi hay giao diện báo hết phiên phía Client. Thao tác tệp đã bắt đầu trước khi khóa chưa có cơ chế hủy theo tài khoản.

M2 không thay schema, giao thức frame, cách hash mật khẩu hay API/pipeline AI. AI tiếp tục dùng kiểm tra phiên chung của hệ thống; không có thay đổi logic AI riêng.
