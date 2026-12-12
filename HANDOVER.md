# HANDOVER — StudyConnect (máy chính, cập nhật 12/12/2026)

## Mốc mã nguồn để tiếp tục triển khai

Chủ dự án đã yêu cầu commit và push đợt tích hợp M3–M6 cùng các bản sửa Client. GitHub bảo vệ `main`, bắt buộc thay đổi qua Pull Request; bản tích hợp được đưa lên nhánh **`integration/m3-m6-client-fixes`**, commit triển khai `8e5ee4c`. Trước khi PR được merge, phiên tiếp theo dùng nhánh này; sau khi merge thì dùng HEAD mới nhất của `main`. Không quay lại `66237a1` hoặc source cũ trong `Đạt Lỏ`. Kiểm tra `git log -1` và working tree trước khi sửa. Các ghi chú “chưa commit/push” trong lịch sử phía dưới mô tả thời điểm triển khai trước yêu cầu này.

## Bản sửa Client sau M6

Camera: ảnh gửi nay được lật ngang để cùng hướng với preview nhỏ, theo phản hồi chữ bị đảo trái/phải ở bên kia. Không thêm nút; chỉ biến đổi bản sao outgoing frame. Build/package Common+Client đạt **51 test Client**, gồm ba regression hướng ảnh. Class CameraCapture trong output IDE đã cập nhật; cần mở lại Client để áp dụng và kiểm tra camera thật hai phía. Log `.integration-backups/camera-orientation-fix.log`; backup class cũ `.integration-backups/camera-orientation-ide-before.zip`.

Lần sửa bổ sung khi bấm Gửi vẫn lỗi: `MessageBubble.statusText` đã bỏ phụ thuộc enum switch-map `MessageBubble$1`. Đã sao lưu rồi cập nhật class/icon vào output IntelliJ hiện tại, kiểm tra bằng Java 21 trên output đó thành công (lịch sử, nút Gửi/Enter và các trạng thái). Cần **Stop mọi Client cũ rồi Run lại trong IntelliJ**; không cần dừng Server. Bản JAR vẫn có thể chạy bằng script. Test UI không ghi thêm tin vào DB và không chứng minh luồng mạng/Server hiện tại đã hết mọi lỗi kết nối.

Đã bổ sung icon `graduation-cap`/`sun`, thêm test nạp/render toàn bộ icon và các component OnlineUserItem/AttachmentCard/MessageBubble ở mọi trạng thái tin nhắn. Build riêng Common+Client với `mvn -o -Pisolated-build -pl client -am package`: **48 test Client đạt**. Smoke test chạy trực tiếp từ fat JAR bằng Java 17 và Java 21 đều đạt; log build `.integration-backups/client-classpath-fix.log`.

Client đang chạy trong IDE từ `client/target/classes` có thể gặp lỗi class cũ/class mới bị trộn khi build lại. Build sửa lỗi không thay output của tiến trình đang mở. Đóng Client cũ, dùng `./run-client.ps1` để build/chạy từ bản JAR riêng theo hash; `-SkipBuild` mở thêm Client từ bản đã build. Không xóa JAR runtime khi còn ứng dụng sử dụng. Không tự dừng Client đang mở, không thay DB/AI trong lần sửa này.

## Kết quả tích hợp mới nhất — M6

Đã tích hợp M3–M5 từ `Đạt Lỏ/StudyConnect` vào repo chính trên `main`, nền `66237a1`. Đã so sánh 139 thay đổi theo file, giữ source/runtime/secret máy chính và mã AI. Không có xung đột giữa hai working tree tracked do repo chính còn đúng nền. Không copy `.git`, `.idea`, target/cache hoặc dữ liệu runtime. Thư mục/ZIP bàn giao còn nguyên và được Git bỏ qua. Xem mốc bàn giao Git ở đầu tài liệu.

