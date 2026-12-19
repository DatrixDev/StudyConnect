# Rà soát bảo mật (GĐ7, spec §29–§33)

Phạm vi rà soát gồm: TCP, UDP, File Server, HTTP nội bộ, webhook n8n, Ollama, Qdrant, MySQL, Docker, VPS và CI/CD.

Mọi phát hiện dưới đây đều lấy từ **mã nguồn và tệp cấu hình trong repo**. Chưa đăng nhập VPS hay máy AI, nên những gì chỉ kiểm được trên máy thật (firewall, cổng đang mở, phiên bản Docker) đều được ghi là *cần kiểm tra*. Không có bằng chứng nào cho thấy hệ thống đã bị xâm nhập, và tài liệu này không giả định điều đó.

Mức độ dùng thang của Trung tâm bảo mật: Nghiêm trọng / Cao / Trung bình / Thấp / Thông tin.

## Tóm tắt

| # | Phát hiện | Mức | Trạng thái |
| --- | --- | --- | --- |
| 1 | MySQL trong `docker-compose.yml` để root **không mật khẩu** và publish `3308` trên mọi địa chỉ | Nghiêm trọng nếu VPS không chặn 3308 | **Cần chủ dự án xử lý**. Đã có mẫu an toàn |
| 2 | TCP 2006 / File 2007 truyền mật khẩu và token dạng rõ | Cao | **Đã có TLS** (off/optional/required); chờ bật |
| 3 | Media UDP chỉ xác thực bằng callId, không mã hóa, không chống replay | Trung bình | **Đã sửa** (AES-256-GCM, chống replay) cho Client mới |
| 4 | Tệp đính kèm bài viết và ảnh đại diện không kiểm nội dung thật (chỉ kiểm phần mở rộng) | Trung bình | **Đã sửa** |
| 5 | Tệp Office có macro, ActiveX, zip bomb, đường dẫn lạ không bị chặn | Trung bình | **Đã sửa** |
| 6 | Không giới hạn số kết nối TCP/File theo IP | Trung bình | **Đã sửa** |
| 7 | HTTP nội bộ cho n8n mặc định bind `0.0.0.0:8081` | Trung bình | Có secret; cần bind IP Tailscale |
| 8 | Thao tác quản trị nhạy cảm không yêu cầu xác thực lại | Trung bình | **Đã sửa** cho khôi phục dữ liệu |
| 9 | Không có sao lưu / khôi phục có kiểm chứng | Cao | **Đã làm** (xem `BACKUP_RESTORE.md`) |
| 10 | GUI Server chưa có MFA/TOTP | Thấp | Chưa làm; lý do ở dưới |
| 11 | Push `main` tự deploy VPS | Thông tin | Cần bảo vệ nhánh |
| 12 | Bản sao lưu chứa dữ liệu cá nhân và không mã hóa | Thấp | Dùng thư mục có kiểm soát truy cập |

## Chi tiết

### 1. MySQL không mật khẩu, mở cổng ra mọi địa chỉ — Nghiêm trọng (cần kiểm tra)

Bằng chứng:

- `docker-compose.yml` ở gốc repo có `MYSQL_ALLOW_EMPTY_PASSWORD: "yes"` và `ports: "3308:3306"`. Docker publish cổng này trên mọi địa chỉ và **bỏ qua quy tắc ufw**.
- `server/src/main/resources/database.properties` có `db.username=root` và mật khẩu rỗng.

Nếu cổng 3308 của VPS truy cập được từ Internet, bất kỳ ai cũng đọc và ghi được toàn bộ database.

Kiểm tra trên VPS (chủ dự án tự làm):

```bash
ss -ltnp | grep 3308                     # 0.0.0.0:3308 nghĩa là đang mở mọi địa chỉ
sudo iptables -L DOCKER-USER -n          # ufw không chặn được cổng Docker publish
```

Khắc phục: **chưa tự làm**, vì đổi mật khẩu có thể làm Server mất đăng nhập database. Các bước:

