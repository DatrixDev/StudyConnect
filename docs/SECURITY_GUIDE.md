# Hướng dẫn vận hành bảo mật

Tài liệu cho người vận hành Server và máy AI: cấu hình, kiểm tra và bảo trì các lớp bảo vệ đang có trong mã.
Mọi khóa, biến môi trường và giá trị mặc định dưới đây lấy từ mã nguồn (`ServerConfig.defaults()` và các lớp được nêu tên).

Không lặp lại các tài liệu sau:

| Nội dung | Tài liệu |
|---|---|
| Kết quả rà soát bảo mật: 12 phát hiện, mức độ, bằng chứng | [SECURITY_AUDIT.md](SECURITY_AUDIT.md) |
| Vai trò, quyền, SUPER_ADMIN đầu tiên, nội dung audit log | [RBAC_GUIDE.md](RBAC_GUIDE.md) |
| Sao lưu, khôi phục, chế độ bảo trì | [BACKUP_RESTORE.md](BACKUP_RESTORE.md) |
| Cổng, toàn bộ biến môi trường, thứ tự triển khai, xử lý lỗi | [DEPLOYMENT_GUIDE.md](DEPLOYMENT_GUIDE.md) |
| Sơ đồ thành phần và luồng dữ liệu | [ARCHITECTURE.md](ARCHITECTURE.md) |
| Nguyên tắc AI, luật phát hiện bất thường | [AI_ADMIN_GUIDE.md](AI_ADMIN_GUIDE.md) |

## 1. Cấu hình ở đâu và khi nào có hiệu lực

| Nơi | Chứa gì | Ghi chú |
|---|---|---|
| `server-data/config/server.properties` | Khóa cấu hình không bí mật | Sửa ở trang **Cài đặt Server** hoặc sửa tệp. Thư mục `/server-data/config/` đã có trong `.gitignore` |
| `/opt/studyconnect/shared/server.env` | Bí mật, URL máy AI | EnvironmentFile của `studyconnect-admin.service`, quyền `600`, không dùng `export`. Mẫu: `deploy/vps/server.env.example` |
| `/opt/studyconnect/shared/database.properties` | `db.url`, `db.username` mặc định | Đứng đầu classpath trên VPS, bản trong JAR bị loại khi đóng gói. Không ghi mật khẩu vào đây |
| `deploy/ai-stack/.env`, `n8n/.env` | Biến của máy AI | Không commit. Mẫu: `.env.example` cùng thư mục |
| Credential trong n8n | Secret webhook, secret nội bộ, khóa Qdrant/extractor | JSON workflow v3 không gắn credential nào |

Thứ tự ưu tiên: **biến môi trường > `server.properties` > mặc định trong mã**. Mật khẩu và khóa API chỉ đọc từ biến
môi trường; ngoại lệ duy nhất là `db.password`, xem mục 7.

Thời điểm có hiệu lực:

- Biến môi trường chỉ được đọc khi tiến trình Java khởi động: sửa `server.env` xong phải khởi động lại service
  (lệnh ở [CICD_SETUP.md](CICD_SETUP.md) §6).
- TLS, giới hạn kết nối và HTTP nội bộ cho AI được tạo khi bấm **Khởi động**: sau khi đổi, bấm **Dừng** rồi **Khởi động**.
- `server.tls.mode`, `server.tcp.max.connections.per.ip`, `server.tcp.connections.per.minute.per.ip` và các khóa `backup.*`
  không có trên trang Cài đặt Server, phải sửa trong tệp. Sau khi sửa tệp, bấm **Tải lại từ file** trước khi bấm
  **Lưu cấu hình**. Nút này ghi lại toàn bộ cấu hình đang nằm trong bộ nhớ, nên sẽ đè thay đổi chưa được tải lại.

## 2. Tài khoản và phiên đăng nhập

### Mật khẩu

| Mục | Giá trị trong mã |
|---|---|
| Thuật toán | PBKDF2WithHmacSHA256, 120.000 vòng, salt 16 byte ngẫu nhiên, khóa 256 bit (`PasswordUtils`) |
| Lưu trữ | Cột `users.password_hash`, dạng `<số vòng>:<salt base64>:<hash base64>`; so sánh thời gian hằng |
| Độ dài | 6–256 ký tự, khi đăng ký và khi đổi mật khẩu |
| Đổi mật khẩu | Phải nhập mật khẩu hiện tại; mọi phiên khác của tài khoản bị hủy |

Kiểm tra (chỉ đọc): `SELECT id, SUBSTRING_INDEX(password_hash, ':', 1) FROM users LIMIT 5;` phải trả `120000`.

### Chống dò mật khẩu