- Backup source: `.integration-backups/20261212-004633/before-integration.zip`; inventory/diff/tree nằm cùng thư mục.
- MySQL Docker `studyConnect-mysql`, MySQL 8.4.11, `localhost:3308/studyconnect`. Đã áp dụng **V5 sau khi chủ dự án xác nhận**, kiểm tra ba bảng/sáu FK. Dump trước migration: `.integration-backups/20261212-004633/studyconnect-before-v5.sql`; SHA-256 `4223c8aa6103a5d16c8ea291a548b88a2f96f00405d0e1dbd748988162b4aacd`. Không còn migration mới chờ áp dụng trên máy này; máy khác phải kiểm tra schema và xin xác nhận riêng.
- Build thật với webcam-capture đầy đủ (101 class webcam trong Client fat JAR); không dùng stub của máy bàn giao.
- Lệnh cuối: `mvn -o clean package '-Dstudyconnect.test.mysql=true' '-Dstudyconnect.test.e2e=true' '-Dstudyconnect.test.gui=true'` → **BUILD SUCCESS, 101 test, không lỗi/bỏ qua** (47 Client, 54 Server). JAR có trong `common/target`, `client/target`, `server/target`; Client có `client-1.0-SNAPSHOT-jar-with-dependencies.jar`.
- Test mới: `MilestoneReadOnlyTest` (2 truy vấn nhóm admin/V5), `MySqlWorkflowTest` (hai TCP peer với DB thật), `ServerMenuSmokeTest` (chín trang Swing), `CommittedUploadTest` (file/avatar đã commit còn nguyên khi output phản hồi lỗi).
- Workflow thật đã kiểm tra: tài khoản/hồ sơ/mật khẩu/phiên, follow/thông báo, bài/bình luận/like, sửa trái phép bị chặn, admin ẩn/khôi phục, chat retry cùng ID, file/avatar so byte, signaling và lịch sử AUDIO/VIDEO, đổi role và đăng nhập tài khoản khóa. Không thay dữ liệu giả cho backend thật.
- Sửa `FileUploadHandler`: không xóa file đã được DB tham chiếu khi phản hồi upload thất bại, kể cả avatar lỗi ở lần SELECT đọc lại sau UPDATE; vẫn báo transfer lỗi khi chưa gửi được phản hồi. Nhánh upload AI nguyên trạng.
- Bản ghi QA được giữ lại; cả bảy tài khoản QA từ phiên này đã khóa. Tên nằm trong `.integration-backups/20261212-004633/data-preservation.json` và log. File QA ở `server/.integration-backups/qa-files/`; giữ để metadata QA không trỏ tới tệp mất. Không đưa backup/tệp QA vào Git, không tự xóa.
- So hash xác nhận **42 bản ghi có sẵn ở 5 bảng có dữ liệu đều còn nguyên**. Các file AI riêng, cấu hình DB, Docker Compose, V4 và hai hàm AI dùng chung khớp byte với backup.

Log cuối: `.integration-backups/final-verification.log`; báo cáo JUnit ở `client/target/surefire-reports` và `server/target/surefire-reports`. Có một lần regression không kết nối được DB vì Docker Desktop đã dừng khi tiếp tục phiên; đã khởi động lại Docker và chạy lại thành công. Không dùng mã thoát DatabaseTest cũ để kết luận kết nối thành công.

### Chạy lại kiểm thử

```powershell
# Không ghi DB; cần V5 cho MilestoneReadOnlyTest
mvn test '-Dstudyconnect.test.mysql=true'

# Opt-in: tạo tài khoản/nội dung QA mới trên DB cấu hình hiện tại; giữ lại dữ liệu QA
mvn test '-Dstudyconnect.test.mysql=true' '-Dstudyconnect.test.e2e=true' '-Dstudyconnect.test.gui=true'
```

Không bật E2E một cách vô tình trên môi trường khác. Test GUI hiện dựng/chuyển/render trang bằng Swing, không phải checklist bấm đủ mọi nút với người dùng. Workflow hai TCP peer xác nhận giao thức/backend, chưa thay thế tương tác hai GUI Client. Không có kiểm thử nghe/nhìn hai thiết bị thật hoặc LAN/NAT. AI end-to-end chưa chạy. Tiếp theo là **M7: nghiệm thu tương tác GUI và thiết bị/LAN**, theo checklist bên dưới; nhóm học tập/tài liệu/lịch học và tiểu sử vẫn thiếu API như bản bàn giao.