1. Tạo bản sao lưu ở trang Sao lưu & khôi phục, rồi khôi phục thử.
2. Đổi mật khẩu và tạo tài khoản riêng cho ứng dụng:
   ```sql
   ALTER USER 'root'@'%' IDENTIFIED BY '<mạnh>';
   ALTER USER 'root'@'localhost' IDENTIFIED BY '<mạnh>';
   CREATE USER 'studyconnect'@'%' IDENTIFIED BY '<mạnh>';
   GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, DROP, REFERENCES, TRIGGER, CREATE VIEW, SHOW VIEW
     ON studyconnect.* TO 'studyconnect'@'%';
   ```
3. Đặt `db.username=studyconnect` trong `server.properties` và `STUDYCONNECT_DB_PASSWORD` trong `server.env`.
4. Khởi động lại Server và kiểm tra đăng nhập.
5. Dùng mẫu `deploy/vps/mysql-compose.example.yml` để chỉ bind `127.0.0.1:3308`, rồi recreate container. Volume là external nên không mất dữ liệu. Không dùng `down -v`.

### 2. TCP và File Server truyền dạng rõ — Cao (đã có cách khắc phục)

Trước GĐ7, `LOGIN` gửi mật khẩu và mọi request gửi token phiên qua TCP thuần tới VPS.

GĐ7 thêm TLS ngay trên **cổng cũ** (`ServerTls`). Server đọc byte đầu tiên: `0x16` là bắt tay TLS, còn khung giao thức cũ bắt đầu bằng `0x00`.

- `server.tls.mode=off` là mặc định: hành vi như cũ.
- `optional`: nhận cả Client đã bật TLS lẫn Client cũ. Dùng trong thời gian chuyển đổi.
- `required`: chỉ nhận TLS. Nếu keystore lỗi, Server **dừng khởi động** chứ không lùi về dạng rõ.

Chỉ dùng TLS 1.3/1.2 với bộ mã mặc định của JDK; không tự viết thuật toán. Client không có chế độ "tin mọi chứng chỉ":

- `STUDYCONNECT_TLS_PIN`: ghim SHA-256 của chứng chỉ tự ký. Chứng chỉ phải khớp đúng và còn hạn.
- Truststore PKCS12: có kiểm tên máy.
- Kho CA của Java: có kiểm tên máy.

Các bước bật (chủ dự án tự làm):

1. Tạo keystore trên VPS:
   ```bash
   keytool -genkeypair -alias studyconnect -keyalg EC -groupname secp256r1 -validity 825 \
     -dname "CN=<tên miền hoặc IP>" -ext "SAN=ip:<IP VPS>,dns:<tên miền>" \
     -storetype PKCS12 -keystore /opt/studyconnect/shared/tls/server.p12
   chmod 600 /opt/studyconnect/shared/tls/server.p12
   ```
2. Đặt `STUDYCONNECT_TLS_KEYSTORE` và `STUDYCONNECT_TLS_KEYSTORE_PASSWORD` trong `server.env`, đặt `server.tls.mode=optional`, rồi khởi động lại.
3. Lấy dấu vân tay SHA-256 ở **Trung tâm bảo mật → Tổng quan**. Phát hành Client với `STUDYCONNECT_TLS=on` và `STUDYCONNECT_TLS_PIN=<dấu vân tay>`.
4. Khi mọi Client đã cập nhật, chuyển sang `server.tls.mode=required`.

Test:

- `ServerTlsTest`: Client TLS và Client cũ cùng cổng, `required` từ chối dạng rõ, keystore sai.
- `ClientTlsTest`: ghim đúng/sai, truststore kiểm tên máy, chứng chỉ tự ký không qua kho CA.

### 3. Media UDP không mã hóa — Trung bình (đã sửa cho Client mới)