`LoginRateLimiter` đếm lần sai theo cửa sổ trượt 15 phút, lưu trong bộ nhớ:

| Bộ đếm | Ngưỡng | Khi vượt |
|---|---|---|
| IP + tài khoản | 5 lần sai | Chặn 15 phút |
| IP | 20 lần sai | Chặn 15 phút |
| Tài khoản | 50 lần sai | Chặn 15 phút |
| Đăng ký từ một IP | 5 lần trong 1 giờ | Từ chối đăng ký |

- Đăng nhập đúng chỉ xóa bộ đếm IP + tài khoản, không xóa bộ đếm IP.
- Đăng nhập quản trị trên GUI Server và lần nhập lại mật khẩu trước khi khôi phục dùng chung bộ đếm này.
- Ngưỡng là hằng số trong mã, không có khóa cấu hình. Bộ đếm mất khi khởi động lại Server.
- Nhiều người dùng sau một NAT (phòng máy) chia chung bộ đếm IP. Khi cần, gỡ chặn ở
  **Trung tâm bảo mật → IP & tài khoản bị chặn** (quyền `SECURITY_MANAGE`, ghi audit `SECURITY_UNBLOCK`).

Thông báo người dùng nhận được: "Đăng nhập sai quá nhiều lần. Vui lòng thử lại sau N phút."

### Phiên đăng nhập

| Mục | Giá trị |
|---|---|
| Token | UUID ngẫu nhiên do Server cấp (`SessionManager`), chỉ lưu trong bộ nhớ Server |
| Thời hạn | `server.session.timeout.minutes`, mặc định `720` (1–43.200). Tính từ lúc tạo, không gia hạn khi dùng |
| Mặc định thay thế | Thuộc tính JVM `-Dstudyconnect.session.timeout.minutes` đổi giá trị mặc định 720 |
| Khóa tài khoản | Hủy mọi phiên của tài khoản đó |
| Khởi động lại Server | Mọi phiên mất, người dùng đăng nhập lại |
| Phiên quản trị GUI | Tự đăng xuất sau 30 phút không thao tác ([RBAC_GUIDE.md](RBAC_GUIDE.md)) |

Token phiên không bao giờ rời Server sang n8n: workflow chỉ nhận **grant** ngắn hạn tiền tố `aig_`, gắn với đúng người
hỏi, nguồn và mục đích (`AiRequestGrants`). Khi `server.tls.mode=off`, mật khẩu và token đi dạng rõ giữa Client và Server
(mục 4.2).

### SUPER_ADMIN đầu tiên

Chỉ tạo được từ GUI Server trên VPS, nút **Đăng nhập quản trị → Thiết lập SUPER_ADMIN đầu tiên…**, và chỉ khi chưa có
SUPER_ADMIN đang hoạt động. Không có action TCP nào làm việc này. Quy trình và audit: [RBAC_GUIDE.md](RBAC_GUIDE.md).

## 3. Phân quyền và nhật ký kiểm toán

Chi tiết ở [RBAC_GUIDE.md](RBAC_GUIDE.md). Những điểm người vận hành cần biết:

- Server kiểm quyền mọi action TCP, mọi thao tác File Server và mọi thao tác quản trị trên GUI. Client chỉ ẩn/hiện nút.
- `audit_logs` chỉ ghi thêm: hai trigger `trg_audit_logs_no_update` và `trg_audit_logs_no_delete` chặn UPDATE/DELETE, và ứng
  dụng không có chức năng sửa hay xóa audit. Tài khoản database có quyền `TRIGGER`/`DROP` (kể cả tài khoản ứng dụng theo mẫu
  trong [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 1) vẫn gỡ được trigger, vì vậy tính bất biến chỉ áp dụng cho người dùng
  qua ứng dụng. Giữ kín mật khẩu database.
- `AuditService` không nhận mật khẩu, token hay secret. Trang Trung tâm bảo mật không hiển thị chúng. Bản sao lưu che giá trị
  các khóa có chữ password/secret/key/token.

Kiểm tra: `SHOW TRIGGERS LIKE 'audit_logs';` phải có 2 trigger.

## 4. Mạng

### 4.1 Cổng được mở ra Internet

Chỉ mở: TCP `2006` (TCP Server), TCP `2007` (File Server), UDP `50000` (thoại), UDP `50001` (video) và cổng SSH.
**Không** mở MySQL `3308` và HTTP nội bộ AI `8081`. Docker publish cổng bỏ qua quy tắc ufw, nên với cổng của container phải
kiểm bằng `ss -ltnp` và chuỗi `DOCKER-USER` ([SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 1). Lệnh ufw:
[CICD_SETUP.md](CICD_SETUP.md) §4. Bảng cổng đầy đủ: [DEPLOYMENT_GUIDE.md](DEPLOYMENT_GUIDE.md) §2.

### 4.2 TLS cho TCP và File Server

TLS chạy ngay trên cổng 2006/2007 (`ServerTls`). Server đọc byte đầu tiên: `0x16` là bắt tay TLS, còn khung giao thức cũ
bắt đầu bằng `0x00`. Chỉ dùng TLS 1.3/1.2 của JDK. Bắt tay TLS phải xong trong 15 giây.

| Phía | Khóa / biến | Mặc định | Ý nghĩa |
|---|---|---|---|
| Server | `server.tls.mode` | `off` | `off`: dạng rõ. `optional`: nhận cả TLS lẫn Client cũ. `required`: chỉ TLS |
| Server | `server.tls.keystore` / `STUDYCONNECT_TLS_KEYSTORE` | trống | Đường dẫn keystore PKCS12. Biến môi trường được ưu tiên |
| Server | `STUDYCONNECT_TLS_KEYSTORE_PASSWORD` | trống | Mật khẩu keystore, **chỉ** biến môi trường |
| Client | `STUDYCONNECT_TLS` / `-Dstudyconnect.tls` | tắt | `on`, `true`, `1` hoặc `required` để bật |
| Client | `STUDYCONNECT_TLS_PIN` / `-Dstudyconnect.tls.pin` | trống | SHA-256 chứng chỉ Server, 64 ký tự hex, cho phép dấu `:` |
| Client | `STUDYCONNECT_TLS_TRUSTSTORE` / `-Dstudyconnect.tls.truststore` | trống | Truststore PKCS12, có kiểm tên máy |
| Client | `STUDYCONNECT_TLS_TRUSTSTORE_PASSWORD` | trống | Mật khẩu truststore, chỉ biến môi trường |

Hành vi khi lỗi:

- Server, `required`: keystore thiếu, sai mật khẩu hoặc chứng chỉ hết hạn thì **dừng khởi động**, báo
  "Không thể khởi động Server: Không bật được TLS: …". Không lùi về dạng rõ.
- Server, `optional`: chạy dạng rõ và Trung tâm bảo mật báo cảnh báo mức Cao "Không bật được TLS".
- Client: không có chế độ "tin mọi chứng chỉ". Cấu hình sai thì mọi kết nối báo lỗi, không lùi về dạng rõ. Có ghim thì
  chỉ tin đúng chứng chỉ đó (phải còn hạn); không ghim thì kiểm tên máy theo truststore hoặc kho CA của Java.

Bật TLS (chủ dự án làm; lệnh `keytool` ở [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 2):

1. Tạo keystore PKCS12 ngoài thư mục repo, ví dụ `/opt/studyconnect/shared/tls/server.p12`, quyền `600`.
2. Đặt `STUDYCONNECT_TLS_KEYSTORE` và `STUDYCONNECT_TLS_KEYSTORE_PASSWORD` trong `server.env`, đặt `server.tls.mode=optional`,
   khởi động lại service.
3. Lấy dấu vân tay ở **Trung tâm bảo mật → Tổng quan**, dòng "SHA-256 chứng chỉ (để ghim ở Client)".
4. Phát hành Client có `STUDYCONNECT_TLS=on` và `STUDYCONNECT_TLS_PIN=<dấu vân tay>`.
5. Khi mọi Client đã cập nhật mới chuyển `required`. Health check của `deploy/runtime.py` gửi `PING` dạng rõ tới
   `127.0.0.1:2006`; nếu Server đóng kết nối mà không trả lời (chế độ `required`), nó gửi lại `PING` qua TLS 1.2+ (từ GĐ9).
   Lần thử TLS này không xác minh chứng chỉ vì chỉ kiểm tra sống còn qua loopback và không gửi mật khẩu hay token.

Kiểm tra:

- Nhật ký hệ thống khi khởi động có dòng `TLS: Tùy chọn (nhận cả TLS và Client cũ) • Đang bật TLS với chứng chỉ …`.
- Trung tâm bảo mật → Tổng quan: dòng "TLS (TCP + File)", "Chứng chỉ hết hạn". Cảnh báo tự hiện khi TLS tắt, lỗi, hoặc
  chứng chỉ còn dưới 30 ngày (dưới 7 ngày là mức Cao).
- Từ máy khác: `openssl s_client -connect <host>:2006 </dev/null` trả về chứng chỉ;
  `openssl x509 -noout -fingerprint -sha256` của chứng chỉ đó phải trùng dấu vân tay đã ghim.
- Test: `ServerTlsTest`, `ClientTlsTest`.

Đổi chứng chỉ (gia hạn hoặc đổi khóa) luôn làm đổi dấu vân tay. Client chỉ ghim một giá trị, nên phải phát cấu hình
ghim mới cùng lúc thay chứng chỉ; Client ghim giá trị cũ sẽ báo "Chứng chỉ Server không khớp dấu vân tay đã cấu hình".

### 4.3 Mã hóa media UDP

Cuộc gọi 1–1 và gọi nhóm được mã hóa đầu-cuối giữa các Client bằng AES-256-GCM (`MediaCrypto`), có chống replay. Không có
khóa cấu hình. Server chỉ cấp khóa khi Client đạt giao thức **v4** (`ProtocolInfo.VERSION_MEDIA_CRYPTO`):

- gọi 1–1: mọi kết nối đang mở của cả hai người đều là v4;
- gọi nhóm: người bắt đầu dùng v4. Client cũ xin vào cuộc gọi nhóm đã mã hóa nhận thông báo cần cập nhật.

Không thỏa thì cuộc gọi chạy dạng rõ như trước. Khóa cuộc gọi đi qua TCP, nên media chỉ được bảo vệ trọn vẹn khi TLS bật.
Giao diện không có chỉ báo cuộc gọi đã mã hóa; điều kiện thực tế là mọi người dùng chạy Client từ bản GĐ7 trở lên.
Chi tiết định dạng gói và giới hạn: [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 3. Test: `MediaEncryptionTest`,
`GroupMediaRouterTest`.

### 4.4 Giới hạn kết nối

| Khóa | Mặc định | Khoảng hợp lệ | Ý nghĩa |
|---|---|---|---|
| `server.tcp.max.connections.per.ip` | `32` | 1–10.000 | Kết nối đồng thời mỗi IP |
| `server.tcp.connections.per.minute.per.ip` | `120` | 1–100.000 | Kết nối mới mỗi phút mỗi IP |
| `server.tcp.max.clients` | `128` | 1–2.000 | Số Client TCP tối đa |
| `server.file.max.transfers` | `16` | 1–256 | Phiên truyền tệp đồng thời |
| `server.tcp.idle.timeout.seconds` | `120` | 0–3.600 | Đóng kết nối TCP nhàn rỗi (0 = tắt) |
| `server.file.timeout.seconds` | `30` | 5–600 | Timeout truyền tệp |

- `ConnectionGuard` dùng hai khóa đầu cho cả TCP Server và File Server, mỗi Server một bộ đếm riêng.
- Khung giao thức tối đa 16 MB (`FrameData.MAX_DATA_BYTES`).
- Kết nối bị từ chối ghi sự kiện `CONNECTION_LIMITED` (TCP) hoặc `FILE_CONNECTION_REJECTED`, mức Trung bình, tối đa một sự
  kiện mỗi phút cho mỗi IP. Nhật ký hệ thống có dòng `Từ chối kết nối: IP … đã mở … kết nối (giới hạn …)`.
- Nhiều người dùng sau một NAT dùng chung giới hạn theo IP. Nếu gặp từ chối hợp lệ, tăng hai khóa đầu.

Kiểm tra: Trung tâm bảo mật → Tổng quan, dòng "Giới hạn kết nối mỗi IP" (giá trị đang chạy và số lần đã từ chối).

### 4.5 Chế độ bảo trì

Khi bật, TCP chỉ nhận `PING`, `CLIENT_HELLO`, `LOGOUT`; File Server từ chối mọi thao tác; HTTP nội bộ cho n8n trả `503`.
Trạng thái lưu ở `server-data/maintenance.json` và giữ qua khởi động lại. Bật/tắt và audit: [BACKUP_RESTORE.md](BACKUP_RESTORE.md).

## 5. Tệp tải lên

| Đường tải lên | Quyền | Định dạng | Giới hạn |
|---|---|---|---|
| Đính kèm bài viết (`UPLOAD_POST_ATTACHMENT`) | `POST_CREATE` | Ảnh: png, jpg, jpeg, gif, webp. Tài liệu: pdf, doc, docx, xls, xlsx, ppt, pptx, txt | Ảnh `storage.max.image.mb` (10); tài liệu `storage.max.document.mb` (25) |
| Ảnh đại diện (`UPLOAD_AVATAR`) | `PROFILE_UPDATE` | png, jpg, jpeg, gif | Nhỏ hơn trong hai giá trị: 5 MB và `storage.max.image.mb` |
| Thư viện tài liệu (`UPLOAD_DOCUMENT`) | `DOCUMENT_UPLOAD` | `DocumentFormats`: pdf, doc, docx, ppt, pptx, xls, xlsx, csv, txt, md, png, jpg, jpeg, gif | `storage.max.library.mb` (25) mỗi tệp |
| Tệp gửi Nexora (`UPLOAD_AI_ATTACHMENT`) | `AI_CHAT` | `AiFormats`: Office, Office cũ, văn bản, ảnh (gồm webp, bmp, tiff), mã nguồn | `ai.max.pdf.mb` (25) |

Hạn mức thư viện (`DocumentStatsService`, cần V12):

| Khóa | Mặc định | Thông báo khi vượt |
|---|---|---|
| `storage.library.quota.mb` | `1024` mỗi người | "Vượt quota thư viện: đã dùng …" |
| `storage.library.daily.uploads` | `30` tài liệu / 24 giờ | "Bạn đã tải lên … tài liệu trong 24 giờ qua (tối đa …). Hãy thử lại sau." |
| `storage.library.min.free.mb` | `1024` | "Ổ lưu trữ của Server sắp đầy nên tạm thời không nhận tài liệu mới." |

Quota riêng từng người đặt ở trang Quản lý tệp ([DOCUMENT_STATS_GUIDE.md](DOCUMENT_STATS_GUIDE.md)).

Kiểm tra nội dung (mọi đường tải lên):

- Chữ ký tệp phải khớp phần mở rộng (`DocumentTransferHandler.verifyContent`, `AiFileUploadHandler.verifyContent`).
  Tệp văn bản phải là văn bản thật.
- Gói Office bị từ chối khi có macro VBA hoặc ActiveX, dấu hiệu zip bomb (tổng giải nén khai báo > 512 MB, hoặc mục > 1 MB
  có tỉ lệ nén > 200), hoặc tên mục có `..`, `\`, `:` hay bắt đầu bằng `/`. doc/xls cũ bị từ chối khi có stream `_VBA_PROJECT`.
- Tệp được ghi vào tệp tạm `.part`, đổi tên thành tên UUID khi xong, kiểm đường dẫn nằm trong thư mục lưu trữ. Không bao giờ
  được thực thi. Với tệp gửi Nexora, MIME do Server đặt theo bảng định dạng.
- Mỗi lần từ chối ghi sự kiện `UPLOAD_REJECTED` (mức Thấp, gộp theo phút).

Giới hạn đã biết (macro `.ppt` cũ, chưa có ClamAV): [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 4–5.
Test: `DocumentTransferHandlerTest`, `AiFileUploadHandlerTest`, `CommittedUploadTest`.

## 6. Nexora AI

### 6.1 HTTP nội bộ cho n8n

| Khóa / biến | Mặc định | Ghi chú |
|---|---|---|
| `ai.http.bind.host` | `0.0.0.0` | Giữ như cũ để không gián đoạn n8n. Production: **IP Tailscale của VPS** |
| `ai.http.port` | `8081` | |
| `STUDYCONNECT_AI_INTERNAL_SECRET` | trống | Bắt buộc. Thiếu thì HTTP nội bộ không chạy: "Không thể khởi động AI HTTP Server: Chưa cấu hình STUDYCONNECT_AI_INTERNAL_SECRET" |

- Mọi endpoint trừ `/internal/ai/health` cần header `X-StudyConnect-Internal-Secret`, so sánh thời gian hằng. Sai secret
  trả `403`.
- Tải tệp và tài liệu cần thêm header `X-StudyConnect-AI-Grant` là grant của đúng câu hỏi hoặc tài liệu.
- Đang bảo trì trả `503`.
- Tailscale phải chạy trước khi Server khởi động; nếu chưa có IP Tailscale, cổng 8081 không bind được.

Kiểm tra trên VPS:

1. `ss -ltnp | grep 8081` phải hiện `<IP Tailscale>:8081`, không phải `0.0.0.0:8081` hay `*:8081`.
2. `curl -s -o /dev/null -w '%{http_code}\n' http://<IP Tailscale VPS>:8081/internal/ai/auth-check` (không gửi secret)
   phải trả `403`; `/internal/ai/health` trả `200`.
3. GUI → **Quản lý Nexora AI → Tổng quan**: "AI HTTP nội bộ: Đang chạy tại …", "Khóa nội bộ
   STUDYCONNECT_AI_INTERNAL_SECRET: Đã cấu hình".

### 6.2 Xác thực khi Server gọi webhook n8n

| Biến | Mặc định | Ghi chú |
|---|---|---|
| `NEXORA_RAG_AUTH_HEADER` | `X-StudyConnect-Secret` | Tên header Server gửi kèm mọi lời gọi webhook |
| `NEXORA_RAG_AUTH_VALUE` | trống → dùng `STUDYCONNECT_AI_INTERNAL_SECRET` | Giá trị header; không bao giờ ghi log |

Node `Webhook` của mọi workflow dùng credential Header Auth cùng tên header và giá trị này. Sai thì Server ghi lỗi
"Workflow từ chối xác thực của Server (HTTP 401/403)".

### 6.3 Mạng của máy AI

| Dịch vụ | Cổng | Bind cho phép |
|---|---|---|
| n8n | 5678 | `AI_BIND_IP`: `127.0.0.1` (mặc định) hoặc IP Tailscale của máy AI khi VPS gọi webhook |
| Qdrant | 6333 | `AI_BIND_IP`. Khác `127.0.0.1` thì nên đặt `QDRANT_API_KEY` |
| extractor | 8001 (container 8000) | `AI_BIND_IP`. Có thể đặt `EXTRACTOR_API_KEY` (header `X-Extractor-Key`) |
| Ollama (Windows) | 11434 | Chỉ máy AI; container gọi qua `host.docker.internal` |
| MySQL (VPS) | 3308 | Chỉ `127.0.0.1` (mẫu `deploy/vps/mysql-compose.example.yml`) |

- Không bind `0.0.0.0`, không mở n8n Admin UI, Ollama, Qdrant, extractor hay MySQL ra Internet.
- Tailscale ACL: chỉ cho máy AI gọi VPS:8081 và VPS gọi máy AI:5678 ([n8n/README.md](../n8n/README.md) mục
  "Triển khai qua Tailscale"). Nếu đặt `NEXORA_OLLAMA_URL`, `NEXORA_QDRANT_URL`, `NEXORA_EXTRACTOR_URL` (kiểm tra sức khỏe,
  snapshot Qdrant khi sao lưu), Server trên VPS gọi trực tiếp các cổng đó: chúng phải nghe trên IP Tailscale và ACL phải cho
  phép đúng cổng. Không muốn mở thì để trống; trang Dịch vụ sẽ báo "Chưa cấu hình địa chỉ kiểm tra".
- Volume dữ liệu là `external`; không chạy `docker compose down -v` ([deploy/ai-stack/README.md](../deploy/ai-stack/README.md)).

### 6.4 Dữ liệu gửi cho model và giới hạn của AI

- Client không gọi n8n/Ollama trực tiếp. Server kiểm quyền rồi mới cấp grant; workflow gọi `/rag/filter` để Server lọc nguồn
  trước khi đưa đoạn tài liệu cho model.
- Mật khẩu, token phiên, khóa API không được đưa vào prompt. Bằng chứng gửi cho phân tích kiểm duyệt/bảo mật đi qua
  `SecretRedactor` (che chuỗi giống mật khẩu, token, grant, JWT, chuỗi kết nối có mật khẩu, khóa riêng).
- AI chỉ đề xuất và diễn giải: không chặn IP, không đổi firewall, không chạy lệnh, không khóa tài khoản, không xử lý báo cáo.
  Rate limit, phân quyền và phát hiện bất thường là mã Java ([AI_ADMIN_GUIDE.md](AI_ADMIN_GUIDE.md)).
- `node n8n/tools/validate-workflows.mjs` kiểm cả bí mật viết thẳng trong JSON workflow; chạy trước mỗi lần import.

### 6.5 Trung tâm bảo mật, sự kiện, phân tích

Trang **Trung tâm bảo mật** cần `SECURITY_VIEW`; nội dung các tab ở [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục
"Trung tâm bảo mật". Sự kiện trong `security_events` và mức do Server ghi:

| Sự kiện | Mức | Sự kiện | Mức |
|---|---|---|---|
| `LOGIN_FAILED` | LOW | `SUPER_ADMIN_BOOTSTRAP` | CRITICAL |
| `LOGIN_SUCCEEDED` | INFO | `ADMIN_ROLE_GRANTED` | HIGH |
| `LOGIN_RATE_LIMITED` | MEDIUM | `ADMIN_LOGIN_DENIED` | MEDIUM |
| `LOGIN_LOCKED_ACCOUNT` | LOW | `PERMISSION_DENIED` | LOW |
| `REGISTER_RATE_LIMITED` | MEDIUM | `CONNECTION_LIMITED` | MEDIUM |
| `UPLOAD_REJECTED` | LOW | `FILE_CONNECTION_REJECTED` | MEDIUM |
| `FILE_CONNECTION_ABORTED` | LOW | `BACKUP_FAILED`, `BACKUP_VERIFY_FAILED`, `BACKUP_RESTORED` | HIGH |

Tab **Phân tích bảo mật** chạy luật cố định của `SecuritySignals` trên khoảng 1–168 giờ; ngưỡng các luật ở
[AI_ADMIN_GUIDE.md](AI_ADMIN_GUIDE.md). Báo cáo bằng Nexora cần V15, workflow `08 - Security Analysis (v3)` và
`NEXORA_SECURITY_URL`; thiếu một trong ba thì chỉ còn phát hiện theo luật. Mức rủi ro luôn lấy từ luật, phần AI viết chỉ để
tham khảo.

Thói quen vận hành: mở Tổng quan mỗi ngày, xử lý mọi cảnh báo mức HIGH/CRITICAL; xem tab Sự kiện bảo mật lọc mức MEDIUM trở
lên sau mỗi lần cấp quyền quản trị hoặc khi có báo cáo đăng nhập lạ.

## 7. Quản lý bí mật

### 7.1 Danh sách bí mật

| Bí mật | Đặt ở | Ai dùng |
|---|---|---|
| `STUDYCONNECT_DB_PASSWORD` | `server.env` | Server (ưu tiên hơn `db.password`) |
| `STUDYCONNECT_AI_INTERNAL_SECRET` | `server.env` + credential n8n `StudyConnect Internal Secret` | HTTP nội bộ; giá trị webhook nếu không đặt `NEXORA_RAG_AUTH_VALUE` |
| `NEXORA_RAG_AUTH_VALUE` | `server.env` + credential Header Auth của node Webhook | Server gọi webhook |
| `NEXORA_QDRANT_API_KEY` | `server.env` | Kiểm tra Qdrant, snapshot khi sao lưu |
| `NEXORA_N8N_API_KEY` | `server.env` | Xuất workflow khi sao lưu |
| `STUDYCONNECT_TLS_KEYSTORE_PASSWORD` | `server.env` | Keystore TLS |
| `STUDYCONNECT_BACKUP_VERIFY_DB_PASSWORD` | `server.env` | Khôi phục thử |
| `STUDYCONNECT_RESTORE_DB_PASSWORD` | Biến của phiên shell | `BackupTool restore-test` |
| `STUDYCONNECT_TLS_TRUSTSTORE_PASSWORD` | Máy người dùng | Client dùng truststore |
| `N8N_ENCRYPTION_KEY` | `deploy/ai-stack/.env` | Phải đúng khóa của volume n8n hiện tại |
| `QDRANT_API_KEY`, `EXTRACTOR_API_KEY` | `deploy/ai-stack/.env` + credential n8n (`api-key`, `X-Extractor-Key`) | Qdrant, extractor |
| `MYSQL_ROOT_PASSWORD` | `mysql.env` cạnh mẫu `mysql-compose.example.yml` | MySQL |
| `VPS_SSH_KEY`, `VPS_KNOWN_HOSTS`, … | GitHub Secrets | CI/CD ([CICD_SETUP.md](CICD_SETUP.md)) |

`db.password` vẫn đọc được từ `server.properties` (ô mật khẩu ở Cài đặt Server). Trên VPS nên để trống và dùng biến môi
trường; trang Cài đặt Server khi đó hiện "Đang dùng biến môi trường STUDYCONNECT_DB_PASSWORD".

### 7.2 Không commit

- `.gitignore` chặn `.env`, `*.env`, `.env.*` (trừ `*.env.example`), `/server-data/config/`, thư mục sao lưu
  `server-data/backups/` (ở mọi cấp, vì bản sao lưu chứa dữ liệu cá nhân) và keystore `*.p12`, `*.pfx`, `*.jks` (thêm ở GĐ9).
  Vẫn nên đặt keystore và thư mục sao lưu ngoài repo.
- `server/src/main/resources/database.properties` được commit và trỏ tới DB thật cổng 3308. Không ghi mật khẩu vào tệp này.
- Không commit bản export workflow gốc từ n8n (có thể chứa secret viết thẳng trong header).
- Bản sao lưu không chứa bí mật; `server.env` phải được lưu riêng, ví dụ trong trình quản lý mật khẩu.

### 7.3 Đổi bí mật

Secret nội bộ AI (cần làm: hai bản export gốc dùng hai giá trị khác nhau, [n8n/README.md](../n8n/README.md) mục "Secret nội bộ"):

1. Tạo giá trị mới, ví dụ `openssl rand -hex 32`.
2. Xem `server.env` có `NEXORA_RAG_AUTH_VALUE` không. Nếu không, credential Header Auth của node Webhook đang dùng cùng giá trị
   secret nội bộ và phải đổi cùng lúc.
3. Sửa `STUDYCONNECT_AI_INTERNAL_SECRET` (và `NEXORA_RAG_AUTH_VALUE` nếu có) trong `server.env`.
4. Trong n8n sửa credential `StudyConnect Internal Secret` (header `X-StudyConnect-Internal-Secret`) và, nếu ở bước 2 cần,
   credential Header Auth của Webhook.
5. Khởi động lại service. Kiểm tra như mục 6.1 và gửi thử một câu hỏi Nexora.
6. Xóa các bản export gốc ở mọi nơi đã lưu hoặc chia sẻ.

Mật khẩu database: làm theo [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 1 (sao lưu, `ALTER USER`, đặt
`STUDYCONNECT_DB_PASSWORD`, khởi động lại, kiểm tra). Nếu tài khoản khôi phục thử dùng chung mật khẩu thì đổi cả
`STUDYCONNECT_BACKUP_VERIFY_DB_PASSWORD`.

Khóa Qdrant / extractor: đổi `QDRANT_API_KEY` hoặc `EXTRACTOR_API_KEY` trong `deploy/ai-stack/.env`, tạo lại container tương
ứng, sửa credential n8n, rồi sửa `NEXORA_QDRANT_API_KEY` trên VPS và khởi động lại Server.

Keystore TLS: xem mục 4.2 (dấu vân tay đổi theo chứng chỉ).

`N8N_ENCRYPTION_KEY`: không đổi. Khóa phải trùng khóa của volume n8n hiện tại ([deploy/ai-stack/README.md](../deploy/ai-stack/README.md)).

## 8. Checklist trước khi đưa lên production

Mọi mục dưới đây do **chủ dự án** làm trên VPS / máy AI.

| # | Việc | Tài liệu | Cách xác nhận |
|---|---|---|---|
| 1 | **Xử lý MySQL 3308 trước tiên**: kiểm cổng, đặt mật khẩu root, tài khoản ứng dụng riêng, chỉ bind `127.0.0.1` | [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 1 | `ss -ltnp \| grep 3308` hiện `127.0.0.1:3308` |
| 2 | Sao lưu và khôi phục thử: tạo database khôi phục thử, đặt `STUDYCONNECT_BACKUP_VERIFY_DB_*`, bấm **Sao lưu ngay** rồi **Khôi phục thử** | [BACKUP_RESTORE.md](BACKUP_RESTORE.md) | Cột Khôi phục thử: "Đã khôi phục thử thành công" |
| 3 | Đổi `STUDYCONNECT_AI_INTERNAL_SECRET` (và giá trị webhook), xóa bản export gốc | Mục 7.3 | `auth-check` không secret trả `403`, câu hỏi Nexora chạy |
| 4 | Đặt `ai.http.bind.host` = IP Tailscale của VPS | Mục 6.1 | `ss -ltnp \| grep 8081` |
| 5 | Máy AI: `AI_BIND_IP` là `127.0.0.1` hoặc IP Tailscale, Tailscale ACL đúng hai chiều | Mục 6.3 | `docker compose ps`, không cổng nào trên `0.0.0.0` |
| 6 | Firewall VPS chỉ mở 2006, 2007, 50000/udp, 50001/udp và SSH | Mục 4.1 | `sudo ufw status` và firewall của nhà cung cấp |
| 7 | TLS `optional` → phát hành Client có `STUDYCONNECT_TLS=on` + ghim → `required` khi mọi Client đã cập nhật | Mục 4.2 | Trung tâm bảo mật không còn cảnh báo "TLS đang tắt" |
| 8 | Phát hành Client giao thức v4 cho mọi người để media được mã hóa | Mục 4.3 | Thử gọi 1–1 và gọi nhóm giữa hai máy thật |
| 9 | Sau V10: thiết lập SUPER_ADMIN đầu tiên, rà soát ai giữ vai trò rank ≥ 70 | [RBAC_GUIDE.md](RBAC_GUIDE.md) | Sự kiện `SUPER_ADMIN_BOOTSTRAP` đúng một lần |
| 10 | Bật bảo vệ nhánh `main` (cần review, CI xanh) vì push `main` tự deploy | [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 11 | Cài đặt repo trên GitHub |
| 11 | `server.env` quyền `600`, không có bí mật nào trong `server.properties` hay repo | Mục 7 | `ls -l /opt/studyconnect/shared/` |
| 12 | Trung tâm bảo mật → Tổng quan không còn cảnh báo HIGH/CRITICAL | Mục 6.5 | Ảnh chụp hoặc ghi chú ngày kiểm |

## 9. Chưa kiểm chứng

- Các lệnh kiểm tra trên VPS và máy AI (`ss`, `curl`, `openssl`, `docker compose`) chưa chạy trên máy thật khi viết tài liệu.
- Health check với `server.tls.mode=required`: đã kiểm bằng test đơn vị (`deploy/tests`) và một socket chỉ nhận TLS trên
  máy phát triển, chưa thử với Server thật trên VPS.
- Mã hóa media chưa thử gọi thật giữa nhiều máy ([SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 3).