## Lịch sử bàn giao ngày 11/12/2026

Các mục bên dưới giữ lại kết quả của máy bàn giao không có MySQL. Những nhãn “NOT RUN - MYSQL REQUIRED”, dùng stub webcam và yêu cầu chạy V5 bên dưới là **lịch sử**, không thay thế kết quả M6 phía trên. Checklist thủ công chưa đánh dấu tiếp tục áp dụng.

Tài liệu bàn giao cho chủ dự án để build, chạy và nghiệm thu trên máy chính có MySQL. Không chứa mật khẩu, token hay secret. Chi tiết từng milestone xem [IMPLEMENTATION_PROGRESS.md](IMPLEMENTATION_PROGRESS.md); tóm tắt thay đổi xem [CHANGELOG.md](CHANGELOG.md).

## 1. Nền và trạng thái Git

- Repository `DatrixDev/StudyConnect`, nhánh `main`, commit nền **`66237a1`**.
- **Chưa commit, chưa push.** Toàn bộ thay đổi nằm trong working tree (sửa + tệp mới chưa track). Chủ dự án tự xem `git diff` rồi commit.
- Không có `target/`, log, cấu hình cục bộ hay dữ liệu database trong thay đổi; `.gitignore` đã thêm `/server-data/config/` và `/server-data/logs/`.

## 2. Milestone và trạng thái

Nhãn: IMPLEMENTED · BUILD PASSED · UNIT TEST PASSED · NOT RUN - MYSQL REQUIRED · NOT RUN - HARDWARE REQUIRED · PENDING MANUAL QA · FAILED.

| Milestone | Nội dung | Trạng thái |
| --- | --- | --- |
| M1, M2 (Codex) | Giám sát mạng, vòng đời socket, phiên đăng nhập | Giữ nguyên, đã có trước |
| M3 — Phase A | Backend Server: cấu hình, nhật ký, DB timeout, migration V5, API hồ sơ/theo dõi/thông báo/bài viết/cuộc gọi, video relay, theo dõi truyền tệp | IMPLEMENTED, BUILD PASSED, UNIT TEST PASSED; ghi DB: NOT RUN - MYSQL REQUIRED |
| M4 — Phase B | 9 menu quản trị Server | IMPLEMENTED, BUILD PASSED, UNIT TEST PASSED; giao diện đã chạy thử không có MySQL; PENDING MANUAL QA với MySQL |
| M5 — Phase C | Client: kết nối lại, tin nhắn, hồ sơ/theo dõi/thông báo/bài viết, gọi video | IMPLEMENTED, BUILD PASSED, UNIT TEST PASSED; với Server+MySQL: NOT RUN - MYSQL REQUIRED; camera/micro: NOT RUN - HARDWARE REQUIRED; PENDING MANUAL QA |

## 3. Cấu hình

**Server** — tạo/sửa trong menu **Cài đặt Server**, lưu tại `server-data/config/server.properties` (tương đối với working directory, không commit):

| Khóa | Mặc định | Ghi chú |
| --- | --- | --- |
| `server.bind.host` | `0.0.0.0` | `127.0.0.1` nếu chỉ chạy một máy |
| `server.tcp.port` / `server.file.port` | 2006 / 2007 | Client nhận qua tham số dòng lệnh |
| `server.audio.udp.port` / `server.video.udp.port` | 50000 / 50001 | Client nhận qua `CallDTO`, không cần cấu hình |
| `server.tcp.max.clients` / `server.file.max.transfers` | 128 / 16 | |
| `server.tcp.idle.timeout.seconds` / `server.file.timeout.seconds` | 120 / 30 | |
| `server.session.timeout.minutes` | 720 | Áp dụng ngay khi lưu |
| `server.call.ring.timeout.seconds` | 45 | |
| `db.url`, `db.username` | lấy từ `database.properties` | |
| `db.connect.timeout.seconds` / `db.query.timeout.seconds` | 5 / 15 | |
| `storage.upload.dir` / `storage.avatar.dir` | `server-data/uploads/posts` / `.../avatars` | Đổi thư mục **không** di chuyển tệp cũ |
| `storage.max.image.mb` / `storage.max.document.mb` | 10 / 25 | |
| `log.memory.max.entries`, `log.file.dir`, `log.file.max.kb`, `log.file.count` | 5000, `server-data/logs`, 1024, 5 | |