Trước GĐ7, gọi 1–1 chỉ dùng callId UUID làm thẻ trong `MediaPacket`, còn gọi nhóm dùng `GroupMediaPacket` có số thứ tự nhưng không có MAC. Ai bắt được gói trên đường truyền có thể nghe hoặc xem nội dung, và gửi lại gói (replay) trong lúc cuộc gọi còn mở.

GĐ7 thêm mã hóa đầu-cuối giữa các Client (`MediaCrypto`, AES-256-GCM của JDK):

- **Khóa:** Server tạo khóa 32 byte ngẫu nhiên cho mỗi cuộc gọi và gửi qua TCP, chỉ cho người tham gia:
  - gọi 1–1: trong phản hồi/sự kiện lúc chấp nhận cuộc gọi;
  - gọi nhóm: trong phản hồi riêng khi bắt đầu hoặc tham gia. Sự kiện phát cho cả nhóm không chứa khóa.

  Khóa không được lưu vào database, lịch sử cuộc gọi hay trang quản trị.
- **Định dạng gói:** phần relay cần đọc vẫn ở dạng rõ, gồm callId (gọi 1–1) và header cùng phần đầu mảnh video (gọi nhóm). Phần này được xác thực bằng AAD cùng với kênh, nên:
  - không sửa được header;
  - không đem gói thoại sang kênh video được;
  - với gọi nhóm, không gán được gói của người này cho người khác. AAD dùng userId người gửi, chính là giá trị relay ghi vào header.

  Nội dung âm thanh và hình ảnh được mã hóa. Relay không có khóa và vẫn chỉ chuyển tiếp.
- **Nonce:** 4 byte ngẫu nhiên của mỗi luồng gửi + bộ đếm 8 byte. Nonce không lặp kể cả khi một người rời rồi vào lại cuộc gọi.
- **Chống replay:** cửa sổ trượt 1024 gói cho mỗi luồng gửi. Gói trùng hoặc quá cũ bị bỏ. Số thứ tự chỉ được ghi nhận sau khi tag hợp lệ.
- **Tương thích:** giao thức lên **v4** (`VERSION_MEDIA_CRYPTO`). Server chỉ cấp khóa khi:
  - gọi 1–1: **mọi** kết nối đang mở của cả hai người đều là v4;
  - gọi nhóm: người bắt đầu dùng v4.

  Nếu không, cuộc gọi chạy dạng rõ như trước. Client cũ xin vào cuộc gọi nhóm đã mã hóa sẽ được báo cần cập nhật. Khi cuộc gọi có khóa, Client bỏ mọi gói dạng rõ, nên không chèn được âm thanh hay hình giả vào cuộc gọi.

Giới hạn:

- Khi `server.tls.mode=off`, khóa đi dạng rõ trên TCP. Người nghe lén được cả TCP lẫn UDP vẫn giải mã được. Chỉ khi bật TLS (mục 2), media mới được bảo vệ trọn vẹn.
- Trong cuộc gọi nhóm, mọi thành viên dùng chung một khóa. Vì vậy một thành viên có thể giả gói của thành viên khác, nhưng người ngoài thì không.
- Gói giữ kết nối không mang nội dung nên không mã hóa.
- Mỗi gói video tốn thêm 28 byte. Mảnh video nhóm giảm từ 1200 xuống 1172 byte để vẫn vừa giới hạn của relay.

Đã kiểm bằng test đơn vị và test gửi hình thật qua UDP loopback (xem mục Test trong `IMPLEMENTATION_PROGRESS.md`). **Chưa thử gọi thật giữa nhiều máy.**

### 4–5. Kiểm nội dung tệp tải lên — đã sửa

| Trước | Sau |
| --- | --- |
| `UPLOAD_POST_ATTACHMENT` và `UPLOAD_AVATAR` chỉ kiểm phần mở rộng. Tệp `.png` chứa chương trình vẫn được nhận | Mọi đường upload đều kiểm **chữ ký tệp** (`DocumentTransferHandler.verifyContent`). Thư viện tài liệu và tệp gửi Nexora đã có kiểm này từ trước |

