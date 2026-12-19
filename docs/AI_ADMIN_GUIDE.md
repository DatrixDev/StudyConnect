# Nexora hỗ trợ quản trị — Hướng dẫn (Giai đoạn 6)

Giai đoạn 6 thêm hai trợ lý cho người quản trị:

- **Gợi ý kiểm duyệt**: Nexora đọc một báo cáo vi phạm và đề xuất cách xử lý.
- **Phân tích bảo mật**: Server phát hiện dấu hiệu bất thường bằng luật cố định; Nexora viết báo cáo dễ đọc từ các phát hiện đó.

Cả hai cần migration V15 (xem [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md#v15--nexora-hỗ-trợ-quản-trị)) và hai workflow
n8n `07 - Content Moderation (v3)`, `08 - Security Analysis (v3)` (xem [n8n/README.md](../n8n/README.md)).

## Nguyên tắc

- **AI chỉ đề xuất.** Nexora không ẩn, xóa, cảnh báo, hạn chế hay khóa ai. Mọi thao tác xử lý vẫn đi qua các nút kiểm duyệt
  như trước, Server kiểm tra quyền của người bấm và ghi `moderation_actions` + `audit_logs`.
- **Bảo mật không phụ thuộc AI.** Rate limit, khóa đăng nhập, phân quyền và phát hiện bất thường đều là mã Java. AI chỉ diễn
  giải số liệu và đề xuất việc nên kiểm tra; AI không chặn IP, không đổi firewall, không chạy lệnh, không khóa tài khoản.
- **Không gửi bí mật cho model.** Bằng chứng không có email, mật khẩu, token phiên, khóa API. Mọi văn bản tự do (nội dung bị
  báo cáo, mô tả báo cáo, mô tả sự kiện) đi qua `SecretRedactor`, che các chuỗi giống mật khẩu, token, grant AI, JWT, chuỗi
  kết nối có mật khẩu, khóa riêng và chuỗi hex/base64 dài.
- **Lưu đề xuất và quyết định.** Đề xuất lưu trong `ai_moderation_reviews`; quyết định cuối cùng đọc từ lịch sử kiểm duyệt
  (V11), nên có thể so sánh đề xuất với quyết định thật.
- **Không số liệu giả.** Dấu hiệu, số lần, mức rủi ro đều đếm từ database. Phần do AI viết luôn được ghi là tham khảo.

## Gợi ý kiểm duyệt

### Ai dùng được

| Thao tác | Quyền | Ở đâu |
|---|---|---|
| Xem đề xuất của một báo cáo | `REPORT_VIEW` | Client → **Kiểm duyệt** → chọn báo cáo → thẻ **Nexora gợi ý** |
| Yêu cầu phân tích | `REPORT_HANDLE` | Nút **Phân tích bằng Nexora** / **Phân tích lại** trên thẻ; GUI Server → **Kiểm duyệt** → **Báo cáo vi phạm** → **Nexora gợi ý** |
| Xem mọi đề xuất, tỉ lệ trùng quyết định | đăng nhập quản trị + `REPORT_VIEW` | GUI Server → **Kiểm duyệt** → tab **Đề xuất của Nexora** |

Thẻ chỉ hiện khi Server báo cờ `AI_MODERATION` (đã cấu hình `NEXORA_MODERATION_URL` và có V15). Báo cáo đã đóng thì chỉ xem,
không phân tích lại. Mỗi báo cáo chỉ có một phân tích đang chạy; mỗi người tối đa **30 yêu cầu/giờ**. Các yêu cầu này
không tính vào hạn mức hỏi đáp/học tập hằng ngày của người đó.

### Nexora nhận được gì

| Loại báo cáo | Nội dung | Phạm vi ghi trên đề xuất |
|---|---|---|
| Bài viết, bình luận | Tiêu đề, môn, nội dung (tối đa 6.000 ký tự), có đính kèm hay không, tiêu đề bài viết gốc (bình luận) | `Toàn bộ` hoặc `Trích đoạn` nếu bị cắt |
| Tài liệu | Tên, mô tả, môn, tên tệp, định dạng, dung lượng; nếu tài liệu **đã lập chỉ mục** thì workflow đọc thêm tối đa 6.000 ký tự từ Qdrant | `Trích đoạn` nếu đọc được, nếu không thì `Chỉ thông tin mô tả` |
| Tài khoản | Tên đăng nhập, tên hiển thị, 8 bài viết/bình luận gần nhất (mỗi mục 400 ký tự) | `Trích đoạn` |

Kèm theo là **dấu hiệu do Server đếm** (hiện ngay trên thẻ, dưới phần nhận định):

- số báo cáo cho nội dung, số người báo cáo khác nhau, các lý do;
- tài khoản chủ sở hữu mới tạo (dưới 7 ngày) hoặc không ở trạng thái hoạt động;
- đăng từ 10 bài viết + bình luận trong 24 giờ;
- bài/bình luận khác của cùng người có nội dung giống hệt trong 7 ngày;
- lịch sử cảnh báo, hạn chế, nội dung bị ẩn/xóa; hạn chế quyền đang hiệu lực;
- số lần bị báo cáo trong 90 ngày (mọi nội dung);
- nội dung chứa từ 3 liên kết;
- tài liệu chưa lập chỉ mục (AI không đọc được nội dung tệp).

### Nexora trả lời gì

- **Nhận định**: Không thấy vi phạm, Spam, Nội dung không phù hợp, Quấy rối, Lừa đảo, Bản quyền, Mã độc, Thông tin sai, Khác.
- **Mức độ**: Không, Thấp, Trung bình, Cao, Nghiêm trọng. **Độ tin cậy** 0–100%.
- **Đề xuất**: Không cần xử lý (bỏ qua báo cáo), Cảnh báo, Ẩn nội dung, Xóa nội dung, Hạn chế quyền.
- **Tóm tắt** và **Vì sao** (bằng chứng cụ thể).

Server kiểm tra lại trước khi lưu (`InsightValidator`): nhãn lạ thì đề xuất thất bại; "Không thấy vi phạm" luôn đi với mức
độ "Không" và "Không cần xử lý"; phạm vi đọc do Server xác định lại. Bằng chứng được đặt trong thẻ dữ liệu và prompt dặn model
bỏ qua mọi câu lệnh nằm trong nội dung người dùng (chống prompt injection), nhưng **model vẫn có thể sai**. Thẻ luôn ghi
"AI chỉ gợi ý, có thể sai. Bạn quyết định bằng các nút xử lý bên dưới."

### Đối chiếu với quyết định

Tab **Đề xuất của Nexora** trên GUI Server có cột **Quyết định của người kiểm duyệt** và **Trùng đề xuất**:

- Quyết định là thao tác mạnh nhất ghi **sau lúc yêu cầu đề xuất**: Xóa > Ẩn > Hạn chế > Cảnh báo > Bỏ qua > Đã xử lý. Báo cáo
  được đóng gián tiếp (nội dung bị ẩn/xóa qua báo cáo khác) cũng được tính.
- Trùng: Không cần xử lý ↔ Bỏ qua; Cảnh báo/Ẩn/Xóa/Hạn chế ↔ cùng thao tác.
- Dòng trên đầu tab ghi số đề xuất, số đã có quyết định và tỉ lệ trùng. Tỉ lệ này giúp đánh giá model có hợp với cách kiểm
  duyệt của nhóm không; không dùng để tự động xử lý.

## Phân tích bảo mật

GUI Server → **Nhật ký kiểm toán** → tab **Phân tích bảo mật** (cần đăng nhập quản trị với `SECURITY_VIEW`). Chọn khoảng
1 giờ, 6 giờ, 24 giờ, 3 ngày hoặc 7 ngày. Phần phát hiện chạy được cả khi chưa cấu hình AI (chỉ cần V10).

### Luật phát hiện (`SecuritySignals`)

| Mã | Điều kiện trong khoảng đã chọn | Mức độ |
|---|---|---|
| `PASSWORD_SPRAY` | Một IP đăng nhập sai vào ≥ 5 tài khoản khác nhau (ưu tiên hơn `BRUTE_FORCE_IP` cho cùng IP) | Cao |
| `BRUTE_FORCE_IP` | Một IP đăng nhập sai ≥ 10 lần | Trung bình; ≥ 30 lần: Cao |
| `TARGETED_ACCOUNT` | Một tài khoản bị đăng nhập sai ≥ 10 lần từ ≥ 3 IP | Trung bình |
| `SUCCESS_AFTER_FAILURES` | Cùng IP + tài khoản đăng nhập thành công sau ≥ 5 lần sai trong 1 giờ trước đó | Trung bình |
| `ADMIN_NEW_IP` | Tài khoản có vai trò chứa quyền nhóm Quản trị/Hệ thống đăng nhập từ IP chưa thấy trong 30 ngày trước (chỉ khi đã có lịch sử đăng nhập) | Trung bình |
| `RATE_LIMITED` | IP bị tạm chặn đăng nhập/đăng ký | Thấp; ≥ 5 lần: Trung bình |
| `LOCKED_ACCOUNT_ATTEMPTS` | Tài khoản đang bị khóa bị thử đăng nhập ≥ 3 lần | Thấp |
| `PERMISSION_PROBING` | Một người dùng bị từ chối quyền ≥ 10 lần (có thể là Client cũ) | Trung bình; ≥ 30 lần: Cao |
| `ADMIN_LOGIN_DENIED` | Đăng nhập GUI quản trị khi không có quyền | Trung bình |
| `UPLOAD_REJECTED` | Một IP bị từ chối tải tệp lên ≥ 5 lần | Thấp; ≥ 20 lần: Trung bình |
| `FILE_CONNECTIONS` | Một IP mở ≥ 20 kết nối File Server không gửi thao tác hoặc bị từ chối vì quá số phiên | Trung bình |
| `PRIVILEGE_CHANGE` | Có cấp vai trò quản trị | Cao; có tạo SUPER_ADMIN đầu tiên: Nghiêm trọng |

**Mức rủi ro** của khoảng thời gian là mức cao nhất trong các phát hiện. Không có phát hiện nào thì ghi "không có dấu hiệu
vượt ngưỡng". Ngưỡng là hằng số trong `SecuritySignals.java`; đổi ngưỡng cần sửa mã và cập nhật bảng này.

Nguồn dữ liệu là `security_events` (V10). Từ Giai đoạn 6 Server ghi thêm:

- `LOGIN_SUCCEEDED` (INFO) mỗi lần đăng nhập thành công: mã người dùng, tên đăng nhập, IP;
- `UPLOAD_REJECTED`, `FILE_CONNECTION_REJECTED`, `FILE_CONNECTION_ABORTED` từ File Server. Để tránh bị ghi ồ ạt khi bị dội
  kết nối, mỗi loại + IP + người dùng chỉ ghi một dòng mỗi phút, số lần bị gộp được cộng vào mô tả dòng kế tiếp
  (`SecurityEventThrottle`).

### Báo cáo bằng Nexora

Nút **Tạo báo cáo bằng Nexora** gửi cho workflow 08 đúng những gì đang thấy: số sự kiện theo loại, các phát hiện (mô tả đã
che bí mật) và tối đa 30 sự kiện đáng chú ý (cấp quyền quản trị, đăng nhập quản trị bị từ chối, bị tạm chặn, File Server
từ chối). Báo cáo gồm: tóm tắt, phát hiện chính, giải thích cảnh báo cho người không chuyên, đề xuất khắc phục, và báo cáo sự
cố khi có phát hiện mức Cao/Nghiêm trọng.

- Bảng **báo cáo** bên dưới lưu mọi lần yêu cầu (`ai_security_reports`), kèm đúng dữ liệu phát hiện đã gửi để đối chiếu.
- **Xem báo cáo** / **Xuất Markdown**: tệp `.md` gồm phát hiện theo luật (số liệu thật) và phần của Nexora (ghi rõ là tham
  khảo). Mỗi lần xuất được ghi `audit_logs` (`SECURITY_REPORT_EXPORT`).
- Mức rủi ro lưu trên báo cáo luôn là mức theo luật, không lấy từ AI.

## Dashboard Nexora AI (§24)

GUI Server → **Quản lý Nexora AI** (quyền `AI_MONITOR`). Chỉ hiện số liệu đo được; chưa có dữ liệu thì ghi "Chưa cấu hình",
"Chưa kiểm tra" hoặc "Không hỗ trợ".

| Tab | Nội dung |
|---|---|
| Tổng quan | Model; trạng thái n8n, Ollama, Qdrant, extractor; hàng đợi; hạn mức mỗi người; số yêu cầu 24 giờ/7 ngày (thành công, lỗi, hủy, thời gian xử lý trung bình) và theo loại; tài liệu đã lập chỉ mục/đang xử lý/lỗi; trang đã OCR; số bản tóm tắt, đề trắc nghiệm, bộ thẻ đã tạo; URL các workflow (ẩn query string) |
| Hàng đợi & chỉ mục | Đang chạy/đang chờ theo làn, độ trễ, trạng thái ngắt mạch từng nhóm workflow, khả năng Vision/OCR/LibreOffice; lỗi gần đây |
| Yêu cầu AI | Các yêu cầu TCP gần đây |
| Lịch sử xử lý | `ai_jobs`: loại (gồm **Gợi ý kiểm duyệt**, **Phân tích bảo mật**), trạng thái, người dùng, đối tượng, số lần gọi, thời gian, lỗi; lọc "Quản trị (kiểm duyệt, bảo mật)" |
| Theo người dùng | Số yêu cầu, thành công, lỗi của từng người trong 30 ngày (`ai_usage`) |
| Tài liệu, Dịch vụ, Nhật ký AI | Như Giai đoạn 4 |

Số token và chi phí: Ollama qua n8n không trả về số liệu này cho Server, nên dashboard ghi "Không hỗ trợ" thay vì ước lượng.

## Cấu hình Server

Biến môi trường được ưu tiên hơn `server-data/config/server.properties`. Không có biến nào chứa secret.

| Khóa | Biến môi trường | Mặc định | Ý nghĩa |
|---|---|---|---|
| `ai.moderation.url` | `NEXORA_MODERATION_URL` | (trống = tắt gợi ý kiểm duyệt) | `http://<máy AI>:5678/webhook/studyconnect/ai/v3/insight/moderation` |
| `ai.security.url` | `NEXORA_SECURITY_URL` | (trống = chỉ có phát hiện theo luật) | `http://<máy AI>:5678/webhook/studyconnect/ai/v3/insight/security` |
| `ai.insight.timeout.seconds` | | `300` (30–1800) | Thời gian chờ mỗi lần phân tích; workflow tự dừng ở 290 giây |

Hai workflow dùng chung Header Auth của webhook và model đang cấu hình ở `ai.chat.model` (`NEXORA_CHAT_MODEL`). Không tải
thêm model. Yêu cầu đi qua `AiGateway` với nhóm ngắt mạch riêng (`INSIGHT`): gợi ý kiểm duyệt dùng làn tương tác, báo cáo bảo
mật dùng làn học tập, nên không chặn hỏi đáp của người dùng.

## Triển khai (chủ dự án làm)

1. Sao lưu database, áp dụng V15 (sau V10–V14) theo [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md).
2. Sao lưu các workflow đang chạy trên n8n, rồi import và kích hoạt workflow 07, 08 theo [n8n/README.md](../n8n/README.md).
3. Đặt `NEXORA_MODERATION_URL`, `NEXORA_SECURITY_URL` trong môi trường của Server (qua Tailscale, không mở n8n ra Internet),
   khởi động lại Server.
4. Kiểm tra: GUI Server → **Quản lý Nexora AI** → Tổng quan có hai dòng đã cấu hình; Client của kiểm duyệt viên thấy thẻ
   **Nexora gợi ý**; tab **Phân tích bảo mật** tạo được báo cáo.
5. Đặt `n8n` timeout ≥ 290 giây nếu đã hạ `EXECUTIONS_TIMEOUT_MAX`.

## Kiểm thử

| Test | Nội dung |
|---|---|
| `SecretRedactorTest` | Che mật khẩu, token, grant, khóa, JWT, chuỗi kết nối; giữ nguyên văn bản học tập |
| `InsightValidatorTest` | Nhãn lạ bị từ chối, độ tin cậy 0–1 được đổi sang %, không vi phạm thì không đề xuất xử lý, thiếu phạm vi vẫn hợp lệ |
| `SecuritySignalsTest` | Từng luật, ưu tiên spray hơn brute force, sắp theo mức độ, ngưỡng, khoảng thời gian |
| `SecurityEventThrottleTest` | Gộp sự kiện trong 1 phút và cộng số lần bị gộp |
| `InsightServiceTest` | Bằng chứng đã che bí mật, quyền, giới hạn giờ, phạm vi tài liệu, lỗi workflow, phục hồi sau khởi động lại, báo cáo bảo mật dùng mức rủi ro theo luật, không tính hạn mức cá nhân |
| `ModerationAiSocketTest` | Qua TCP thật: quyền `REPORT_HANDLE`/`REPORT_VIEW`, sự kiện chỉ tới người yêu cầu, Client cũ, Server chưa bật |
| `InsightMySqlTest` | SQL trên MySQL thật có V15 (xem DATABASE_MIGRATION.md) |
| `ModeratorCenterPanelTest`, `ModerationControllerTest` (Client) | Thẻ chỉ hiện khi Server hỗ trợ, quyền nút phân tích, nhận sự kiện, không gửi thao tác xử lý |
| `n8n/tests/insight.test.mjs` | Kiểm tra đầu vào, chống prompt injection, trích đoạn Qdrant, chuẩn hóa đầu ra, cấu hình workflow |

**Chưa kiểm thử với model thật**: chất lượng nhận định và báo cáo phụ thuộc model Qwen trên máy AI. Cần chạy thử trên một số
báo cáo thật sau khi import workflow và đối chiếu tỉ lệ trùng trong tab **Đề xuất của Nexora**.