Thay đổi cổng/bind có hiệu lực ở lần **Khởi động** tiếp theo; timeout phiên, DB và nhật ký áp dụng ngay.

**Biến môi trường** (chỉ ghi tên, không ghi giá trị):

- `STUDYCONNECT_DB_PASSWORD` — mật khẩu MySQL, ưu tiên hơn giá trị lưu trong file.
- `STUDYCONNECT_AI_INTERNAL_SECRET` — bắt buộc để AI HTTP (cổng 8081) khởi động; thiếu thì dịch vụ này báo lỗi, các dịch vụ khác vẫn chạy.
- `NEXORA_RAG_URL`, `NEXORA_RAG_AUTH_VALUE` — tích hợp n8n/RAG có sẵn, giữ nguyên.

**Client** — tham số: `[host] [cổng TCP] [cổng File]`, mặc định `localhost 2006 2007`.

## 4. Dependency mới

- Client: `com.github.sarxos:webcam-capture:0.3.12` (camera cho gọi video) và JUnit 5 (test scope), `maven-surefire-plugin 3.5.2`.
- Máy làm việc của phiên này **không có Internet cho Maven nên chưa tải `webcam-capture`**; client được biên dịch/test bằng một stub API cục bộ đặt ngoài repository (không đưa vào dự án). Trên máy chính chạy `mvn clean package` (có mạng) để Maven tự tải thư viện thật. Nếu `mvn -o` báo thiếu `webcam-capture`, bỏ `-o` lần đầu.
- Server không thêm dependency.

## 5. Migration

- Mới: `server/src/main/resources/db/migration/V5__follows_notifications_calls.sql` — chỉ `CREATE TABLE IF NOT EXISTS` cho `user_follows`, `notifications`, `call_history`; không sửa/xóa bảng cũ, không đụng bảng AI.
- `database.sql` đã gộp V5 cho DB mới.
- **Server không tự chạy migration.** Với DB có sẵn: sao lưu (`mysqldump`), rồi chạy V5 bằng công cụ MySQL của bạn. Không chạy lại V2 trên schema mới; V4 thuộc AI, giữ nguyên.
- Khi chưa chạy V5: theo dõi, thông báo và lịch sử cuộc gọi báo lỗi DB (hiển thị thông báo lỗi, không có dữ liệu giả); các chức năng cũ vẫn chạy.

## 6. Thứ tự khởi động

1. MySQL (ví dụ `docker compose up -d mysql`, cổng host 3308). **Không dùng `docker compose down -v`.**
2. (Tùy chọn) đặt `STUDYCONNECT_DB_PASSWORD`, `STUDYCONNECT_AI_INTERNAL_SECRET` trong môi trường chạy Server.
3. Chạy `com.studyconnect.server.ServerApplication` (working directory = thư mục gốc repo).
4. Menu **Cài đặt Server** → kiểm tra/sửa DB → **Kiểm tra kết nối database** → **Lưu cấu hình**.
5. Menu **Tổng quan hệ thống** → **Khởi động**. Dải dịch vụ phải hiện TCP, File, UDP thoại, UDP video, MySQL màu xanh (AI HTTP xanh nếu đã có secret).
6. (Tùy chọn) n8n/FastAPI cho Nexora AI như trước.
7. Chạy Client: `ClientApplication [host] [cổng TCP] [cổng File]`.

## 7. Build và kiểm thử

```powershell
mvn clean package
mvn test
mvn test '-Dstudyconnect.test.mysql=true'
```

Lệnh thứ ba bật 3 test MySQL chỉ đọc (cần DB đang chạy). Báo cáo: `server/target/surefire-reports`, `client/target/surefire-reports`.