Gói Office (docx/xlsx/pptx) giờ bị từ chối khi:

- Có `vbaProject.bin`, `vbaData.xml` hoặc thư mục `activeX/`.
- Tổng dung lượng giải nén khai báo vượt 512 MB, hoặc một mục lớn hơn 1 MB có tỉ lệ nén trên 200 (dấu hiệu zip bomb).
- Tên mục có `..`, `\`, `:` hoặc bắt đầu bằng `/`.

Tệp Office cũ (doc/xls) bị từ chối khi chứa stream `_VBA_PROJECT`.

Giới hạn: macro của tệp `.ppt` cũ nằm trong stream nén của PowerPoint, nên cách tìm tên stream này không phát hiện được.

Tệp luôn được lưu bằng tên nội bộ (UUID), không bao giờ được thực thi. Mỗi lần từ chối được ghi sự kiện `UPLOAD_REJECTED`.

ClamAV: chưa tích hợp, vì cần thêm dịch vụ và cơ sở dữ liệu virus cập nhật hằng ngày. Spec ghi là tùy chọn.

### 6. Giới hạn kết nối theo IP — đã sửa

`ConnectionGuard` áp dụng cho TCP Server và File Server:

- `server.tcp.max.connections.per.ip`: mặc định 32 kết nối đồng thời mỗi IP.
- `server.tcp.connections.per.minute.per.ip`: mặc định 120 kết nối mới mỗi phút mỗi IP.

Kết nối bị từ chối được ghi sự kiện `CONNECTION_LIMITED` (TCP) hoặc `FILE_CONNECTION_REJECTED`, mức Trung bình, gộp tối đa một sự kiện mỗi phút cho mỗi IP. Trung tâm bảo mật hiện các IP này ở tab *IP & tài khoản bị chặn*.

Các giới hạn đã có từ trước:

- Kích thước khung 16 MB.
- Timeout nhàn rỗi.
- Số Client tối đa.
- Chống dò mật khẩu: 5 lần sai cho mỗi cặp IP + tài khoản, hoặc 20 lần cho mỗi IP, trong 15 phút thì chặn 15 phút.

### 7. HTTP nội bộ cho n8n — Trung bình (cần cấu hình)

`ai.http.bind.host` mặc định là `0.0.0.0`, giữ như cũ để không làm gián đoạn n8n. Lớp bảo vệ hiện có:

- Mọi endpoint, trừ `/health`, đều cần header `X-StudyConnect-Internal-Secret`, so sánh thời gian hằng.
- Tải tệp còn cần grant riêng cho đúng câu hỏi hoặc tài liệu.
- Từ GĐ7, khi đang bảo trì thì trả 503.

Việc chủ dự án cần làm:

- Đặt `ai.http.bind.host=<IP Tailscale của VPS>`.
- Đổi `STUDYCONNECT_AI_INTERNAL_SECRET` thành chuỗi ngẫu nhiên dài, dùng cùng giá trị trong Credential của n8n.

### 8. Xác thực lại cho thao tác nhạy cảm — đã sửa cho khôi phục

`AdminConsoleService.confirmPassword` bắt nhập lại mật khẩu của chính tài khoản đang đăng nhập GUI Server trước khi khôi phục dữ liệu:

- Ghi audit `ADMIN_REAUTH`, thành công hoặc bị từ chối.
- Lần nhập sai được tính vào bộ chống dò mật khẩu.

Các thao tác phân quyền đã kiểm quyền lại từ database ở mỗi lần thực hiện từ GĐ1.

### 9. Sao lưu và khôi phục — đã làm

Xem `docs/BACKUP_RESTORE.md`: snapshot nhất quán, manifest SHA-256, khôi phục thử vào database riêng, rollback, chế độ bảo trì.

### 10. MFA/TOTP cho GUI Server — Thấp (chưa làm)

GUI Server chạy trong phiên desktop trên VPS. Người dùng phải qua SSH hoặc remote desktop trước, rồi mới đăng nhập quản trị. Hiện đã có:

- Phiên quản trị có hạn.
- Kiểm quyền lại ở mỗi thao tác.
- Chống dò mật khẩu.
- Xác thực lại khi khôi phục.

TOTP cần thêm bảng bí mật đã mã hóa, mã khôi phục, và giao diện đăng ký. Spec ghi "nếu phù hợp", nên việc này được đề xuất làm sau, khi GUI quản trị được truy cập từ xa trực tiếp.

### 11. CI/CD — Thông tin

`.github/workflows` deploy VPS khi push `main`. `deploy/ci-deploy.sh` lấy khóa SSH và `known_hosts` từ GitHub Secrets, dùng thư mục tạm và xóa khi kết thúc, có kiểm `known_hosts`.

Đề xuất: bật bảo vệ nhánh `main` (cần review, cần CI xanh) để một lần push nhầm không deploy production.

### 12. Bản sao lưu chứa dữ liệu cá nhân — Thấp

- Bí mật đã được che hoặc loại khỏi bản sao lưu.
- Thư mục sao lưu có quyền `0700`, và service đã chạy với `UMask=0077`.
- Tệp zip không mã hóa, vì chưa thêm thư viện mã hóa (spec: không thêm dependency không cần thiết).

Thư mục ngoài máy chủ phải là ổ mã hóa hoặc chia sẻ mạng có kiểm soát truy cập.

## Đã kiểm, không phát hiện vấn đề

- Mật khẩu băm bằng PBKDF2-SHA256 120.000 vòng, có salt; không lưu dạng rõ.
- Không tìm thấy log nào ghi mật khẩu hay token: đã grep các lời gọi log, println, serverLog và adminLog.
- SQL dùng `PreparedStatement`. Tìm kiếm sự kiện bảo mật mới dùng `LIKE ?`, có thoát `%`, `_` và `\`.
- Tải tệp kiểm quyền theo người dùng và tài liệu (chống IDOR). Đường dẫn lưu tệp được kiểm nằm trong thư mục gốc (chống path traversal).
- Audit log chỉ ghi thêm. Không có chức năng sửa hay xóa audit log.

## Trung tâm bảo mật (spec §33)

Trang **Trung tâm bảo mật** trên GUI Server cần `SECURITY_VIEW`; gỡ chặn cần thêm `SECURITY_MANAGE`.

| Tab | Nội dung |
| --- | --- |
| Tổng quan | Số liệu theo khoảng 1 giờ – 30 ngày: đăng nhập thất bại, bị chặn do dò mật khẩu, yêu cầu bị từ chối quyền, upload bị từ chối, kết nối bất thường, cấp quyền quản trị, thay đổi vai trò, thao tác quản trị, tài khoản bị khóa, IP đang bị chặn, phân bố theo mức độ. Trạng thái TLS (chế độ, hạn chứng chỉ, dấu vân tay), giới hạn kết nối, sao lưu, bảo trì. Cảnh báo: TLS tắt hoặc lỗi, chứng chỉ sắp hết hạn, không có hoặc có bản sao lưu cũ, chưa khôi phục thử, sao lưu lỗi, đang bảo trì, phát hiện mức Cao trở lên |
| Sự kiện bảo mật | Tìm **phía Server** theo chữ (loại, tài khoản, IP, chi tiết), khoảng thời gian, mức độ INFO / LOW / MEDIUM / HIGH / CRITICAL |
| IP & tài khoản bị chặn | Lấy trực tiếp từ bộ chống dò mật khẩu và giới hạn kết nối của Server đang chạy. Có nút **Gỡ chặn**, ghi audit `SECURITY_UNBLOCK` |
| Phân tích bảo mật | Phát hiện theo luật và báo cáo Nexora (GĐ6), chuyển từ trang Nhật ký kiểm toán sang đây |

Trang không hiển thị mật khẩu, token hay khóa API. Chi tiết sự kiện chỉ gồm tài khoản, IP và mô tả do Server ghi.