## 8. MySQL

- Cấu hình mặc định: `localhost:3308`, database `studyconnect`, user lấy từ `database.properties`. Mật khẩu nhập trong **Cài đặt Server** (không bao giờ hiển thị lại) hoặc qua `STUDYCONNECT_DB_PASSWORD`.
- Phiên này **không kết nối MySQL, không chạy migration, không tạo/xóa DB**. Mọi luồng ghi DB mới (theo dõi, thông báo, sửa/xóa bài viết, đổi mật khẩu, ảnh đại diện, lịch sử cuộc gọi, kiểm duyệt): **NOT RUN - MYSQL REQUIRED**.

## 9. Kiểm thử nhiều Client, LAN, micro, camera

- Nhiều Client một máy: mở nhiều tiến trình Client (IDE: bật "Allow multiple instances"), đăng nhập tài khoản khác nhau.
- LAN: Server `server.bind.host=0.0.0.0`; Dashboard hiển thị IP LAN (bỏ qua card ảo VirtualBox/VMware/Hyper-V). Mở firewall: TCP 2006, 2007; UDP 50000, 50001. Client: `ClientApplication <IP_LAN_SERVER>`.
- Micro/camera: cần hai máy (hoặc hai thiết bị) có micro/camera thật. **NOT RUN - HARDWARE REQUIRED.** Kiểm tra: gọi thoại hai chiều; gọi video thấy hình hai phía; tắt/bật camera; một bên không có camera vẫn gọi được; cúp máy giải phóng camera; không nghe/nhìn thấy sau khi kết thúc.

## 10. Checklist 9 menu Server (PENDING MANUAL QA với MySQL)

- [ ] **Tổng quan hệ thống**: Khởi động/Dừng; chip dịch vụ đúng màu; số liệu thật (không có DB → `--`); bảng client đang kết nối; CPU/RAM; nhật ký.
- [ ] **Giám sát mạng (TCP/UDP)**: TCP hiển thị user/IP/request/byte/hoạt động cuối/phiên hết hạn; ngắt kết nối đã chọn; UDP thoại/video packet, byte, B/s; File Server.
- [ ] **Quản lý người dùng**: tab Tài khoản (tìm, lọc trạng thái/vai trò, xem chi tiết, khóa → Client bị đăng xuất kèm lý do, mở khóa, đổi vai trò); tab Theo dõi.
- [ ] **Quản lý nội dung**: Bài viết/Bình luận (ẩn, khôi phục, xóa mềm có xác nhận → Client cập nhật ngay, tác giả nhận thông báo); Lượt thích.
- [ ] **Quản lý giao tiếp**: Tin nhắn (chỉ metadata); Gọi thoại/Gọi video (đang diễn ra, kết thúc cuộc gọi; lịch sử lọc theo kết quả).
- [ ] **Quản lý tệp**: Danh sách tệp (lọc loại/trạng thái/vị trí, có/không có trên đĩa; không có nút xóa); Phiên truyền tải (tiến độ, trạng thái).
- [ ] **Quản lý Nexora AI** (chỉ đọc): Tổng quan, Yêu cầu AI, Tài liệu, Dịch vụ (kiểm tra kết nối socket tới n8n, MySQL), Nhật ký AI. Không có thao tác sửa.
- [ ] **Nhật ký hệ thống**: lọc nhóm/mức/thời gian, tìm kiếm, xuất file, xóa bộ nhớ; file xoay vòng trong `server-data/logs`.
- [ ] **Cài đặt Server**: kiểm tra hợp lệ, lưu/tải lại, kiểm tra DB, mật khẩu không hiển thị lại.
- [ ] Đóng cửa sổ khi Server đang chạy/đang khởi động: dịch vụ dừng sạch, tiến trình thoát.

## 11. Client

| Nhóm | Đã có | Trạng thái |
| --- | --- | --- |
| Tài khoản | Đăng ký, đăng nhập (tự kết nối lại nếu mất), đăng xuất (thanh trên cùng), sửa tên/email, đổi mật khẩu (đăng xuất phiên khác), ảnh đại diện PNG/JPG/GIF ≤ 5 MB có tiến độ, hết phiên/bị khóa → về đăng nhập kèm lý do | IMPLEMENTED; NOT RUN - MYSQL REQUIRED |
| Theo dõi | Theo dõi/bỏ theo dõi, danh sách người theo dõi/đang theo dõi, tìm người dùng, cập nhật trực tiếp | IMPLEMENTED; NOT RUN - MYSQL REQUIRED |
| Bài viết | Tạo/sửa/xóa (tác giả; quản trị viên xóa), bình luận, xóa bình luận, thích, đính kèm có tiến độ, bài bị ẩn/xóa biến mất ngay, hộp bình luận bị khóa khi bài bị gỡ | IMPLEMENTED; NOT RUN - MYSQL REQUIRED |
| Tin nhắn | Gửi/nhận, lịch sử, trạng thái gửi/nhận/xem, bấm tin lỗi để gửi lại (không trùng), đồng bộ lại sau kết nối lại, emoji | IMPLEMENTED; NOT RUN - MYSQL REQUIRED |
| Gọi thoại/video | Camera thật, xem trước, bật/tắt mic/camera, thiếu thiết bị vẫn gọi, cổng từ Server, lịch sử cuộc gọi (nút ở trang Tin nhắn) | IMPLEMENTED, UNIT TEST PASSED (truyền/ghép khung); NOT RUN - HARDWARE REQUIRED |
| Thông báo | Chuông có số chưa đọc, danh sách, đánh dấu đã đọc, nhận trực tiếp, bấm để mở bài/người | IMPLEMENTED; NOT RUN - MYSQL REQUIRED |
| Kết nối lại | PING 20 giây, kết nối lại 1–30 giây, khôi phục phiên, tải lại dữ liệu, cuộc gọi đang diễn ra kết thúc khi mất kết nối | IMPLEMENTED, UNIT TEST PASSED (server giả) |

Không còn nút trang trí hay dữ liệu giả; trang Nhóm học tập và Tài liệu ghi rõ Server chưa hỗ trợ. Giao diện AI Client không bị sửa.

**Checklist Client (PENDING MANUAL QA)**

- [ ] Đăng ký → đăng nhập → đăng xuất → đăng nhập lại (cùng tiến trình).
- [ ] Sai mật khẩu, tài khoản bị khóa: thông báo đúng.
- [ ] Khóa tài khoản từ Server khi Client đang mở: Client về đăng nhập kèm lý do.
- [ ] Tắt Server khi Client đang mở: tiêu đề báo mất kết nối; bật lại Server: Client tự kết nối, dữ liệu tải lại, không bị nhân đôi tin nhắn/bài viết.
- [ ] Sửa hồ sơ, đổi mật khẩu (phiên trên Client khác bị đăng xuất), đổi ảnh đại diện.
- [ ] Theo dõi/bỏ theo dõi giữa hai tài khoản; danh sách và số đếm cập nhật; thông báo đến.
- [ ] Tạo bài có ảnh/tài liệu (tiến độ), sửa, xóa; bình luận, xóa bình luận; thích.
- [ ] Quản trị viên ẩn/xóa bài trên Server: bài biến mất trên Client ngay.
- [ ] Tin nhắn hai chiều, trạng thái đã xem; ngắt mạng khi gửi → tin lỗi → bấm gửi lại.
- [ ] Tải tệp đính kèm về (hộp thoại lưu, tiến độ).
- [ ] Gọi thoại, gọi video hai chiều (hai máy có thiết bị), từ chối, nhỡ, kết thúc; lịch sử cuộc gọi.

## 12. Kết quả build/test của phiên này

| Lệnh | Kết quả |
| --- | --- |
| `mvn -o clean test` (common, client, server; client dùng stub API `webcam-capture` cục bộ ngoài repo) | BUILD SUCCESS — Server **49 test, 0 lỗi, 3 bỏ qua**; Client **47 test, 0 lỗi** |
| `mvn -o package -pl common,server -DskipTests` | BUILD SUCCESS |
| Package Client (`jar-with-dependencies`) | NOT RUN — cache offline thiếu `maven-assembly-plugin` và thư viện webcam thật |
| 3 test MySQL (`-Dstudyconnect.test.mysql=true`) | NOT RUN - MYSQL REQUIRED |
| Chạy giao diện Server (9 trang, Khởi động/Dừng) | Đã chạy, không có MySQL |
| Giao diện Client (bảng tin, hồ sơ, thông báo, tin nhắn, cửa sổ gọi) | Render/chụp kiểm tra, không có Server thật |
| Hai Client + Server + MySQL, LAN, camera/micro | NOT RUN - MYSQL REQUIRED / NOT RUN - HARDWARE REQUIRED |

Test mới của phiên: Server — ServerConfig, ServerLog, RequestStatistics, VideoRelayServer, CallService, FileTransferTracking, DataTablePanel, FrameData; Client — ConnectionMonitor, VideoFrameAssembler, VideoTransport, CallHistoryDialog, FileTransferClient, AvatarService, PostFeed, NotificationText. Không bỏ, tắt hay sửa assertion của test cũ.

`git diff --check` (bỏ qua CR của các tệp vốn lưu CRLF trong repo): sạch. Các tệp vốn CRLF được giữ CRLF để diff chỉ chứa thay đổi thật.

## 13. Lỗi đã biết và giới hạn

- `PostDAO.canUseAccessAttachment` có SQL viết sai (`SLECT`) nhưng không được gọi ở đâu; giữ nguyên, nên xóa hoặc sửa khi dọn mã.
- Đổi thư mục upload/avatar không di chuyển tệp cũ; trang Quản lý tệp sẽ báo "không có trên đĩa".
- Ảnh đại diện cũ không bị xóa khi đổi ảnh (chủ ý: không tự xóa tệp người dùng).
- Thống kê yêu cầu AI chỉ giữ 500 yêu cầu gần nhất trong bộ nhớ, mất khi tắt Server; chi phí/token AI "Không hỗ trợ".
- UDP chưa có sequence/ack nên không đo tỉ lệ mất gói.
- Relay UDP nhận diện hai bên theo địa chỉ IP:cổng của gói đầu tiên (gói media không mang user ID). Nếu địa chỉ UDP của một bên đổi giữa cuộc gọi (đổi mạng/NAT), gói của bên đó bị bỏ tới hết cuộc gọi → cần gọi lại. Chỉ IP của hai người trong cuộc gọi mới được nhận.
- Kết nối lại rất nhanh có thể khiến Server chưa thấy người dùng offline nên chưa kết thúc cuộc gọi; Client tự gửi kết thúc cuộc gọi sau khi kết nối lại.
- Client build offline cần thư viện `webcam-capture` đã tải về (mục 4).
- Đổi ảnh đại diện chưa phát sự kiện cho người khác; họ thấy ảnh mới sau khi tải lại.
- Khi quản trị viên khôi phục bài viết, sự kiện `POST_UPDATED` mang `liked=false` cho mọi người; Client tự tải lại bài để lấy đúng trạng thái.
- File Server từ chối upload sau khi đọc header mà không đọc hết phần còn lại; với tệp lớn Client có thể thấy "connection reset" thay vì thông báo của Server (Client đã kiểm tra kích thước/định dạng trước khi gửi).
- `UserDTO` chưa có tiểu sử; Server chưa có API nhóm học tập, tài liệu, lịch học (Client hiển thị trạng thái chưa hỗ trợ).
- `ScheduleItem.java`, `MiniChatPanel.java` (Client) không còn được dùng; giữ lại, có thể xóa khi dọn mã.

## 14. Việc tiếp theo đề xuất

1. Chạy V5 trên DB phát triển (sau khi sao lưu), chạy `mvn test '-Dstudyconnect.test.mysql=true'`.
2. Đi hết checklist mục 10 và 11 với hai tài khoản trên hai Client.
3. Thử gọi thoại/video thật giữa hai máy trong LAN.
4. Commit theo nhóm (Server backend, Server UI, Client) sau khi xem diff.
