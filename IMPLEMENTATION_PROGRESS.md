# StudyConnect — Tiến độ triển khai

Cập nhật: 20/12/2026. Trạng thái tổng thể: **đợt nâng cấp toàn diện — xong mã và test Giai đoạn 1 (RBAC, audit, bảo mật đăng nhập, luồng AI), Giai đoạn 2 (báo cáo vi phạm, kiểm duyệt, hạn chế quyền), Giai đoạn 3 (thống kê tài liệu, quota, bảng xếp hạng, quản lý thư viện), Giai đoạn 4 (Nexora AI: hội thoại lưu ở Server, hàng đợi AI, RAG có phân quyền, extractor + OCR, n8n v3), Giai đoạn 5 (tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý tài liệu, thống kê học tập) và Giai đoạn 6 (Nexora gợi ý kiểm duyệt, phân tích bảo mật theo luật + báo cáo AI, dashboard AI, đủ 8 workflow n8n) Giai đoạn 7 (sao lưu/khôi phục có kiểm chứng, chế độ bảo trì, TLS cho TCP/File, mã hóa media UDP, giới hạn kết nối theo IP, kiểm nội dung tệp tải lên, Trung tâm bảo mật, compose AI stack, rà soát bảo mật) Giai đoạn 8 (design token chung, Sáng/Tối, trạng thái tải/trống/lỗi thống nhất, bảng quản trị phân trang/menu chuột phải, mục Nexora AI gộp Trò chuyện + Học tập) và Giai đoạn 9 (hồi quy toàn bộ kể cả test E2E trên MySQL thử nghiệm, sửa các lỗi phát hiện khi hồi quy, đủ tài liệu §46) — **đủ GĐ1–GĐ9 về mã, test và tài liệu**; chưa áp dụng V10–V15 lên database thật, chưa cấu hình máy AI/n8n, sao lưu, TLS theo bản mới, chưa push/triển khai**. Mỗi giai đoạn là một commit cục bộ trên nhánh riêng. G1–G4 đã có trên VPS (V6–V9 đã áp dụng theo `docs/VPS_UPDATE_2026-12-14.md`), nghiệm thu GUI nhiều máy vẫn chờ.

## Đợt nâng cấp toàn diện — Giai đoạn 9 (20/12/2026) — XONG HỒI QUY VÀ TÀI LIỆU, CHỜ CHỦ DỰ ÁN TRIỂN KHAI VÀ NGHIỆM THU

Nhánh `feature/phase9-regression-docs` tách từ commit GĐ8 (`3ea88ac`) và chứa toàn bộ GĐ1–GĐ9. **Chưa push, chưa merge
`main`, chưa động tới VPS, database thật, n8n hay máy AI.** Không có migration mới, không đổi giao thức.

### Đã làm
- **Hồi quy toàn bộ** (spec §44–45):
  - Chạy lại mọi bộ test: Maven (Client, Server, Common), workflow n8n, extractor, script triển khai.
  - Lần đầu trong đợt nâng cấp chạy được 9 test luôn bị bỏ qua trước đây trên **MySQL thử nghiệm cổng 3399**:
    - `MySqlWorkflowTest`: hai Client thật qua TCP/File Server — đăng ký, hồ sơ, follow, đính kèm, ảnh đại diện, bài
      viết, like, nhắn tin, gọi, khôi phục phiên;
    - `CommittedUploadTest`;
    - các test chỉ đọc schema (`DatabaseReadOnly`, `MilestoneReadOnly`, `GroupFeaturesReadOnly`).
  - Để trỏ các test này vào DB thử nghiệm, dùng tệp cấu hình tạm trong `server/server-data/config`, xóa ngay sau khi
    chạy. Đã kiểm tra tài khoản QA nằm trong DB 3399.
- **Bổ sung test còn thiếu:** `RbacMySqlTest.auditLogRejectsUpdateAndDeleteAtTheDatabase` chứng minh trigger V10 chặn
  `UPDATE`/`DELETE` trên `audit_logs` (spec §35).
- **Lỗi tìm thấy khi đối chiếu tài liệu với mã, đã sửa:**
  - Thư viện nhận tệp `gif` nhưng extractor không đọc được. Server vẫn gửi đi, nhận `UNSUPPORTED_FORMAT` và ghi chỉ mục
    lỗi, rồi mỗi lần "nạp bù" lại gửi tiếp.
    - Nay `AiIndexingService` bỏ qua định dạng ngoài `AiFormats`; "Nạp lại" báo rõ lý do.
    - Test `formatsTheExtractorCannotReadAreNeverSent`.
  - Extractor: PDF lẫn trang chữ và trang quét trên máy chưa có OCR trả trang quét gần như rỗng mà không cảnh báo.
    - Nay có cảnh báo "n trang quét không đọc được vì máy chưa cài OCR" và `truncated: true`.
    - Test `test_mixed_pdf_without_ocr_warns_about_unread_scanned_pages`.
  - Tài liệu cũ lệch mã:
    - `n8n/README.md` ghi Server chỉ thử lại với 503; thực tế thử lại 429/502/503/504/timeout.
    - Lệnh test n8n thiếu `insight.test.mjs`.
    - `NEXORA_AI_GUIDE.md` ghi trạng thái dịch vụ "Phản hồi"; GUI hiện "Hoạt động".
- **Lỗi tìm thấy khi chạy hồi quy, đã sửa** (có từ GĐ4):
  - `AiChatServiceTest.retryRegeneratesOnlyTheLatestAnswer` lỗi một lần trong lượt chạy toàn bộ thứ hai. Nguyên nhân:
    `AiChatService.dispatch` đọc lại tin nhắn sau khi đưa job vào hàng đợi, mà transport giả trả lời ngay nên có lúc job
    đã xong. Test nay giữ transport lại (`hold`/`release`) cho tới khi kiểm xong trạng thái chờ.
  - Lỗi thật đằng sau cùng thứ tự đó: khi n8n bị ngắt mạch, job lỗi ngay trên luồng nền và sự kiện `FAILED` có thể tới
    Client trước phản hồi `QUEUED`. Client khi đó giữ câu trả lời ở "đang chờ" và khóa nút gửi cho tới khi tải lại.
    - Nay `AiAsianPanel` nhớ các job đã kết thúc và bỏ qua trạng thái chờ đến muộn.
    - Nếu chưa có bản cuối (cuộc hội thoại mới), Client tải lại cuộc hội thoại từ Server.
    - Test `lateQueuedReplyDoesNotUndoAFinishedAnswer`: thất bại với mã cũ, đạt với bản sửa.
    - Hai test liên quan chạy 3 lần liên tiếp đều đạt.
- **Lỗi tìm thấy khi viết tài liệu triển khai/bảo mật, đã sửa:**
  - Health check triển khai (`deploy/runtime.py ping()`) chỉ gửi PING dạng rõ. Khi bật `server.tls.mode=required`, Server
    đóng kết nối, nên `health`/`preflight` lỗi và mọi lần CI triển khai sẽ rollback.
    - Nay nếu Server đóng kết nối dạng rõ mà không trả lời, health check gửi lại PING qua TLS 1.2+ trên cùng cổng.
    - Trả lời sai khi đi dạng rõ vẫn báo lỗi ngay, không chuyển sang TLS.
    - Có 3 test đơn vị. Đã thử với một socket chỉ nhận TLS: kết nối dạng rõ bị từ chối, PING qua TLS 1.3 nhận PONG.
  - `.gitignore` chưa chặn thư mục sao lưu (`server-data/backups/`, chứa dữ liệu người dùng) và keystore
    `*.p12`/`*.pfx`/`*.jks`. Đã thêm và kiểm bằng `git check-ignore`.
  - `NEXORA_AI_GUIDE.md` ghi `AiGateway` có 2 làn; mã có 3 (`INTERACTIVE`, `LEARNING`, `BACKGROUND`).
- **Lệch còn để lại (ghi trong tài liệu, cần chủ dự án quyết định):**
  - Bốn quyền `DASHBOARD_VIEW`, `NETWORK_MONITOR`, `SYSTEM_CONFIG`, `GROUP_MANAGE` đã khai báo và gán được nhưng không
    chặn chức năng nào.
    - Ba quyền đầu ứng với trang của người vận hành theo quyết định Q1.
    - `GROUP_MANAGE` chưa có màn hình quản trị nhóm.
    - Đã ghi rõ trong `RBAC_GUIDE.md`. Bắt buộc dùng các quyền này nghĩa là đổi thiết kế Q1.
  - Model chat: workflow cũ và mặc định n8n là `qwen2.5:3b`; mẫu `server.env`/`n8n/.env` ghi model Qwen 3.5 9B mà máy AI
    đang cài. Server gửi `NEXORA_CHAT_MODEL` nếu có đặt. Chủ dự án chọn khi cấu hình.
  - Workflow 01, 02 không đặt timeout ở mức workflow, và timeout gọi Ollama/extractor (300–600 giây) dài hơn timeout của
    Server (60 giây cho chat, 300 giây cho nạp tài liệu). Server dừng chờ trước, nhưng n8n vẫn chạy tiếp. Sửa thì phải
    import lại workflow production, nên để chủ dự án quyết định.
  - `deploy/ai-stack/docker-compose.yml` chỉ truyền 3 biến `EXTRACTOR_*`; các giới hạn khác dùng mặc định.
  - `EXTRACTOR_MAX_MB` sai định dạng làm extractor không khởi động (dừng sớm có chủ đích); các biến khác về mặc định.
- **Đối chiếu yêu cầu kiểm thử:** `docs/TESTING_GUIDE.md` có bảng §44 (chức năng cũ), §45 (chức năng mới và 13 tình
  huống lỗi) với tên lớp/hàm test, cách chạy từng cờ, cách dựng MySQL thử nghiệm, và danh sách chưa kiểm được kèm lý
  do.
- **Tài liệu theo §46:**
  - Thêm `docs/ARCHITECTURE.md`, `docs/DEPLOYMENT_GUIDE.md`, `docs/SECURITY_GUIDE.md`, `docs/N8N_WORKFLOWS.md`,
    `docs/OCR_GUIDE.md`, `docs/TESTING_GUIDE.md`.
  - README viết lại gọn (commit riêng `52ee1a5`; README đã bị làm trống ở `a3b6dbc`, có thể bỏ commit này nếu muốn
    giữ trống).
  - Thêm phần bàn giao ở đầu `HANDOVER.md`, mục đợt nâng cấp trong `CHANGELOG.md`.
  - Các tài liệu đã có (`RBAC_GUIDE`, `MODERATION_GUIDE`, `DATABASE_MIGRATION`, `NEXORA_AI_GUIDE`, `BACKUP_RESTORE`…)
    giữ nguyên, tài liệu mới chỉ liên kết tới, không chép lại.

### Kiểm thử (máy này, JDK 17.0.12, Maven 3.9.15, Node 24.14, Python 3.13.9, MySQL 8.0.44 thử nghiệm)
- `mvn -B -ntp clean test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=…3399…`:
  - **BUILD SUCCESS**, Client 149/149.
  - Server 352 test: 343 đạt, 9 bỏ qua (thuộc 3 cờ bên dưới).
  - Gồm test chụp màn hình Client/Server (88 ảnh), test chặn màu cứng, `RbacMySqlTest` 8/8 trên MySQL thử nghiệm.
- 9 test opt-in với `-Dstudyconnect.test.e2e=true -Dstudyconnect.test.mysql=true -Dstudyconnect.test.mysql.groups=true`
  (cấu hình tạm trỏ DB thử nghiệm, xóa sau khi chạy): **9/9 đạt**, chạy lại trên mã cuối cùng.
  - `MySqlWorkflowTest` 1, `CommittedUploadTest` 1, `DatabaseReadOnlyTest` 3, `MilestoneReadOnlyTest` 2,
    `GroupFeaturesReadOnlyTest` 2.
- `node n8n/tools/validate-workflows.mjs`: 10 tệp hợp lệ.
- `node --test` 4 tệp test n8n: 45/45.
- Extractor `python -m unittest discover -s tests`: 17/17.
- `deploy/tests`: 15/15; `bash -n deploy/ci-deploy.sh`: hợp lệ.
- Health check qua TLS thật (socket chỉ nhận TLS, chứng chỉ tự ký tạm): kết nối dạng rõ bị từ chối, PING qua TLSv1.3 → PONG.
- Quét bí mật và IP trong thay đổi GĐ9: không có.
- Tổng: 501 test Java (cả 9 test opt-in) và 77 test Node/Python, đều đạt.
- **Chưa chạy được** (lý do ở `docs/TESTING_GUIDE.md` mục 6):
  - Máy AI thật: Ollama, Qdrant, n8n với workflow v3, extractor qua Tailscale — workflow chưa import, `NEXORA_*` chưa đặt.
  - OCR Tesseract và LibreOffice thật: máy này chưa cài.
  - Database thật cổng 3308: không được phép động tới.
  - Nhiều máy thật, micro/camera, DPI 125%/150% trên màn hình thật, deploy CI lên VPS.

### Việc cần chủ dự án làm
Danh sách theo thứ tự ở đầu `HANDOVER.md`. Tóm tắt:
1. Xử lý MySQL 3308 trên VPS.
2. Sao lưu.
3. Áp dụng V10 → V15.
4. Merge vào `main` (CI tự triển khai) và phát hành Client v4.
5. Tạo SUPER_ADMIN.
6. Import workflow 01–08 và cấu hình máy AI.
7. Sao lưu theo lịch, TLS.
8. Nghiệm thu tay.

### Tệp thay đổi
- `README.md`, `HANDOVER.md`, `CHANGELOG.md`, `IMPLEMENTATION_PROGRESS.md`.
- `docs/`: thêm `ARCHITECTURE.md`, `DEPLOYMENT_GUIDE.md`, `SECURITY_GUIDE.md`, `N8N_WORKFLOWS.md`, `OCR_GUIDE.md`,
  `TESTING_GUIDE.md`; cập nhật `UPGRADE_PLAN.md`.
- `server`: `AiIndexingService` (bỏ qua định dạng extractor không đọc); test `RbacMySqlTest` (+1), `AiIndexingServiceTest` (+1),
  `AiChatServiceTest` (giữ transport khi kiểm trạng thái chờ).
- `client`: `AiAsianPanel` (bỏ trạng thái chờ đến muộn), test `AiAsianPanelTest` (+1).
- `ai-document-extractor/extractor_core.py` (cảnh báo trang quét chưa OCR), `tests/test_extractor_core.py` (+1).
- `n8n/README.md`, `docs/NEXORA_AI_GUIDE.md`, `docs/RBAC_GUIDE.md` (sửa/bổ sung cho khớp mã).
- `deploy/runtime.py` (health check thử lại qua TLS), `deploy/tests/test_deployment.py` (+3); `.gitignore`.

## Đợt nâng cấp toàn diện — Giai đoạn 8 (20/12/2026) — XONG MÃ/TEST, CHỜ NGHIỆM THU GIAO DIỆN TRÊN MÀN HÌNH THẬT

Nhánh `feature/phase8-ui-theme` tách từ commit cuối của Giai đoạn 7 (`92b6331`). Các commit chỉ ở máy này: **chưa push,
chưa động tới VPS hay database thật.** Không có migration, không đổi giao thức, không thêm dependency (FlatLaf đã có sẵn).

Hướng dẫn: `docs/UI_GUIDE.md`.

### Đã làm
- **Design token chung (§36)**:
  - `common/ui/DesignTokens` là bảng màu, cỡ chữ, khoảng cách, bo góc dùng chung cho Client và GUI Server. Trước đây
    Server có bảng màu riêng.
  - Màu là `ThemeColor`, đọc theo chế độ hiện tại mỗi lần vẽ. Các hằng cũ (`MainTheme.NAVY`, `TEAL`, `ServerTheme.*`,
    `AuthTheme.*`) giữ tên và trỏ về token.
  - Giữ màu thương hiệu (navy `#073B70`, xanh ngọc `#009B83`). Ở chế độ Sáng, chữ phụ, màu lỗi và màu thành công đậm
    hơn một chút để đạt tương phản WCAG 4.5:1.
  - Thay mọi màu viết cứng trong khoảng 60 lớp View của Client/Server bằng token. Màu cố ý giữ (màu loại tệp, mặt
    trời trang trí, nền trong suốt) ghi chú `token-exempt`.
  - Test chặn `HardcodedColorGuardTest` ở cả hai module.
- **Sáng/Tối (§36)**:
  - Client: nút mặt trăng/mặt trời trên thanh trên cùng; đổi ngay, lưu ở `~/.studyconnect/client-ui.properties`.
  - GUI Server: "Cài đặt Server" → "Giao diện"; áp dụng khi lưu, lưu `ui.theme` trong `server.properties`.
  - Đổi chế độ cập nhật cả màu trong nhãn HTML (`ThemeHtml`), popup đang ẩn, khung trả lời Nexora.
  - Khung cuộc gọi luôn dùng nền tối ở cả hai chế độ.
- **Trạng thái tải/trống/lỗi thống nhất**: `common/ui/StateView` (biểu tượng + tiêu đề + mô tả + nút "Thử lại" hoặc
  thao tác). Đã dùng ở:
  - Server: bảng chung `DataTablePanel`, bảng tài liệu quản trị, bảng Client đang kết nối, các bảng thống kê tài liệu.
  - Client: Bảng xếp hạng, Đóng góp, Thư viện tài liệu, các mục Học tập, Thông báo, Lịch sử cuộc gọi, lịch sử Nexora,
    bình luận, ba danh sách của Moderator Center.
  - Lỗi tải có nút "Thử lại" chạy đúng thao tác tải lại sẵn có. Không có nút khi thiếu quyền hoặc màn hình không có
    cách tải lại.
- **Bảng quản trị (§38)**: `DataTablePanel` có thêm:
  - Phân trang 100 dòng; sắp xếp trên toàn bộ dòng đã lọc trước khi chia trang.
  - Nút xóa nhanh ô tìm kiếm.
  - Menu chuột phải và phím Enter để xem chi tiết (`RowMenu`). Mục menu đi theo nút: ẩn theo quyền thì không hiện.
  - "Làm mới" kiêm "Thử lại"; xuất CSV đủ mọi trang.
  - Bảng tài liệu quản trị dùng chung `RowMenu`/`StateView`.
  - Thao tác nguy hiểm vẫn qua hộp xác nhận hoặc ô ghi chú bắt buộc bấm OK như trước (đã rà từng thao tác).
- **Trang "Tài khoản"** chuyển sang `DataTablePanel`:
  - Bộ lọc vai trò đủ 4 vai trò hệ thống (trước chỉ có USER/ADMIN).
  - Nút thao tác chỉ bấm được khi đã chọn dòng.
  - Sửa lỗi cũ: ảnh đại diện không hiện sau khi tải xong.
- **Điều hướng Client (§37)**: gộp "AI ASIAN" và "Học tập" thành mục **Nexora AI** với hai thẻ "Trò chuyện"/"Học tập".
  Thẻ "Học tập" chỉ hiện khi Server bật tính năng. Không thêm mục "Cài đặt" vì chưa có màn hình tương ứng.
- **Bố cục**:
  - Sửa chữ bị cắt: chú thích thẻ số liệu dashboard ở 1280px, ghi chú trang AI/Bảo mật (`InfoCardPanel` tự xuống dòng).
  - Dải dịch vụ dashboard không còn trống trước lần làm mới đầu.
  - Biểu đồ hoạt động không chồng nhãn trục khi cửa sổ thấp.
  - Nút sidebar Client có tên cho trình đọc màn hình.
  - Ảnh trang trí dưới sidebar Client không còn đè lên menu khi cửa sổ thấp (tự ẩn khi thiếu chỗ). Ở chế độ Tối ảnh hòa
    vào nền.
  - Nút chính bị vô hiệu dùng nền chìm thay vì nền xanh ngọc với chữ mờ không đọc được.
  - Khung cuộc gọi: viền "đang nói" và nhãn "mic tắt" dùng token riêng, luôn đủ tương phản trên nền video tối.

### Kiểm thử (máy này, JDK 17.0.12, Maven 3.9.15)
- `mvn -B -ntp test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/...`
  (MySQL thử nghiệm cục bộ, không phải database thật): **BUILD SUCCESS**.
  - Client **148/148** (GĐ7: 138). Server **350 test: 341 đạt, 9 bỏ qua, 0 lỗi** (GĐ7: 334). 9 test bỏ qua vẫn là các
    test opt-in cần database có dữ liệu thật hoặc Server E2E (`DatabaseReadOnly`, `GroupFeaturesReadOnly`,
    `MilestoneReadOnly`, `CommittedUpload`, `MySqlWorkflow`).
- Test mới hoặc mở rộng:

  | Test | Kiểm tra |
  |---|---|
  | `DesignTokensTest` | tương phản WCAG cả hai chế độ, màu đổi theo chế độ |
  | `ThemeHtmlTest` | đổi màu HTML khi đổi chế độ |
  | `HardcodedColorGuardTest` (Client, Server) | không còn màu viết cứng ngoài lớp theme |
  | `DataTablePanelTest` (+3) | phân trang + sắp xếp, trạng thái trống/lỗi/thử lại, menu chuột phải + Enter |
  | `UserManagementPanelTest`, `DocumentAdminPanelTest` | bộ lọc vai trò, nút theo dòng chọn, trạng thái, menu |
  | `ServerConfigTest` (+1) | `ui.theme` mặc định Sáng, chỉ nhận light/dark |
  | `ModeratorCenterPanelStateTest` | đang tải/trống/lỗi có "Thử lại", thiếu quyền thì không |
  | Test trạng thái các trang Client | Bảng xếp hạng, Đóng góp, Thư viện, Học tập, Thông báo, Lịch sử cuộc gọi, lịch sử Nexora |
  | `ServerThemeRenderTest`, `ClientThemeRenderTest` (cờ GUI) | xem dưới |

- **Chụp màn hình:**
  - 14 trang GUI Server; màn hình đăng nhập và 7 trang Client (Bảng tin, Tin nhắn, Nhóm học tập, Tài liệu, Nexora AI
    – Trò chuyện, Nexora AI – Học tập, Kiểm duyệt).
  - Mỗi trang ở 4 biến thể: Sáng/Tối × 1280×720 (tỉ lệ 1.0) và 1920×1080 (tỉ lệ 1.5); tổng 56 + 32 ảnh. Ảnh được vẽ
    theo tỉ lệ màn hình của máy test.
  - Test kiểm độ sáng nền đúng chế độ, không có nhãn hoặc nút bị cắt chữ.
  - `ClientThemeRenderTest` còn kiểm đổi chế độ khi đang chạy: chế độ được lưu, màu HTML đổi theo, popup đang ẩn cũng
    đổi; giá trị hỏng trong file thì về Sáng.
  - Đã xem ảnh bằng mắt và sửa thêm những lỗi test không bắt được (mục **Bố cục** ở trên; logo "Study" vô hình ở chế
    độ Tối do mã màu trong HTML).
- **Chưa chạy, và lý do:**
  - Chưa mở ứng dụng thật trên màn hình 100%/125%/150% của Windows; test chỉ mô phỏng tỉ lệ phóng bằng `flatlaf.uiScale`.
  - Không có trình đọc màn hình trên máy này; mới kiểm tên trợ năng bằng mã.
  - 9 test opt-in như trên.

### Việc cần chủ dự án làm
1. Mở Client và GUI Server trên màn hình thật (100%, 125%, 150% của Windows), đổi Sáng/Tối, xem các trang chính và
   cửa sổ cuộc gọi. Test tự động chỉ mô phỏng tỉ lệ phóng bằng `flatlaf.uiScale`.
2. Báo lại nếu muốn chỉnh sắc độ nào: chỉ sửa ở `DesignTokens`, không sửa từng View.
3. Còn từ các giai đoạn trước: V10–V15, workflow n8n GĐ4–6, secret AI, sao lưu, TLS, MySQL 3308 trên VPS.

### Tệp thay đổi
- `common`: thêm `ui/DesignTokens`, `ui/StateView`, `ui/ThemeHtml`.
- `server`:
  - thêm `view/ServerThemeManager`, `view/RowMenu`;
  - sửa `ServerTheme`, `DataTablePanel`, `UserManagementPanel`, `DocumentAdminPanel`, `DashboardPanel`, `ServerFrame`,
    `BarChartPanel`, `DocumentStatsPanel`, `InfoCardPanel`, `SettingsPanel`, `ServerController`,
    `ServerConfig`, `ServerApplication`;
  - test: `DesignTokensTest`, `ThemeHtmlTest`, `ServerThemeRenderTest`, `HardcodedColorGuardTest`,
    `UserManagementPanelTest`, `DocumentAdminPanelTest`; mở rộng `DataTablePanelTest`, `ServerConfigTest`.
- `client`:
  - thêm `view/component/ThemeManager`, biểu tượng `moon.svg`, `sparkles.svg`;
  - sửa `ClientApplication`, `MainTheme`, `AuthTheme`, `MainFrame`, `SidebarMenuButton` và khoảng 50 lớp View (thay màu
    viết cứng, dùng `StateView`);
  - test: `ClientThemeRenderTest`, `HardcodedColorGuardTest`, `ModeratorCenterPanelStateTest`, `StateViews` (hỗ trợ
    test); thêm test trạng thái trong `DocumentStatsPanelsTest`, `DocumentLibraryPanelTest`, `LearningPanelsTest`,
    `NotificationTextTest`, `CallHistoryDialogTest`, `AiAsianPanelTest`.
- `docs/`: thêm `UI_GUIDE.md`; cập nhật `UPGRADE_PLAN.md`.

## Đợt nâng cấp toàn diện — Giai đoạn 7 (20/12/2026) — XONG MÃ/TEST, CHỜ CẤU HÌNH SAO LƯU/TLS VÀ NGHIỆM THU

Nhánh `feature/phase7-backup-security` tách từ commit Giai đoạn 6 (`b638f88`). Các commit chỉ ở máy này: **chưa push, chưa động tới VPS,
database thật, Docker/n8n/Qdrant của máy AI.** Không có migration mới (V16 dự trù trong kế hoạch là không cần, lý do ở
`docs/DATABASE_MIGRATION.md`).

Hướng dẫn: `docs/BACKUP_RESTORE.md`, `docs/SECURITY_AUDIT.md`, `deploy/ai-stack/README.md`.

### Đã làm
- **Sao lưu (§27)**, gói `server/backup`:
  - `MySqlDumper` đọc toàn bộ bảng, trigger, view trong một snapshot nhất quán. Không dùng `mysqldump`, nên không cần
    cài thêm gì trên VPS.
  - Tệp zip gồm SQL, tệp người dùng (`posts`, `avatars`, `library`, `ai`), cấu hình đã che bí mật, tên biến môi trường
    (không có giá trị), snapshot Qdrant và workflow n8n (tùy chọn, không xuất credential).
  - `manifest.json` ghi SHA-256 từng mục và số dòng từng bảng; có thêm tệp `.sha256` và `.json` trạng thái bên cạnh
    tệp zip.
  - Sao lưu thủ công và theo lịch (mặc định 02:00, có chạy bù). Sau mỗi lần sao lưu theo lịch, Server khôi phục thử,
    chép ra ngoài máy chủ (kiểm lại SHA-256), rồi dọn bản cũ (30 ngày, luôn giữ tối thiểu 3 bản và bản đã khôi phục
    thử gần nhất).
  - Kiểm dung lượng trống trước khi sao lưu. Báo lỗi bằng sự kiện `BACKUP_FAILED` (Cao) và nhật ký Server.
- **Khôi phục (§28)**:
  - Kiểm checksum; hiện kế hoạch khôi phục (số dòng hiện tại so với số dòng sau khi khôi phục, cảnh báo schema khác,
    tệp thiếu).
  - Yêu cầu dừng TCP Server, gõ đúng tên bản sao lưu và nhập lại mật khẩu.
  - Tự sao lưu trước khi khôi phục; bật chế độ bảo trì; nạp SQL qua danh sách câu lệnh cho phép (`MySqlRestorer`).
    Nếu lỗi thì rollback database. Thư mục tệp cũ được đổi tên, không bị xóa.
  - Có khôi phục thử vào database riêng: tên database phải khác database thật và chứa
    restore/verify/test/scratch. Dữ liệu thử được xóa sau khi kiểm.
  - Server không bao giờ tự khôi phục vào production.
- **Chế độ bảo trì:** lưu bền ở `server-data/maintenance.json`. Khi bật, TCP chỉ nhận PING/CLIENT_HELLO/LOGOUT, File
  Server từ chối, HTTP nội bộ trả 503, lịch sao lưu không chạy.
- **`BackupTool`** (dòng lệnh): `verify`, `restore-test` (mật khẩu đọc từ biến môi trường), `extract` (chống zip-slip,
  chỉ giải nén vào thư mục trống).
- **TLS cho TCP 2006 và File 2007 (§31)**, ngay trên cổng cũ: Server nhận ra bắt tay TLS từ byte đầu tiên.
  - Chế độ `off` (mặc định, như cũ) / `optional` / `required`; chỉ TLS 1.3/1.2. Keystore PKCS12; mật khẩu lấy từ
    biến môi trường.
  - Client bật bằng `STUDYCONNECT_TLS=on`. Kiểm chứng chỉ bằng ghim SHA-256 hoặc truststore, có kiểm tên máy. Không có
    chế độ tin mọi chứng chỉ.
- **Mã hóa media UDP (§31)**: AES-256-GCM của JDK, chống replay, đầu-cuối giữa các Client.
  - Server cấp khóa ngẫu nhiên cho mỗi cuộc gọi; sự kiện phát cho cả nhóm không chứa khóa. Relay không giải mã.
  - Giao thức lên **v4**. Cuộc gọi có Client cũ tham gia chạy dạng rõ như trước. Client cũ xin vào cuộc gọi nhóm đã mã
    hóa được báo cần cập nhật.
  - Khi cuộc gọi có khóa, gói dạng rõ bị bỏ.
- **Giới hạn kết nối theo IP** cho TCP và File: mặc định 32 kết nối đồng thời và 120 kết nối mới mỗi phút. Kết nối bị
  từ chối ghi sự kiện `CONNECTION_LIMITED`; có thể gỡ chặn ở Trung tâm bảo mật.
- **Kiểm nội dung tệp tải lên (§32)**:
  - Đính kèm bài viết và ảnh đại diện nay cũng kiểm chữ ký tệp (trước chỉ kiểm phần mở rộng).
  - Gói Office bị từ chối khi có macro VBA hoặc ActiveX, dấu hiệu zip bomb, hoặc đường dẫn lạ bên trong; tệp doc/xls cũ
    bị từ chối khi có VBA. Đã thêm định dạng webp.
- **Xác thực lại (§30):** khôi phục dữ liệu yêu cầu nhập lại mật khẩu (audit `ADMIN_REAUTH`; lần sai được tính vào bộ
  chống dò mật khẩu).
- **Trung tâm bảo mật (§33)**, trang mới trên GUI Server (cần `SECURITY_VIEW`):
  - Tổng quan: số liệu, trạng thái TLS/chứng chỉ/sao lưu/bảo trì, cảnh báo.
  - Tìm sự kiện phía Server theo chữ, thời gian và mức độ.
  - IP và tài khoản đang bị chặn, có nút Gỡ chặn (cần `SECURITY_MANAGE`, audit `SECURITY_UNBLOCK`).
  - Phân tích bảo mật, chuyển từ trang Nhật ký kiểm toán sang.
- **Trang Sao lưu & khôi phục** trên GUI Server (cần `BACKUP_MANAGE`): danh sách bản sao lưu, lịch sử khôi phục và các
  thao tác, đều ghi audit `BACKUP_*` / `MAINTENANCE_*`. Hai trang mới dùng biểu tượng Lucide cùng kiểu với các trang
  hiện có.
- **Docker và cấu hình:**
  - `deploy/ai-stack/docker-compose.yml`: n8n 2.45.7, Qdrant, extractor; **không có Ollama**. Cổng bind `AI_BIND_IP`
    (mặc định 127.0.0.1). Volume external (dùng lại volume cũ). Có healthcheck, kèm `.env.example` và README chuyển đổi
    an toàn.
  - `deploy/vps/server.env.example` (mọi biến của Server).
  - `deploy/vps/mysql-compose.example.yml` (MySQL bind localhost, có mật khẩu). Không sửa `docker-compose.yml` đang chạy.
- **Rà soát bảo mật (§29):** `docs/SECURITY_AUDIT.md`, chỉ ghi phát hiện có bằng chứng trong repo. Phát hiện nghiêm
  trọng nhất là MySQL root không mật khẩu, cổng 3308 publish trên mọi địa chỉ; cần kiểm tra trên VPS.
- **Lỗi tìm được khi kiểm thử và đã sửa:**
  - Cấu hình có chữ tiếng Việt làm sao lưu lỗi `UnmappableCharacterException` (ghi bằng ISO-8859-1); nay ghi UTF-8.
  - `testRestore` cần kết nối database đang chạy, nên công cụ dòng lệnh không khôi phục thử được trên máy khác; nay
    so với tên database ghi trong manifest.
  - Ảnh đại diện không được kiểm chữ ký tệp (phát hiện khi rà soát).

### Kiểm thử (máy này, JDK 17.0.12, Maven 3.9.15)
- `mvn -B -ntp test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/...`: **BUILD SUCCESS**.
  - Client **138/138**. Server **334 test: 325 đạt, 9 bỏ qua, 0 lỗi**. 9 test bỏ qua là các test opt-in như trước: chỉ đọc
    database thật (`DatabaseReadOnly`, `GroupFeaturesReadOnly`, `MilestoneReadOnly`) và E2E (`CommittedUpload`, `MySqlWorkflow`).
  - Lần chạy trước khi thêm mã hóa media cũng đạt (Client 132, Server 330, 9 bỏ qua).
- Test mới (Server):

  | Test | Số test |
  |---|---|
  | `SqlScriptReaderTest` | 6 |
  | `BackupServiceTest` | 15 |
  | `BackupToolTest` | 1 |
  | `MaintenanceRouterTest` | 1 |
  | `ServerTlsTest` | 3 (TLS và Client cũ cùng cổng, `required` từ chối dạng rõ, keystore sai) |
  | `ConnectionGuardTest` | 2 |
  | `BackupMySqlTest` | 3 |

  `BackupMySqlTest` chạy trên MySQL nháp. Nó sao lưu rồi khôi phục **từng giá trị** gồm emoji, nhị phân, JSON,
  TIMESTAMP(3), BIT, DECIMAL, ENUM và cột sinh, cùng trigger, view, khóa ngoại và AUTO_INCREMENT. Nó cũng kiểm khôi
  phục thật và rollback, và khôi phục thử schema StudyConnect V15 thật, cả qua `BackupTool`.
- Test bổ sung (Server): `LoginRateLimiterTest` +1, `AdminConsoleServiceTest` +1, `DocumentTransferHandlerTest` +1,
  `GroupMediaRouterTest` +1, `GroupCallServiceTest` +2, `ClientConnectionManagerTest` +1. `ServerMenuSmokeTest` kiểm
  14 mục menu và các tab của hai trang mới.
- Test mới (Client):
  - `ClientTlsTest` 3: ghim đúng/sai, kiểm tên máy, chứng chỉ tự ký.
  - `MediaEncryptionTest` 5: mã hóa; phát hiện sửa gói, sai kênh, sai người gửi; replay; cửa sổ; vào lại cuộc gọi;
    giới hạn kích thước relay.
  - `VideoTransportTest` +1: gửi hình mã hóa thật qua UDP loopback; bên sai khóa không hiện được hình.
- MySQL 8.0.44 nháp (127.0.0.1:3399): database tạm `sc_backup_*` được xóa sau test.
- Compose: kiểm cú pháp YAML và kiểm mọi cổng mặc định bind 127.0.0.1, không có service Ollama.
- Quét bí mật trên toàn bộ thay đổi: không có mật khẩu, token hay khóa thật; không có `.env` thật.
- **Chưa chạy, và lý do:**
  - `docker compose config/up`: máy này không có Docker.
  - Sao lưu/khôi phục trên MySQL 8.4 của VPS, snapshot Qdrant và export n8n thật: không truy cập VPS/máy AI. Test chỉ
    dùng dịch vụ giả cho phần Qdrant/n8n.
  - TLS qua Internet với chứng chỉ thật; gọi thoại/video mã hóa giữa nhiều máy thật.
  - Nghiệm thu GUI bằng tay.

### Việc cần chủ dự án làm
1. **Kiểm tra MySQL trên VPS** (`docs/SECURITY_AUDIT.md`, mục 1): nếu cổng 3308 mở ra Internet thì xử lý trước tiên.
2. Sao lưu:
   - Tạo database khôi phục thử và tài khoản riêng; đặt `STUDYCONNECT_BACKUP_VERIFY_DB_*`.
   - Đặt thư mục ngoài máy chủ `STUDYCONNECT_BACKUP_OFFSITE_DIR` (tùy chọn).
   - Đặt `NEXORA_N8N_API_URL/KEY` và `NEXORA_QDRANT_*` nếu muốn sao lưu cả n8n/Qdrant.
   - Trên GUI Server bấm **Sao lưu ngay** rồi **Khôi phục thử** (`docs/BACKUP_RESTORE.md`).
3. TLS:
   - Tạo keystore bằng `keytool`, đặt `STUDYCONNECT_TLS_KEYSTORE(_PASSWORD)` và `server.tls.mode=optional`.
   - Phát hành Client có `STUDYCONNECT_TLS=on` và `STUDYCONNECT_TLS_PIN`.
   - Khi mọi Client đã cập nhật, chuyển sang `required`.
4. Phát hành Client mới (giao thức v4) cho mọi người để cuộc gọi được mã hóa. Thử gọi 1–1 và gọi nhóm giữa hai máy thật.
5. Máy AI (tùy chọn): chuyển sang `deploy/ai-stack` theo README, sau khi sao lưu workflow và snapshot Qdrant.
6. Còn từ các giai đoạn trước: V10–V15, workflow GĐ4–6, secret nội bộ AI, `ai.http.bind.host` = IP Tailscale.

### Tệp thay đổi
- `common`: thêm `MediaCrypto`; sửa `ProtocolInfo` (v4), `GroupMediaPacket`, `CallDTO`, `GroupCallDTO`.
- `server`:
  - thêm `backup/*`: `BackupService`, `BackupScheduler`, `BackupSettings`, `BackupManifest`, `BackupRecord`,
    `BackupException`, `BackupTool`, `MaintenanceMode`, `MySqlDumper`, `MySqlRestorer`, `RemoteExports`,
    `SqlScriptReader`;
  - thêm `network/guard/ServerTls`, `network/guard/ConnectionGuard`, `controller/SecurityBackupPages`,
    `view/SecurityCenterPanel`, `view/BackupPanel`, biểu tượng `database.svg`, `lock.svg`;
  - sửa `ServerController`, `ServerFrame`, `AuditPanel`, `RequestRouter`, `ClientHandler`, `TCPServer`,
    `ClientConnectionManager`, `FileTransferServer`, `FileUploadHandler`, `DocumentTransferHandler`,
    `InternalAiHttpServer`, `GroupCallService`, `AdminConsoleService`, `LoginRateLimiter`, `AuthService`,
    `SecurityEventDAO`, `AuditLogDAO`, `UserDAO`, `ServerConfig`;
  - test: các test ở trên.
- `client`:
  - thêm `network/ClientTls`, `network/udp/MediaEncryption`;
  - sửa `TCPClient`, `FileTransferClient`, `AudioCallService`, `VideoTransport`, `GroupAudioSession`,
    `GroupVideoSession`, `CallController`, `GroupCallController`;
  - test `ClientTlsTest`, `MediaEncryptionTest`, `VideoTransportTest`.
- `deploy/ai-stack/` (compose, `.env.example`, README); `deploy/vps/` (`server.env.example`, `mysql-compose.example.yml`).
- `docs/`: thêm `BACKUP_RESTORE.md`, `SECURITY_AUDIT.md`; cập nhật `RBAC_GUIDE.md`, `DATABASE_MIGRATION.md`,
  `UPGRADE_PLAN.md`.

## Đợt nâng cấp toàn diện — Giai đoạn 6 (20/12/2026) — XONG MÃ/TEST, CHỜ ÁP DỤNG V15, IMPORT WORKFLOW 07/08 VÀ NGHIỆM THU

Nhánh `feature/phase6-ai-moderation` tách từ commit Giai đoạn 5 (`0ecd6fc`). Commit cục bộ, **chưa push, chưa động tới VPS,
n8n, Ollama, Qdrant hoặc database thật.** Hướng dẫn: `docs/AI_ADMIN_GUIDE.md`, `n8n/README.md` (mục "Workflow hỗ trợ quản trị v3").

### Đã làm
- **Migration V15** (`V15__ai_insight.sql`, cũng thêm vào `database.sql`): `ai_moderation_reviews` (đề xuất kiểm duyệt) và
  `ai_security_reports` (báo cáo bảo mật). Chỉ thêm bảng, chạy lại an toàn. `SchemaStatus` yêu cầu V15 (bổ sung luôn mô tả V14
  còn thiếu từ GĐ5); `SchemaFeatures.aiInsight()` tự bật trong 60 giây.
- **Nexora gợi ý kiểm duyệt (§22)** – `service/insight/InsightService`:
  - Cần `REPORT_HANDLE` (xem: `REPORT_VIEW`); báo cáo phải đang mở; một phân tích đang chạy mỗi báo cáo; 30 yêu cầu/giờ mỗi người;
    không tính vào hạn mức hỏi đáp cá nhân. Ghi `audit_logs` (`MODERATION_AI_ANALYZE`) và `ai_jobs` (loại `MODERATION`).
  - Bằng chứng do Server đếm: báo cáo cùng nội dung, người báo cáo, tuổi/trạng thái tài khoản, tần suất đăng, nội dung trùng 7 ngày,
    lịch sử cảnh báo/hạn chế/ẩn-xóa, số lần bị báo cáo 90 ngày, số liên kết, tài liệu chưa lập chỉ mục. Không đọc email.
  - `SecretRedactor` che mật khẩu, token, grant AI, JWT, chuỗi kết nối có mật khẩu, khóa riêng, chuỗi hex/base64 dài trước khi gửi.
  - `InsightValidator` kiểm tra lại nhãn, mức độ, độ tin cậy, đề xuất; "không vi phạm" luôn đi với "không cần xử lý". Phạm vi đã đọc
    (toàn bộ / trích đoạn / chỉ mô tả) do Server xác định lại.
  - **AI không xử lý gì**: dịch vụ không có quyền gọi ModerationService; kiểm duyệt viên vẫn tự bấm nút. Quyết định cuối cùng được
    đối chiếu từ `moderation_actions` (thao tác mạnh nhất sau lúc yêu cầu) để tính tỉ lệ trùng đề xuất.
- **Phân tích bảo mật (§23)** – `SecuritySignals`: 12 luật cố định trên `security_events` (dò mật khẩu theo IP, thử nhiều tài khoản,
  một tài khoản bị thử từ nhiều IP, thành công sau nhiều lần sai, tài khoản quản trị đăng nhập từ IP mới, bị tạm chặn, thử tài
  khoản bị khóa, dò quyền, đăng nhập quản trị bị từ chối, tải tệp bị từ chối, kết nối File Server bất thường, cấp quyền quản trị).
  Mức rủi ro theo luật; AI chỉ viết báo cáo (Markdown: tóm tắt, phát hiện, giải thích, đề xuất khắc phục, báo cáo sự cố), không
  quyết định chặn/cho phép. Báo cáo lưu kèm đúng dữ liệu đã gửi, xem/xuất Markdown (ghi audit `SECURITY_REPORT_EXPORT`).
  - Server ghi thêm sự kiện: `LOGIN_SUCCEEDED` (INFO), `UPLOAD_REJECTED`, `FILE_CONNECTION_REJECTED/ABORTED` (File Server báo lỗi
    qua `setFailureListener`); `SecurityEventThrottle` gộp sự kiện lặp trong 1 phút để không bị ghi ồ ạt khi bị dội.
- **Dashboard AI (§24)** – GUI Server → Quản lý Nexora AI → Tổng quan: model, trạng thái n8n/Ollama/Qdrant/extractor, hàng đợi,
  hạn mức, số yêu cầu 24 giờ/7 ngày (thành công/lỗi/hủy/thời gian trung bình) và theo loại từ `ai_jobs`, tài liệu đã lập chỉ
  mục/đang xử lý/lỗi, trang OCR, số tóm tắt/đề/thẻ đã tạo, URL workflow. Tab mới **Theo người dùng** (`ai_usage` 30 ngày). Token/chi
  phí ghi "Không hỗ trợ" (Ollama qua n8n không trả về), không ước lượng. Sửa `AiJobDAO.summarySince` dùng `DatabaseTime`.
- **Giao thức v3** (`FEATURE_AI_MODERATION`): `MODERATION_AI_ANALYZE`, `MODERATION_AI_REVIEWS`; sự kiện `MODERATION_AI_UPDATED` chỉ
  gửi cho người yêu cầu. Client cũ nhận lời nhắc cập nhật.
- **Client – Moderator Center**: thẻ **Nexora gợi ý** trong chi tiết báo cáo (chỉ hiện khi Server bật): nhận định, mức độ, độ tin
  cậy, đề xuất, lý do, dấu hiệu Server đếm, phạm vi đã đọc, quyết định cuối cùng; nút Phân tích bằng Nexora / Phân tích lại theo
  quyền và trạng thái; luôn ghi "AI chỉ gợi ý, có thể sai".
- **GUI Server**: Kiểm duyệt → nút **Nexora gợi ý** và tab **Đề xuất của Nexora** (lọc theo trạng thái, trùng/khác quyết định, tỉ
  lệ trùng); Nhật ký kiểm toán → tab **Phân tích bảo mật** (khoảng 1 giờ–7 ngày, phát hiện, báo cáo AI, xem/xuất Markdown).
- **n8n – đủ 8 workflow (§25–26)**: thêm `07 - Content Moderation (v3)` (đọc thêm trích đoạn Qdrant đúng tài liệu nếu đã lập chỉ
  mục, `format` JSON schema, chống prompt injection bằng thẻ dữ liệu) và `08 - Security Analysis (v3)`. Sinh từ `n8n/code/insight`
  bằng `build-workflows.mjs`, không chứa credential, không tự kích hoạt, timeout 290 giây. Thêm `n8n/.env.example`; README giải
  thích số workflow (8 tệp, không dùng sub-workflow) và hướng dẫn import từng bước.
- `.gitignore` chặn `.env`/`*.env` (vẫn cho phép `*.env.example`).
- **Lỗi tìm được khi kiểm thử và đã sửa:** `InsightValidator` ném `NullPointerException` khi model không trả trường `coverage`
  (`Set.of(...).contains(null)`), làm đề xuất bị đánh dấu thất bại. Phát hiện nhờ test qua socket.

### Kiểm thử (máy này, JDK 17.0.12, Maven 3.9.15, Node 24.14)
- `mvn -B -ntp test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/...`: **BUILD SUCCESS**.
  - Client **129/129**. Server **296 test, 287 đạt, 9 bỏ qua (các test chỉ-đọc trên database thật, opt-in như trước), 0 lỗi**.
  - Lần chạy đầu có 1 lỗi: `ServerMenuSmokeTest` ghi cứng danh sách tab trang Kiểm duyệt, chưa có tab mới "Đề xuất của Nexora".
    Đã cập nhật test, kiểm thêm tab "Phân tích bảo mật" và "Theo người dùng", rồi chạy lại toàn bộ.
  - Mới (Server): `SecretRedactorTest` 3, `InsightValidatorTest` 6, `SecuritySignalsTest` 5, `SecurityEventThrottleTest` 2,
    `InsightServiceTest` 10, `ModerationAiSocketTest` 3 (TCP thật), `InsightMySqlTest` 4 (MySQL nháp có V15).
  - Mới (Client): `ModeratorCenterPanelTest` +3 (thẻ Nexora, quyền nút phân tích), `ModerationControllerTest` 3 (Server giả: tải đề
    xuất, yêu cầu phân tích, sự kiện cập nhật, lỗi Server, Server cũ không nhận lệnh AI, không gửi thao tác xử lý).
- `node --test n8n/tests/*.test.mjs` (chat, ingest, learn, insight): **45/45**. Mới `insight.test.mjs` 9: kiểm tra đầu vào, bỏ khóa
  thống kê lạ, thẻ dữ liệu giả trong nội dung bị gỡ, trích đoạn Qdrant theo thứ tự và giới hạn, phạm vi đọc, chuẩn hóa nhãn, JSON
  hỏng → 502, model chưa cài → 422, cấu hình webhook/timeout/không credential.
- `node n8n/tools/validate-workflows.mjs`: 10 tệp `ok` (8 v3 + 2 v2; v2 vẫn cảnh báo tham chiếu credential id như trước).
  `build-workflows.mjs --check`: không lệch.
- MySQL 8.0.44 nháp (127.0.0.1:3399): chạy V15 hai lần (chạy lại an toàn). Dữ liệu thử của `InsightMySqlTest` đã được xóa sau khi chạy.
- Quét bí mật trên toàn bộ thay đổi: không có token, mật khẩu, khóa, IP/cổng viết cứng trong mã chính; không có `.env` thật.
- Ảnh kiểm tra bố cục (render offscreen 1:1): thẻ Nexora gợi ý trong Moderator Center, tab Đề xuất của Nexora, tab Phân tích bảo mật.
- **Chưa chạy, và lý do:**
  - Workflow 07/08 trong n8n thật với Ollama/Qdrant: máy này không truy cập được máy AI.
  - Chất lượng nhận định và báo cáo của Qwen 3.5 9B: cần chạy trên máy AI với báo cáo thật, rồi xem tỉ lệ trùng trong tab
    Đề xuất của Nexora.
  - Không chạy V15 trên MySQL 3308 hoặc VPS: cần bạn xác nhận và sao lưu. Chưa nghiệm thu GUI bằng tay trên nhiều máy.

### Việc cần chủ dự án làm
1. Áp dụng V15 sau V10–V14 (`docs/DATABASE_MIGRATION.md`).
2. n8n: sao lưu workflow đang chạy, import `studyconnect-v3-content-moderation.json` và `studyconnect-v3-security-analysis.json`,
   gán Header Auth cho node Webhook (và `api-key` cho `Scroll Document` nếu Qdrant có khóa), kích hoạt (`n8n/README.md`).
3. VPS: đặt `NEXORA_MODERATION_URL`, `NEXORA_SECURITY_URL` (qua Tailscale). Nếu đổi `ai.insight.timeout.seconds`, chỉnh cả timeout
   workflow trong n8n.
4. Còn từ các giai đoạn trước: V10–V14, workflow GĐ4/GĐ5, đổi secret nội bộ AI, `ai.http.bind.host` = IP Tailscale, extractor có
   Tesseract/LibreOffice, `STUDYCONNECT_NUM_CTX`/`STUDYCONNECT_OLLAMA_THINK=false`.
5. Nghiệm thu theo mục "Triển khai" và "Kiểm thử" trong `docs/AI_ADMIN_GUIDE.md`.

### Tệp thay đổi
- `common`: thêm `AiReviewDTO`; sửa `ActionType`, `ProtocolInfo`, `ServerEventType`.
- `server`:
  - thêm `service/insight/*` (`InsightService`, `InsightSettings`, `InsightValidator`, `SecretRedactor`, `SecuritySignals`),
    `InsightStore`, `InsightDAO`, `security/SecurityEventThrottle`, `V15__ai_insight.sql`;
  - sửa `RequestRouter`, `ActionPermissions`, `AiGateway` (đích `INSIGHT`), `AuthService`, `FileTransferServer`, `ServerController`,
    `ModerationPanel`, `AuditPanel`, `AiMonitorPanel`, `DataTablePanel`, `AiJobStore/DAO`, `SchemaFeatures`, `SchemaStatus`,
    `ServerConfig`, `database.sql`;
  - test: thêm `InMemoryInsightStore` và các test ở trên; sửa `ServerMenuSmokeTest`.
- `client`: thêm `view/moderation/NexoraReviewCard`, test `ModerationControllerTest`; sửa `ModeratorCenterPanel`,
  `ModerationController`, `ModerationClientService`, `ModeratorCenterPanelTest`.
- `n8n`: thêm `code/insight/*`, `tests/insight.test.mjs`, `.env.example`, 2 tệp `workflows/studyconnect-v3-{content-moderation,security-analysis}.json`;
  sửa `tools/build-workflows.mjs`, `README.md`.
- Khác: `.gitignore`, `.github/workflows/ai-ci.yml` (chạy thêm `insight.test.mjs`); `docs/`: thêm `AI_ADMIN_GUIDE.md`, cập nhật
  `DATABASE_MIGRATION.md` (V15), `NEXORA_AI_GUIDE.md`, `RBAC_GUIDE.md`, `UPGRADE_PLAN.md`.

## Đợt nâng cấp toàn diện — Giai đoạn 5 (20/12/2026) — XONG MÃ/TEST, CHỜ ÁP DỤNG V14, IMPORT WORKFLOW VÀ NGHIỆM THU

Nhánh `feature/phase5-ai-learning` tách từ commit Giai đoạn 4 (`2f05ed4`). Commit cục bộ, **chưa push, chưa động tới VPS, n8n,
Ollama, Qdrant hoặc database thật.** Hướng dẫn: `docs/AI_LEARNING_GUIDE.md`, `n8n/README.md` (mục "Workflow học tập v3").

### Đã làm
- **Migration V14** (`V14__ai_learning.sql`, cũng thêm vào `database.sql`): 10 bảng mới cho tóm tắt, đề/câu hỏi/bài làm/câu trả lời,
  bộ thẻ/thẻ/lịch ôn/nhật ký ôn, tùy chọn gợi ý. Chỉ thêm bảng, chạy lại an toàn. `SchemaStatus` yêu cầu V14;
  `SchemaFeatures.aiLearning()` tự bật trong 60 giây.
- **Server – `service/learning`:**
  - `LearningGenerator`: hàng đợi riêng (làn LEARNING của `AiGateway`, không chặn câu hỏi chat). Kiểm tra quyền nguồn qua
    `AiAccess` hoặc quyền sở hữu hội thoại, quota ngày dùng chung với chat, grant ngắn hạn đúng nguồn. Hủy được cả khi đang gọi
    HTTP. Khi khởi động lại, đánh dấu yêu cầu dở là thất bại. Đẩy kết quả bằng `LEARNING_UPDATED`.
  - `LearningContentValidator`: kiểm tra JSON model trả về trước khi lưu: lựa chọn, đáp án, câu trùng, độ dài, trang. Nếu còn dưới
    một nửa số mục hợp lệ thì từ chối cả yêu cầu.
  - `QuizService`: chế độ Kiểm tra không gửi đáp án/giải thích trước khi nộp; chế độ Luyện tập trả đáp án từng câu và khóa câu đã
    trả lời. Server chấm điểm. Có làm tiếp, làm lại và lịch sử.
  - `FlashcardService` + `SpacedRepetition`: tự tạo/sửa/xóa thẻ, lịch ôn kiểu SM-2 rút gọn tính ở Server, ghi từng lượt ôn.
  - `RecommendationService`: phần thống kê bằng SQL đúng quyền xem của thư viện; phần nội dung tương tự qua Qdrant chạy nền, cache
    30 phút. Lịch sử xem/tải **chỉ dùng khi người dùng bật**. Mọi kết quả được kiểm tra lại quyền xem, kèm lý do gợi ý.
  - `LearningService`: danh sách/chi tiết/đổi tên/xóa, thống kê 7 ngày và chuỗi ngày học (SQL), trạng thái workflow.
- **Sửa lỗi phát hiện khi làm V14:**
  - So sánh mốc thời gian Java với cột MySQL tự ghi giờ dùng `DatabaseTime` (`NOW(3) - INTERVAL ? MICROSECOND`), không phụ thuộc
    `serverTimezone`. Áp dụng cho `AiJobDAO`/`AiConversationDAO` của V13.
  - Phục hồi lúc khởi động (`failInterrupted`/`failPending`) chỉ đánh dấu yêu cầu tạo **trước** lúc khởi động, không chạm vào
    yêu cầu mới.
  - `AiGateway`:
    - tách làn INTERACTIVE/LEARNING/BACKGROUND, mỗi đích có bộ ngắt mạch riêng;
    - `HttpAiTransport` trả 422 thành lỗi REJECTED kèm thông báo của workflow (không thử lại).
- **Giao thức v3** (`FEATURE_AI_LEARNING`): `LEARNING_*`, `SUMMARY_*`, `QUIZ_*`, `FLASHCARD_*`, `RECOMMENDATION_LIST`; sự kiện
  `LEARNING_UPDATED`. Quyền:
  - tóm tắt: `AI_CHAT`;
  - tạo đề: `AI_GENERATE_QUIZ`;
  - tạo thẻ: `AI_GENERATE_FLASHCARD`;
  - gợi ý: `DOCUMENT_DOWNLOAD`;
  - phần còn lại: đăng nhập, chỉ chạm dữ liệu của chính mình.
- **n8n v3 – 4 workflow mới** (sinh từ `n8n/code/learn` bằng `tools/build-workflows.mjs`, không chứa credential):
  - **Tóm tắt**: đọc hết tài liệu theo trang (OCR khi cần), chia phần theo `STUDYCONNECT_NUM_CTX`, ghi chú từng phần, gộp theo nhóm,
    rồi viết bản cuối. Trả về phạm vi thật (`pagesCovered/pagesTotal`, số phần, trang OCR, bị cắt). Dừng nếu dưới 80% số phần
    thành công. Có 8 kiểu tóm tắt và 3 ngôn ngữ.
  - **Trắc nghiệm / Thẻ ghi nhớ**: nguồn là tài liệu, tệp, chủ đề hoặc hội thoại. Chọn đoạn rải đều theo khoảng trang. Model được
    gọi lần lượt từng phần với `format: json`, rồi chuẩn hóa đáp án, bỏ trùng, kiểm tra trang.
  - **Gợi ý**: kiểm tra grant `openScope`, tạo embedding hồ sơ quan tâm, tìm trong Qdrant theo `source_type=document`, lấy điểm cao
    nhất theo tài liệu, loại tài liệu đã xem.
  - Chung: xác thực webhook, mã lỗi 400/422/503 nhất quán, correlation ID, giới hạn thời gian theo Server, `think` mặc định tắt
    (`STUDYCONNECT_OLLAMA_THINK`).
- **Client – trang Học tập** (menu "Học tập", chỉ hiện khi Server có tính năng):
  - Tab **Tóm tắt**: hiện phạm vi đã đọc, cảnh báo khi bị cắt hoặc có trang OCR. Hiển thị Markdown/công thức an toàn. Có Sao chép,
    tạo đề/thẻ từ bản tóm tắt.
  - Tab **Trắc nghiệm**: làm bài, thanh tiến độ, bảng câu, phím tắt, Kiểm tra/Luyện tập, nộp bài, xem lại có lọc câu sai, làm tiếp,
    làm lại, lịch sử.
  - Tab **Thẻ ghi nhớ**:
    - tạo bằng AI hoặc tự tạo; thêm/sửa/xóa thẻ;
    - ôn thẻ đến hạn / tất cả / thẻ chưa nhớ;
    - lật thẻ bằng Space; tự đánh giá bằng phím 1/2, chờ Server ghi rồi mới chuyển thẻ;
    - chỉ số Tổng thẻ / Đến hạn / Mới / Đã thuộc.
  - Tab **Gợi ý tài liệu**: chủ đề quan tâm, ô bật dùng lịch sử, lý do gợi ý, Xem trước, Học với Nexora.
  - Tab **Thống kê**: 12 chỉ số và biểu đồ 7 ngày từ Server ("--" khi chưa có dữ liệu, không hiện số giả).
  - Hộp thoại tạo nội dung: chọn nguồn từ thư viện/tệp/chủ đề/hội thoại, đặt tùy chọn, kiểm tra dữ liệu nhập trước khi gửi.
  - Lối vào khác: nút **Học với Nexora** trong thư viện (cả tab Tài liệu của nhóm); mục **Tạo thẻ / Tạo đề từ cuộc trò chuyện**
    trong menu lịch sử Nexora.
  - `MainFrame` mở trang Nexora theo tên trang, không theo vị trí menu, nên không lệch khi thêm menu mới.
- **GUI Server:** mục Dịch vụ ghi trạng thái 4 URL workflow học tập. Trang Quản lý Nexora AI có nhãn cho các loại việc học tập.

### Kiểm thử (máy này, JDK 17.0.12, Maven 3.9.15, Node 24.14)
- `mvn -B -ntp test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/...`: **BUILD SUCCESS**.
  - Client **123/123**. Mới: `LearningPanelsTest` 10, `LearningControllerTest` 7 (Server giả: tải trang, tạo tóm tắt, bị từ chối,
    sự kiện xong việc, gợi ý ngữ nghĩa, đóng controller).
  - Server **263 test, 254 đạt, 9 bỏ qua (opt-in như trước), 0 lỗi**. Mới:
    - `LearningContentValidatorTest` 7, `SpacedRepetitionTest` 4, `LearningServiceTest` 15, `LearningSocketTest` 4;
    - `LearningMySqlTest` 5 trên MySQL nháp.
    - `AiMySqlTest` 3/3 (sửa theo chữ ký phục hồi mới), `AiChatServiceTest`, `ActionPermissionsTest`, `NexoraConversationSocketTest`,
      `ServerMenuSmokeTest` vẫn đạt.
- `node --test n8n/tests/chat.test.mjs n8n/tests/ingest.test.mjs n8n/tests/learn.test.mjs`: **36/36**. Mới: `learn.test.mjs` 21, chạy
  từng Code node bằng dữ liệu giả lập. Các tình huống:
  - tài liệu dài 40 trang được đọc hết; tài liệu bị cắt;
  - phần lỗi làm giảm phạm vi; dưới 80% thì 503; model sai tên;
  - chọn đoạn theo khoảng trang; chuẩn hóa đáp án; bỏ trùng;
  - xếp hạng gợi ý; ngân sách ký tự theo `num_ctx`.
- `node n8n/tools/validate-workflows.mjs`: 8 workflow `ok` (bản v2 vẫn có cảnh báo tham chiếu credential id như trước).
  `build-workflows.mjs --check`: không lệch mã nguồn.
- MySQL 8.0.44 nháp (127.0.0.1:3399): múi giờ phiên +07:00, trong khi URL JDBC ghi `serverTimezone=UTC`, để tái hiện lệch múi giờ.
  Chạy V14 hai lần; `LearningMySqlTest` 5/5 (hạn ôn, phục hồi lúc khởi động), `AiMySqlTest` 3/3.
- Ảnh kiểm tra bố cục (render offscreen, tỉ lệ 1:1): 5 tab Học tập và hộp thoại tạo đề/tóm tắt. Đã sửa dòng mô tả thừa dấu "•"
  và chữ "Không có nguồn" ở bộ thẻ tự tạo.
- **Chưa chạy, và lý do:**
  - 4 workflow học tập trong n8n thật với Ollama/Qdrant: máy này không truy cập được máy AI.
  - Chất lượng đề/thẻ/tóm tắt do Qwen 3.5 9B sinh ra, thời gian tóm tắt tài liệu dài thật trên GPU của máy AI: cần chạy trên máy AI.
  - OCR thật trên tài liệu scan (Tesseract chưa cài trên máy này).
  - Không chạy V14 trên MySQL 3308 hoặc VPS: cần bạn xác nhận và sao lưu. Chưa nghiệm thu GUI bằng tay trên nhiều máy.

### Việc cần chủ dự án làm
1. Áp dụng V14 sau V10–V13 (`docs/DATABASE_MIGRATION.md`).
2. n8n: import 4 workflow học tập, gán credential (Header Auth của webhook, Ollama/Qdrant nếu dùng credential), kích hoạt
   (`n8n/README.md`). Không cần tắt workflow đang chạy.
3. VPS: đặt `NEXORA_SUMMARY_URL`, `NEXORA_QUIZ_URL`, `NEXORA_FLASHCARD_URL`, `NEXORA_RECOMMEND_URL`. Nếu đổi `ai.summary.timeout.seconds`
   hoặc `ai.learning.timeout.seconds`, chỉnh cả "Timeout Workflow" trong n8n.
4. Máy AI: giữ `STUDYCONNECT_NUM_CTX` đúng `num_ctx` model chạy được (mặc định 8192). Để `STUDYCONNECT_OLLAMA_THINK=false` trừ khi
   muốn model "suy nghĩ" (chậm hơn nhiều).
5. Còn từ các giai đoạn trước: V10–V13, cấu hình máy AI/n8n theo GĐ4, đổi secret nội bộ AI, `ai.http.bind.host` = IP Tailscale.
6. Nghiệm thu theo mục "Triển khai và nghiệm thu" trong `docs/AI_LEARNING_GUIDE.md`.

### Tệp thay đổi
- `common`:
  - thêm `LearningCommandDTO`, `LearningSourceDTO`, `LearningEventDTO`, `LearningStatusDTO`, `LearningStatsDTO`, `AiSummaryDTO`,
    `QuizDTO`, `QuizQuestionDTO`, `QuizAttemptDTO`, `FlashcardDTO`, `FlashcardDeckDTO`, `RecommendationDTO`;
  - sửa `ActionType`, `ProtocolInfo`, `ServerEventType`.
- `server`:
  - thêm `service/learning/*`, `LearningStore`, `LearningDAO`, `DatabaseTime`, `V14__ai_learning.sql`;
  - sửa `RequestRouter`, `ActionPermissions`, `SchemaFeatures`, `SchemaStatus`, `ServerConfig`, `ServerController`, `AiMonitorPanel`,
    `AiGateway`, `HttpAiTransport`, `AiHealthMonitor`, `AiChatService`, `AiJobStore/DAO`, `AiConversationStore/DAO`, `database.sql`;
  - test: thêm `InMemoryLearningStore` và các test ở trên; sửa `InMemoryAiJobStore`, `InMemoryAiConversationStore`, `AiMySqlTest`.
- `client`:
  - thêm `LearningClientService`, `LearningController`, `view/learning/*` (`LearningPage`, `LearningUi`, `LearningGenerateDialog`,
    `SummaryPanel`, `QuizPanel`, `QuizPlayer`, `FlashcardPanel`, `FlashcardStudy`, `RecommendationPanel`, `LearningStatsPanel`) và test;
  - sửa `MainFrame`, `AuthController`, `DocumentLibraryPanel`, `AiAsianPanel`, `AiMessageView`.
- `n8n`:
  - thêm `code/learn/*`, `tests/learn.test.mjs`, 4 tệp `workflows/studyconnect-v3-{summarize-document,generate-quiz,generate-flashcard,recommend-document}.json`;
  - sửa `code/shared/config.js`, `tools/build-workflows.mjs`, `README.md`; sinh lại 2 workflow v3 cũ vì `config.js` đổi.
- Khác:
  - `.github/workflows/ai-ci.yml` (chạy thêm `learn.test.mjs`);
  - `docs/`: thêm `AI_LEARNING_GUIDE.md`; cập nhật `DATABASE_MIGRATION.md` (V14), `RBAC_GUIDE.md`, `UPGRADE_PLAN.md`.

## Đợt nâng cấp toàn diện — Giai đoạn 4 (20/12/2026) — XONG MÃ/TEST, CHỜ ÁP DỤNG V13, CẤU HÌNH MÁY AI VÀ NGHIỆM THU

Nhánh `feature/phase4-ai` tách từ commit Giai đoạn 3 (`5dcc9ba`). Commit cục bộ, **chưa push, chưa động tới VPS, n8n, Ollama, Qdrant
hoặc database thật.** Hướng dẫn: `docs/NEXORA_AI_GUIDE.md`, `n8n/README.md`, `ai-document-extractor/README.md`.

### Đã làm
- **Migration V13** (`V13__nexora_ai.sql`, cũng thêm vào `database.sql`): `ai_conversations`, `ai_messages`, `ai_jobs`, `ai_usage`,
  `ai_document_index`. Chỉ thêm bảng, chạy lại an toàn. `SchemaStatus` yêu cầu V13; `SchemaFeatures.nexoraAi()` tự bật trong 60 giây.
- **Server – `service/ai`:**
  - `AiGateway`: 2 làn (câu hỏi ưu tiên hơn lập chỉ mục), giới hạn hàng đợi và số câu chờ mỗi người, thử lại có giới hạn chỉ cho lỗi
    tạm thời, bộ ngắt mạch riêng CHAT/INGEST, hủy được cả khi đang gọi HTTP, ghi lỗi gần đây.
  - `AiChatService`: hội thoại lưu ở Server (danh sách/tìm/xem/đổi tên/xóa), gửi/hủy/thử lại, quota ngày, lịch sử có giới hạn, grant
    ngắn hạn theo đúng nguồn, kiểm tra lại nguồn trích dẫn trước khi lưu (chặn câu trả lời dựa trên nguồn không được xem), phục hồi
    yêu cầu dở khi khởi động lại, đẩy kết quả bằng `AI_JOB_UPDATED`.
  - `AiAccess`: một chỗ duy nhất quyết định nguồn AI được dùng (tệp AI riêng, tệp bài viết, tài liệu thư viện).
  - `AiIndexingService`: đồng bộ thư viện ↔ Qdrant (duyệt → index, xóa → remove, ẩn → chặn lúc hỏi), nạp bù, lập chỉ mục lại.
  - `AiHealthMonitor`: dò n8n/Ollama/Qdrant/extractor; đọc Vision từ `/api/show`, OCR/LibreOffice từ `/capabilities`.
- **HTTP nội bộ:** `/internal/ai/rag/filter` (lọc kết quả Qdrant theo quyền hiện tại), `/internal/ai/documents/{id}/metadata|content`
  (theo grant, chặn tài liệu ẩn và đường dẫn lạ).
- **Tải tệp cho AI:** mọi định dạng của `AiFormats` (PDF, Office mới/cũ, văn bản, mã nguồn, ảnh); Server kiểm tra chữ ký nội dung
  thật, UTF-8 cho văn bản, tên tệp, dung lượng; MIME do Server đặt; ghi qua tệp tạm, tệp bị từ chối được xóa.
- **Giao thức v3** (`FEATURE_AI_CONVERSATIONS`): `AI_STATUS`, `AI_CONVERSATION_LIST/GET/RENAME/DELETE`, `AI_CHAT_SEND/CANCEL/RETRY`,
  sự kiện `AI_JOB_UPDATED`. Cờ chỉ bật khi có V13 **và** đã cấu hình `NEXORA_CHAT_URL`; nếu không Client giữ luồng `AI_RAG_QUERY`
  đang chạy (không hồi quy).
- **Client:** trang Nexora AI dùng lịch sử trên Server (tìm kiếm, đổi tên, xóa, quota ngày, trạng thái máy AI), câu trả lời hiển thị
  Markdown an toàn + bảng + code + **công thức** (LaTeX → Unicode, `MathText`), nhãn Tài liệu/Tệp đính kèm/OCR/Vision, nguồn tham khảo
  có trang, Sao chép/Dừng/Thử lại/Tạo lại, trạng thái "Đang chờ đến lượt"/"Đang trả lời". Nút **Hỏi Nexora** trong thư viện tài liệu
  (cả tab Tài liệu của nhóm), chỉ hiện khi Server hỗ trợ.
- **GUI Server – Quản lý Nexora AI:** tab "Hàng đợi & chỉ mục" (số liệu đo thật của gateway, ngắt mạch, khả năng model/OCR, tổng hợp
  chỉ mục, bảng lỗi), tab "Lịch sử xử lý" (`ai_jobs`, lọc loại/trạng thái), dịch vụ AI trong tab Dịch vụ. Thao tác **Nạp tài liệu
  chưa có chỉ mục** và **Lập chỉ mục lại** cần `AI_MONITOR`, chạy trong phiên quản trị, ghi `audit_logs`.
- **ai-document-extractor** (viết lại, giữ `/health` và `/extract`): `/capabilities`; PDF theo trang và **chỉ OCR trang thiếu chữ**
  (giới hạn trang/thời gian), DOCX đoạn + bảng, PPTX theo slide + ghi chú, XLSX theo sheet có giới hạn ô, DOC/XLS/PPT qua LibreOffice
  cô lập, ảnh qua Tesseract (xoay EXIF + OSD, chặn ảnh quá lớn), văn bản/mã chỉ UTF-8; `formats.py` khớp `AiFormats.java`;
  Dockerfile (Tesseract vie/eng/jpn, LibreOffice tùy chọn, user không phải root); xóa `__pycache__` khỏi git.
- **n8n v3** (`n8n/workflows/studyconnect-v3-*.json`, sinh từ `n8n/code` bằng `tools/build-workflows.mjs`, không chứa credential):
  - Chat & RAG: trò chuyện / tệp (trích xuất, OCR, Vision) / tìm trong thư viện qua Qdrant + lọc quyền ở Server / tài liệu chưa lập chỉ mục
    thì đọc thẳng; prompt tách dữ liệu tài liệu khỏi chỉ dẫn; mã lỗi 422/503 để Server không thử lại lỗi cấu hình.
  - Document Ingestion & OCR: index/remove theo `documentId`, đoạn theo trang, embedding theo lô, mã điểm cố định, chỉ xóa vector cũ sau
    khi có embedding mới, tạo collection nếu chưa có, dừng nếu khác kích thước vector (không xóa collection).
  - Bản v1/v2 giữ nguyên. `tools/validate-workflows.mjs` kiểm tra dây nối, mã, bí mật, webhook trùng, lệch mã nguồn.
- **CI:** thêm `.github/workflows/ai-ci.yml` (chỉ chạy test n8n + extractor, không build image, không triển khai).

### Kiểm thử (máy này, JDK 17.0.12, Maven 3.9.15, Node 24.14, Python 3.13)
- `mvn -B -ntp test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/...`: **BUILD SUCCESS**.
  - Client **106/106**. Mới: `SafeMarkdownTest` 6, `MathTextTest` 2, `AiAsianPanelTest` 6, `DocumentLibraryPanelTest` +1.
  - Server **228 test, 219 đạt, 9 bỏ qua (opt-in như trước), 0 lỗi**. Mới: `CircuitBreakerTest` 2, `AiGatewayTest` 4, `AiChatServiceTest` 10,
    `AiIndexingServiceTest` 3, `AiHealthMonitorTest` 2, `InternalAiRagFilterTest` 2, `NexoraConversationSocketTest` 5,
    `AiFileUploadHandlerTest` 2, `AiMySqlTest` 3. `NexoraAiSocketTest`, `InternalAiHttpServerTest`, `ActionPermissionsTest`,
    `ServerMenuSmokeTest` vẫn đạt.
  - Sau lượt chạy đầy đủ chỉ sửa nhãn tab AI của GUI Server; chạy lại `ServerMenuSmokeTest` **3/3**.
- `node --test n8n/tests/chat.test.mjs n8n/tests/ingest.test.mjs`: **15/15**. `node n8n/tools/validate-workflows.mjs`: 4 workflow `ok`
  (bản v2 có cảnh báo tham chiếu credential id của máy n8n hiện tại, như đã ghi ở Giai đoạn 1).
- `python -m unittest discover -s ai-document-extractor/tests`: **16/16** (PyMuPDF, python-pptx, openpyxl, Pillow có sẵn; OCR giả lập).
- MySQL 8.0.44 nháp (127.0.0.1:3399): chạy V13 hai lần; cài mới `database.sql` vào schema tạm (đã xóa) lên V13 với 38 bảng;
  `AiMySqlTest` 3/3, `RbacMySqlTest` 7/7, `ModerationMySqlTest` 3/3, `DocumentStatsMySqlTest` 3/3.
- Ảnh kiểm tra bố cục: trang Nexora AI của Client và 2 tab mới của GUI Server (đã sửa phụ đề trang và nhãn đối tượng).
- **Chưa chạy, và lý do:**
  - Workflow v3 trong n8n thật, Ollama, Qdrant: máy này không truy cập được máy AI (đã kiểm thử toàn bộ Code node bằng dữ liệu giả lập).
  - OCR thật (Tesseract), LibreOffice: chưa cài trên máy này; test extractor dùng OCR giả lập, nhánh LibreOffice chỉ kiểm tra báo lỗi khi thiếu.
  - Test extractor qua HTTP (`main.py`): máy này thiếu `fastapi`/`python-multipart`; phần xử lý nằm ở `extractor_core.py` đã có test.
  - `python-docx` chưa cài nên chưa chạy test DOCX (mã đọc DOCX giống bản cũ đang chạy).
  - Vision với model đang cài, chất lượng OCR tiếng Việt/Nhật trên ảnh thật, chữ viết tay/công thức trong ảnh.
  - Không chạy V13 trên MySQL 3308 hoặc VPS: cần bạn xác nhận và sao lưu. Chưa nghiệm thu GUI bằng tay nhiều máy.

### Việc cần chủ dự án làm
1. Áp dụng V13 sau V10–V12 (`docs/DATABASE_MIGRATION.md`).
2. Máy AI: chạy extractor mới (image Docker có Tesseract vie/eng/jpn; LibreOffice nếu cần DOC/XLS/PPT), giữ cổng chỉ trong mạng nội bộ.
3. n8n: import 2 workflow v3, gán credential, kích hoạt (`n8n/README.md`). Không cần tắt workflow đang chạy.
4. VPS: đặt `NEXORA_CHAT_URL`, `NEXORA_INGEST_URL`, `NEXORA_N8N_HEALTH_URL`, `NEXORA_OLLAMA_URL`, `NEXORA_QDRANT_URL`
   (+ `NEXORA_QDRANT_API_KEY` nếu có), `NEXORA_EXTRACTOR_URL`, `NEXORA_CHAT_MODEL` (tên model thật trong `ollama list`).
5. Còn từ trước: đổi secret nội bộ AI, đặt `ai.http.bind.host` = IP Tailscale của VPS, đối chiếu model (workflow cũ ghi `qwen2.5:3b`,
   máy AI đang dùng Qwen 3.5 9B).
6. Nghiệm thu theo mục "Triển khai" trong `docs/NEXORA_AI_GUIDE.md`.

### Tệp thay đổi
- `common`: thêm `AiFormats`, `AiCommandDTO`, `AiConversationDTO`, `AiMessageDTO`, `AiSourceDTO`, `AiJobEventDTO`, `AiStatusDTO`;
  sửa `ActionType`, `ServerEventType`, `ProtocolInfo`.
- `server`:
  - thêm `service/ai/*` (`AiSettings`, `AiException`, `CircuitBreaker`, `Cancellation`, `AiTransport`, `HttpAiTransport`, `AiGateway`,
    `AiHealthMonitor`, `AiAccess`, `AiChatService`, `AiIndexingService`), `AiConversationStore/DAO`, `AiJobStore/DAO`, `V13__nexora_ai.sql`;
  - sửa `AiFileUploadHandler`, `InternalAiHttpServer`, `RequestRouter`, `ActionPermissions`, `AiRequestGrants`, `SchemaFeatures`,
    `SchemaStatus`, `ServerConfig`, `ServerController`, `ServerFrame`, `AiMonitorPanel`, `database.sql`;
  - test: thêm `InMemoryAiConversationStore`, `InMemoryAiJobStore`, `FakeAiTransport` và các test ở trên.
- `client`: thêm `NexoraClientService`, `NexoraController`, `AiMessageView`, `SafeMarkdown`, `MathText` và test; sửa `AiAsianPanel`,
  `AiChatPanel`, `FileTransferClient`, `MainFrame`, `AuthController`, `DocumentLibraryPanel`.
- `ai-document-extractor`: thêm `formats.py`, `extractor_core.py`, `requirements.txt`, `Dockerfile`, `.dockerignore`, `README.md`, `tests/`;
  viết lại `main.py`; xóa `__pycache__/main.cpython-313.pyc` khỏi git.
- `n8n`: thêm `code/`, `tools/`, `tests/`, `workflows/studyconnect-v3-chat.json`, `workflows/studyconnect-v3-document-ingestion.json`;
  cập nhật `README.md`.
- Khác: `.gitignore` (bỏ qua `__pycache__`), `.github/workflows/ai-ci.yml`; `docs/`: thêm `NEXORA_AI_GUIDE.md`, cập nhật
  `DATABASE_MIGRATION.md` (V13), `RBAC_GUIDE.md`, `UPGRADE_PLAN.md`.

## Đợt nâng cấp toàn diện — Giai đoạn 3 (20/12/2026) — XONG MÃ/TEST, CHỜ ÁP DỤNG V12 VÀ NGHIỆM THU

Nhánh `feature/phase3-documents` tách từ commit Giai đoạn 2 (`f06abea`). Commit cục bộ, **chưa push, chưa động tới VPS, n8n hoặc database thật.** Hướng dẫn sử dụng: `docs/DOCUMENT_STATS_GUIDE.md`.

### Đã làm
- **Migration V12** (`V12__document_stats.sql`, cũng thêm vào `database.sql`):
  - bảng `document_downloads`, `document_views`, `document_quotas`;
  - cột `documents.view_count`;
  - chỉ mục SHA-256 và chỉ mục theo người tải lên.
  - Chỉ thêm, không sửa dữ liệu cũ. Chạy lại an toàn.
  - `SchemaStatus` yêu cầu V12. `SchemaFeatures` phát hiện bảng còn thiếu và tự bật chức năng trong vòng 60 giây sau khi áp dụng.
- **Đếm lượt tải/xem chống gian lận:**
  - không tính người tải lên;
  - mỗi người 1 lần/tài liệu/24 giờ, tối đa 300 lượt được tính/người/24 giờ;
  - chỉ tính tài liệu đang hiển thị;
  - kiểm tra và cập nhật trong một giao dịch có khóa dòng.
  - Lượt xem tính khi mở chi tiết hoặc xem trước.
  - Lỗi ghi thống kê không làm hỏng lượt tải của người dùng.
- **Quota và giới hạn tải lên:**
  - quota dung lượng và số tài liệu/24 giờ, mặc định trong `server.properties` (3 khóa mới có ô trong Cài đặt), ghi đè cho từng người;
  - giữ lại dung lượng trống tối thiểu của ổ;
  - chặn hẳn bằng hạn chế quyền `DOCUMENT_UPLOAD` của Giai đoạn 2.
- **Chống trùng:** cùng người tải lại cùng SHA-256 thì bị từ chối, kèm tên tài liệu cũ; tệp vừa nhận bị xóa. Gửi lại cùng yêu cầu vẫn trả tài liệu cũ. Người khác tải cùng tệp vẫn được, quản trị viên thấy trong mục trùng lặp.
- **Bảng xếp hạng tuần/tháng/toàn thời gian** (3 bảng, tối đa 10 dòng, đồng hạng khi bằng điểm):
  - chỉ tính tài liệu công khai đang hiển thị của tài khoản đang hoạt động;
  - đếm theo người tải khác nhau;
  - Server giữ kết quả 60 giây, tính lại ngay khi ẩn hoặc xóa tài liệu.
- **Giao thức** (vẫn v3, thêm `FEATURE_DOCUMENT_STATS`): `DOCUMENT_MY_STATS`, `DOCUMENT_LEADERBOARD` (quyền `AUTHENTICATED`, chỉ xem số liệu của mình).
- **Client:** trang "Tài liệu học tập" có 3 tab:
  - Thư viện;
  - **Đóng góp của tôi**: thẻ số liệu, thanh quota, biểu đồ 12 tháng, tài liệu được tải nhiều nhất, lịch sử đóng góp;
  - **Bảng xếp hạng**: dòng của người dùng được tô nền.
  - Hai tab mới chỉ hiện khi Server hỗ trợ. Database chưa có V12 thì Client hiện "--" kèm chú thích, không hiện số giả.
- **GUI Server, trang Quản lý tệp:**
  - **Thư viện tài liệu**: lọc, sắp xếp và phân trang ở database; tìm theo SHA-256; chi tiết có số người tải/xem và các bản trùng; Ẩn/Hiện lại/Xóa mềm qua dịch vụ kiểm duyệt; Hạn chế tải lên; Xuất CSV.
  - **Thống kê tài liệu**: thẻ tổng quan gồm ổ còn trống, biểu đồ 14 ngày/12 tuần/12 tháng, top người tải lên và tài liệu.
  - **Dung lượng & quota**: đặt quota, về mặc định, hạn chế, xem tài liệu của người, lọc ≥ 80% quota.
  - **Tài liệu trùng lặp.**
  - Thao tác quota và xuất CSV kiểm quyền `DOCUMENT_MANAGE` và ghi `audit_logs` (`DOCUMENT_QUOTA_SET/RESET`, `DOCUMENT_EXPORT_CSV`).
  - CSV dùng UTF-8 BOM, chặn công thức Excel và ghi qua tệp tạm.
- **Sửa lỗi phát hiện khi chạy test:** biểu đồ kế thừa `JComponent` trần không có `AccessibleContext` nên lỗi NullPointer khi đặt tên cho trình đọc màn hình. Đã sửa cả bản Client và Server.

### Kiểm thử (máy này, JDK 17.0.12, Maven 3.9.15)
- `mvn -B -ntp test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/...`: **BUILD SUCCESS**.
  - Client **91/91** (thêm `DocumentStatsPanelsTest` 3).
  - Server **194 test, 185 đạt, 9 bỏ qua, 0 lỗi**. Thêm: `DocumentStatsServiceTest` 7, `CsvWriterTest` 2, `DocumentStatsMySqlTest` 3, `DocumentSocketTest` +1. Sửa `ServerMenuSmokeTest` (6 tab Quản lý tệp), `DocumentTestFixture` (SHA-256 khác nhau cho mỗi lần tải lên).
  - Sau lượt chạy đầy đủ, thêm `DocumentTransferHandlerTest` +1 (từ chối tải trùng qua File Server, không để lại tệp): chạy riêng **6/6**. Server hiện có 195 test.
- MySQL 8.0.44 nháp (127.0.0.1:3399):
  - chạy V12 hai lần;
  - thử lệnh hoàn tác rồi áp dụng lại;
  - cài mới từ `database.sql` hai lần vào database tạm (đã xóa sau đó): lên V12, không lỗi;
  - `DocumentStatsMySqlTest` **3/3**; `ModerationMySqlTest` 3/3 và `RbacMySqlTest` 7/7 vẫn đạt.
- Đã vẽ ra ảnh để kiểm tra bố cục và màu các màn hình: 4 tab mới của GUI Server, "Đóng góp của tôi" và "Bảng xếp hạng". Đã sửa thanh lọc bị tràn, biểu đồ bị ép chiều cao, chữ trên thẻ bị cắt và màu nút chọn kỳ.
- **Chưa chạy, và lý do:**
  - 9 test opt-in như các giai đoạn trước (cần database có dữ liệu thật hoặc Server E2E).
  - Không chạy V12 trên MySQL 3308 hoặc VPS: cần bạn xác nhận và sao lưu.
  - Chưa nghiệm thu GUI bằng tay nhiều máy.
  - `DocumentStatsController` (Client) chỉ được kiểm qua biên dịch và test panel/socket, chưa có test riêng với Server giả.

### Việc cần chủ dự án làm
1. Sau V10 và V11, áp dụng V12 theo `docs/DATABASE_MIGRATION.md`.
2. Nếu muốn, chỉnh `storage.library.quota.mb`, `storage.library.daily.uploads`, `storage.library.min.free.mb` trong Cài đặt Server.
3. Nghiệm thu:
   - hai tài khoản tải tài liệu của nhau, xem "Đóng góp của tôi" và "Bảng xếp hạng";
   - tải lại cùng tệp, phải bị từ chối;
   - ADMIN đặt quota và xuất CSV trên GUI Server.

### Tệp thay đổi
- `common`:
  - thêm `StatsPointDTO`, `ContributionStatsDTO`, `LeaderboardDTO`;
  - sửa `DocumentDTO` (`viewCount`), `ActionType`, `ProtocolInfo`.
- `server`:
  - thêm: `SchemaFeatures`, `DocumentStatsStore`, `DocumentStatsDAO`, `DocumentAdminDAO`, `DocumentStatsService`, `StatsTimeline`, `CsvWriter`, `BarChartPanel`, `DocumentAdminPanel`, `DocumentStatsPanel`, `V12__document_stats.sql`;
  - sửa: `DocumentDAO`, `DocumentService`, `DocumentTransferHandler`, `RequestRouter`, `ActionPermissions`, `SchemaStatus`, `ServerConfig`, `ServerController`, `FilePanel`, `DataTablePanel`, `ModerationPanel`, `SettingsPanel`, `database.sql`;
  - test: thêm `InMemoryDocumentStatsStore`, `DocumentStatsServiceTest`, `DocumentStatsMySqlTest`, `CsvWriterTest`; sửa `InMemoryDocumentDAO`, `DocumentTestFixture`, `DocumentSocketTest`, `DocumentTransferHandlerTest`, `ServerMenuSmokeTest`.
- `client`:
  - thêm `BarChart`, `ContributionPanel`, `LeaderboardPanel`, `DocumentsPage`, `DocumentStatsController`, test `DocumentStatsPanelsTest`;
  - sửa `DocumentClientService`, `DocumentLibraryPanel`, `AuthController`.
- `docs/`: thêm `DOCUMENT_STATS_GUIDE.md`; cập nhật `DATABASE_MIGRATION.md` (V12), `UPGRADE_PLAN.md`.

## Đợt nâng cấp toàn diện — Giai đoạn 2 (20/12/2026) — XONG MÃ/TEST, CHỜ ÁP DỤNG V11 VÀ NGHIỆM THU

Nhánh `feature/phase2-moderation` tách từ commit Giai đoạn 1 (`818638c`). Commit cục bộ, **chưa push, chưa động tới VPS, n8n hoặc database thật.** Hướng dẫn sử dụng: `docs/MODERATION_GUIDE.md`.

### Đã làm
- **Migration V11** (`V11__moderation.sql`, cũng thêm vào `database.sql`): `content_reports`, `moderation_actions`, `user_restrictions`; chép `document_reports` sang bảng mới, chạy lại không trùng, không sửa bảng cũ. `SchemaStatus` yêu cầu V11 và ghi rõ chức năng nào chưa bật.
- **Báo cáo vi phạm** cho bài viết, bình luận, tài liệu, tài khoản: 8 lý do chuẩn, chống báo cáo trùng khi đang mở (ràng buộc UNIQUE), không báo cáo nội dung của mình hoặc nội dung mình không xem được, giới hạn 10/giờ và 30/ngày, ẩn danh với người bị báo cáo, thông báo kết quả cho người báo cáo.
- **Xử lý báo cáo**: nhận/trả hàng chờ, ẩn hoặc xóa mềm nội dung và đóng mọi báo cáo về nội dung đó, đã xử lý/bỏ qua/mở lại, cảnh báo chủ sở hữu. Không tự xử lý báo cáo về mình; không cảnh báo/hạn chế tài khoản rank ngang hoặc cao hơn.
- **Hạn chế quyền có thời hạn** (chỉ quyền nhóm Người dùng; 1 giờ–365 ngày; vô thời hạn cần `USER_LOCK`): `PermissionService` kiểm tra theo giờ Server ngay lúc thao tác, trả FORBIDDEN kèm lý do và thời gian còn lại; tác vụ nền đánh dấu hết hạn mỗi 60 giây; `PERMISSIONS_CHANGED` gửi kèm danh sách hạn chế.
- **Giao thức** (vẫn v3, thêm `FEATURE_MODERATION`): 9 action mới, sự kiện `MODERATION_QUEUE_CHANGED` cho người có `REPORT_VIEW`. Báo cáo tài liệu cũ (`DOCUMENT_REPORT`) đi qua dịch vụ mới.
- **Client**: nút Báo cáo ở bài viết, bình luận, tài liệu, hồ sơ; **Moderator Center** (menu "Kiểm duyệt" chỉ hiện khi có quyền, huy hiệu số báo cáo mở, 3 tab hàng chờ/hạn chế/lịch sử); băng đỏ báo quyền đang bị hạn chế, tự cập nhật mỗi phút.
- **GUI Server**: trang mới **Kiểm duyệt** (báo cáo, hạn chế, lịch sử, tóm tắt); tab "Báo cáo tài liệu" cũ chuyển vào đây; nút Ẩn/Khôi phục/Xóa ở "Quản lý nội dung" hỏi lý do và đi qua cùng dịch vụ (đóng báo cáo, ghi lịch sử và `audit_logs`). Thao tác vẫn chạy khi Server đang dừng.
- **Sửa lỗi phát hiện khi chạy MySQL thật**: thời điểm hết hạn/gửi báo cáo trước đây so với `CURRENT_TIMESTAMP` của MySQL, sai khi múi giờ phiên MySQL khác `serverTimezone` của JDBC. Nay mọi thời điểm do Server Java ghi và so sánh qua tham số.

### Kiểm thử (máy này, JDK 17.0.12, Maven 3.9.15)
- `mvn -B -ntp test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/...`: **BUILD SUCCESS**.
  - Client **88/88** (thêm 8: `CurrentUserTest` +2, `ModeratorCenterPanelTest` 4, `ReportDialogTest` 2).
  - Server **181 test, 172 đạt, 9 bỏ qua, 0 lỗi**. Thêm: `ModerationServiceTest` 8, `ModerationSocketTest` 2, `ModerationMySqlTest` 3; sửa `ActionPermissionsTest`, `ServerMenuSmokeTest` (12 menu, trang Kiểm duyệt).
- MySQL 8.0.44 riêng (127.0.0.1:3399, database nháp có dữ liệu mẫu `document_reports`): chạy V11 hai lần, không chép trùng; `ModerationMySqlTest` **3/3** và `RbacMySqlTest` **7/7**. Kết nối dùng `serverTimezone=UTC` trên máy +07 để kiểm tra lỗi múi giờ nói trên.
- `ModerationSocketTest` chạy Server thật trên cổng ngẫu nhiên: báo cáo → kiểm duyệt viên nhận sự kiện hàng chờ; báo trùng/thiếu quyền/không tồn tại; hạn chế → Client nhận `PERMISSIONS_CHANGED`, gửi tin nhắn bị từ chối kèm lý do; gỡ hạn chế; lịch sử.
- Đã vẽ thử Moderator Center (Client) và trang Kiểm duyệt (Server) ra ảnh để kiểm tra bố cục và màu.
- **Chưa chạy, và lý do:** 9 test opt-in như Giai đoạn 1 (cần database có dữ liệu thật hoặc Server E2E); không chạy V11 trên MySQL 3308 hoặc VPS (cần bạn xác nhận và sao lưu); chưa nghiệm thu GUI bằng tay nhiều máy.

### Việc cần chủ dự án làm
1. Sau V10, áp dụng V11 theo `docs/DATABASE_MIGRATION.md` (sao lưu, chạy thử, áp dụng, kiểm tra).
2. Nghiệm thu: một tài khoản USER báo cáo, một MODERATOR xử lý trên Client, một ADMIN xem trang Kiểm duyệt trên GUI Server.

### Tệp thay đổi
- `common`: thêm `ReportDTO`, `RestrictionDTO`, `ModerationActionDTO`, `ModerationCommandDTO`, `ModerationPageDTO`; sửa `AccessDTO`, `ActionType`, `ServerEventType`, `ProtocolInfo`.
- `server` — thêm: `ModerationStore`, `ModerationDAO`, `ModerationService`, `ModerationContentGateway`, `LegacyDocumentReports`, `ModerationPanel`, `server-icons/flag.svg`, `V11__moderation.sql`.
- `server` — sửa: `RequestRouter`, `PermissionService`, `UserAccess`, `PermissionDeniedException`, `ActionPermissions`, `DocumentDAO`, `SchemaStatus`, `ServerController`, `ServerFrame`, `ContentPanel`, `database.sql`.
- `server` test: thêm `InMemoryModerationStore`, `ModerationServiceTest`, `ModerationSocketTest`, `ModerationMySqlTest`; sửa `ActionPermissionsTest`, `ServerMenuSmokeTest`.
- `client`: thêm `ModerationClientService`, `ModerationController`, `ReportDialog`, `ModeratorCenterPanel`, `RestrictionForm`, `icons/flag.svg`; sửa `AuthController`, `DocumentLibraryController`, `CurrentUser`, `MainFrame`, `MainTheme`, `SidebarMenuButton`, `PostCard`, `CommentDialog`, `ProfilePanel`; test thêm `ModeratorCenterPanelTest`, `ReportDialogTest`, sửa `CurrentUserTest`.
- `docs/`: thêm `MODERATION_GUIDE.md`; cập nhật `DATABASE_MIGRATION.md` (V11), `RBAC_GUIDE.md`, `UPGRADE_PLAN.md`.

## Đợt nâng cấp toàn diện — Giai đoạn 1 (19/12/2026) — XONG MÃ/TEST, CHỜ ÁP DỤNG V10 VÀ NGHIỆM THU

Nhánh `feature/phase1-rbac-security` tách từ `main` `83866b8`, commit cục bộ `818638c`. **Chưa push, chưa động tới VPS, n8n hoặc database thật.**

### Đã làm
- **RBAC.**
  - Migration V10 tạo các bảng: `schema_migrations`, `roles`, `permissions`, `role_permissions`, `user_roles`, `audit_logs` (trigger chỉ cho thêm), `security_events`.
  - Có 4 vai trò hệ thống và 43 quyền. Cột `users.role` được giữ và đồng bộ.
  - Mỗi `ActionType` được ánh xạ tới một quyền. Test báo lỗi nếu có action chưa ánh xạ.
  - Upload qua File Server cũng kiểm quyền.
  - Có cache quyền 30 giây.
  - Chống leo thang quyền: theo rank, theo tập quyền, không tự sửa vai trò của mình, giữ SUPER_ADMIN cuối cùng.
  - Server gửi `PERMISSIONS_CHANGED` tới Client giao thức v3 (`ProtocolInfo.CURRENT = 3`). Client v2 vẫn chạy.
- **Bảo mật đăng nhập.**
  - Giới hạn số lần đăng nhập sai theo cặp IP+tài khoản, theo IP, theo tài khoản; giới hạn đăng ký.
  - Đăng nhập sai, bị khóa tạm và thiếu quyền được ghi vào `security_events`.
- **GUI Server.**
  - Tách người vận hành và quản trị viên: thêm nút đăng nhập quản trị, phiên tự hết hạn sau 30 phút không thao tác.
  - Các trang được khóa theo quyền.
  - Thêm 2 trang mới: "Vai trò & quyền" (gồm tạo/sửa vai trò) và "Nhật ký kiểm toán".
  - Thiết lập SUPER_ADMIN đầu tiên: phải xác minh mật khẩu và xác nhận, chỉ làm được khi chưa có SUPER_ADMIN.
  - Mọi thao tác quản trị đều ghi `audit_logs`.
  - Trang Cài đặt thêm mục Nexora AI.
  - Khi khởi động, Server ghi phiên bản migration vào Nhật ký hệ thống.
- **Client.**
  - Lưu danh sách quyền Server gửi khi đăng nhập hoặc nối lại.
  - Nhận `PERMISSIONS_CHANGED`: cập nhật nút kiểm duyệt bài viết/bình luận và vai trò trên hồ sơ ngay, kèm thông báo.
  - Khi nối Server cũ, dùng vai trò cũ làm dự phòng.
- **Nexora AI (sửa lỗi ưu tiên cao của GĐ0).**
  - Không gửi session token sang n8n nữa. Mỗi câu hỏi dùng một grant `aig_` riêng, chỉ có hiệu lực với người hỏi và tệp được hỏi, và bị thu hồi sau khi trả lời.
  - Sửa lỗi PDF tải lên cho AI bị tra nhầm bảng: phân biệt `sourceType` và kiểm tra chủ sở hữu.
  - AI xử lý ở luồng nền, không chặn kết nối. Mỗi người tối đa 2 câu hỏi đang chờ. Client chờ tối đa 120 giây.
  - Host, port, URL và thư mục AI lấy từ cấu hình, không còn hardcode.
  - HTTP nội bộ so sánh secret theo thời gian hằng, đặt `no-store`, và làm sạch tên tệp trong header.
  - Upload PDF cho AI kiểm tra tài khoản ACTIVE và quyền `AI_CHAT`.
- **n8n.**
  - Workflow 01/02 hiện có được sao lưu vào `n8n/workflows/legacy/`, đã xóa secret.
  - Bản v2 tắt sẵn và dùng webhook path mới, nên chạy song song được với bản cũ.
  - Bản v2 sửa lỗi ingestion luôn lấy tệp số 1 và lỗi bộ lọc NaN khi câu hỏi không có tệp.
  - Secret được đưa vào credential của n8n.
  - Hướng dẫn nhập workflow và cấu hình Tailscale: `n8n/README.md`.

### Kiểm thử (chạy trên máy này, JDK 17.0.12, Maven 3.9.15)
- `mvn -B -ntp test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/...`: **BUILD SUCCESS**.
  - Client **80/80**.
  - Server **168 test, 159 đạt, 9 bỏ qua, 0 lỗi**.
- `RbacMySqlTest` **7/7** trên MySQL 8.0.44 riêng (127.0.0.1:3399, database nháp tạo từ `database.sql` + V10, chạy V10 hai lần). Test này kiểm tra trên dữ liệu thật:
  - đồng bộ `users.role`;
  - vai trò tùy chỉnh;
  - giữ SUPER_ADMIN cuối cùng;
  - trigger chỉ cho thêm vào `audit_logs`;
  - sổ migration;
  - đăng nhập quản trị GUI và thiết lập SUPER_ADMIN.
- Test socket chạy Server thật trên cổng ngẫu nhiên:
  - `RbacSocketTest`: Client v2 và v3 cùng lúc, leo thang quyền, IDOR, sự kiện quyền.
  - `NexoraAiSocketTest`: không chặn kết nối, grant khác session token, giới hạn mỗi người.
- Test khác: `InternalAiHttpServerTest`; smoke test GUI 11 menu (khóa trang theo quyền); `CurrentUserTest` (Client).
- Code node của workflow v2: `node --check` và chạy thử logic bằng Node; đều đạt.
- **Chưa chạy, và lý do:**
  - 9 test opt-in còn bỏ qua (`DatabaseReadOnlyTest`, `GroupFeaturesReadOnlyTest`, `MilestoneReadOnlyTest`, `MySqlWorkflowTest`, `CommittedUploadTest`): cần database có dữ liệu thật hoặc Server E2E.
  - Không chạy V10 trên MySQL Docker 3308 của máy AI hoặc trên VPS: cần bạn xác nhận và sao lưu trước.
  - Không nhập workflow v2 vào n8n và không gọi Ollama/Qdrant: máy này không chạy n8n/Ollama/Qdrant.
  - Chưa nghiệm thu GUI bằng tay trên nhiều máy.

### Việc cần chủ dự án làm hoặc quyết định
1. **Đổi secret nội bộ AI.** Hai workflow export đang chứa secret dạng plaintext, và hai bản dùng secret khác nhau. Đặt secret mới ở `STUDYCONNECT_AI_INTERNAL_SECRET` (VPS) và ở credential "StudyConnect Internal Secret" (n8n).
2. Áp dụng V10 theo `docs/DATABASE_MIGRATION.md` (sao lưu, chạy thử, áp dụng), rồi thiết lập SUPER_ADMIN theo `docs/RBAC_GUIDE.md`.
3. Nhập workflow v2 (bản tắt sẵn), thử, rồi đổi `NEXORA_RAG_URL`. Hoàn tác bằng cách đặt lại URL cũ.
4. Workflow đang dùng `qwen2.5:3b` (chat) và `bge-m3` (embedding), khác model `qwen3.5-abliterated:9b` trong yêu cầu. Bản v2 giữ nguyên model; việc đổi model chat là quyết định của bạn.
5. Production nên đặt `ai.http.bind.host` bằng IP Tailscale của VPS (mặc định vẫn là `0.0.0.0`). Tailscale phải chạy trước khi Server khởi động.

### Tệp thay đổi
- `common`:
  - thêm `Permission`, `AccessDTO`;
  - sửa `AuthResponseDTO`, `ActionType` (`GET_MY_PERMISSIONS`), `ProtocolInfo`, `ServerEventType`.
- `server` — thêm mới:
  - gói `security/`: `PermissionService`, `ActionPermissions`, `DefaultRoles`, `UserAccess`, `PermissionDeniedException`, `LoginRateLimiter`, `AuditService`, `RoleManagementService`, `AiRequestGrants`, `AdminSession`, `AdminConsoleService`;
  - DAO: `RbacDAO`, `AuditLogDAO`, `SecurityEventDAO`; `SchemaStatus`;
  - view: `AdminLoginDialog`, `RolesPanel`, `AuditPanel`, `RoleEditorDialog`;
  - icon `key.svg`, `shield.svg`;
  - migration `V10__rbac_audit_security.sql`.
- `server` — sửa: `RequestRouter`, `ClientHandler`, `TCPServer`, `AuthService`, `NexoraRagService`, `InternalAiHttpServer`, `AiFileUploadHandler`, `FileUploadHandler`, `DocumentTransferHandler`, `FileTransferServer`, `UserDAO`, `AiAttachmentDAO`, `ServerConfig`, `ServerController`, `ServerFrame`, `SettingsPanel`, `UserManagementPanel`, `database.sql`.
- `server` test:
  - thêm `InMemoryRbacDAO`, `ActionPermissionsTest`, `PermissionServiceTest`, `LoginRateLimiterTest`, `RoleManagementServiceTest`, `AdminConsoleServiceTest`, `AiRequestGrantsTest`, `InternalAiHttpServerTest`, `RbacSocketTest`, `NexoraAiSocketTest`, `RbacMySqlTest`;
  - sửa `InMemoryUserDAO`, `AuthServiceTest`, `GroupChatSocketTest`, `ServerMenuSmokeTest`.
- `client`:
  - sửa `CurrentUser`, `AuthController`, `MainController`, `TCPClient`, `FileTransferClient`, `PostCard`, `CommentDialog`, `ProfilePanel`;
  - thêm test `CurrentUserTest`.
- `n8n/`: `README.md`, `workflows/studyconnect-01-document-ingestion.json`, `workflows/studyconnect-02-rag-query.json`, `workflows/legacy/*.legacy.json`.
- `docs/`: thêm `RBAC_GUIDE.md`, `DATABASE_MIGRATION.md`; cập nhật checklist trong `UPGRADE_PLAN.md`.

## Đợt nâng cấp toàn diện — Giai đoạn 0 (19/12/2026)

- Nền `main` = `83866b8`, working tree sạch. Kế hoạch, phân loại hiện trạng, rủi ro và câu hỏi cần xác nhận: [docs/UPGRADE_PLAN.md](docs/UPGRADE_PLAN.md).
- Baseline (JDK 17.0.12, Maven 3.9.15, `mvn -B -ntp clean package` từ bản clone đường dẫn ASCII): **BUILD SUCCESS**; Client **77/77**; Server **108 test, 97 đạt, 11 bỏ qua** (opt-in MySQL/E2E/GUI), 0 lỗi.
- Không chạy: test MySQL/E2E/GUI (máy này không có Docker/MySQL), n8n/Ollama/Qdrant (không chạy trên máy này), workflow n8n (chưa được export vào repo).
- Tệp thay đổi: thêm `docs/UPGRADE_PLAN.md`; cập nhật mục này. Không sửa mã, DB, cấu hình; không commit/push.
- Lỗi ưu tiên cao cần xử lý ở Giai đoạn 1: token phiên gửi sang n8n; PDF tải lên cho AI bị tra nhầm bảng `post_attachments`; timeout Client 15 s < Server 60 s và AI chặn luồng kết nối; chưa chống brute-force đăng nhập; AI HTTP bind cứng `0.0.0.0:8081`; MySQL Compose cho phép root mật khẩu rỗng và publish cổng.

## Tích hợp G1–G4 trên máy chính (14/12/2026)

- Bản chính ban đầu sạch, HEAD `b5a7827`; bản Claude làm từ `07d66ae`. Sao lưu tracked source và config cục bộ tại `.integration-backups/groups-integration-20261214-012707/main-before.zip`; inventory, các đầu vào merge và kết quả kiểm chứng nằm cùng thư mục.
- Đối chiếu ba chiều: 37 file sửa + 81 file thêm. 86 thay đổi không xung đột với máy chính, 23 file merge tự động và 9 file xử lý thủ công. File Java xung đột chủ yếu là phần mới thêm cạnh comment đã xóa: giữ các field/hàm nhóm mới cùng thay đổi hiện tại. CHANGELOG giữ cả hai lịch sử; README chính giữ trống và chuyển hướng dẫn sang `docs/GROUP_FEATURES_GUIDE.md`.
- Giữ nguyên byte 25 file thuộc cấu hình, CI/CD, AI, startup Server, host VPS và camera; hai hàm AI trong file dùng chung cũng không đổi. Giữ `startServices` và `stopServicesForShutdown` khi hợp nhất ServerController; profile `deploy-dist` còn nguyên. Không copy `.git`, `.idea`, cache, target hay dữ liệu runtime từ bàn giao.
- Chạy tại repo chính: `mvn -o -Pisolated-build package '-Dstudyconnect.test.gui=true'` → BUILD SUCCESS cho Common/Client/Server. Client **77/77**; Server **108 test, 99 đạt, 9 bỏ qua**, không lỗi. Tổng **176 test đạt**, 9 test MySQL/E2E chưa bật. Log `.integration-backups/groups-integration-build.log`; đây là kết quả sau hợp nhất, không chỉ dựa log Claude.
- Profile runtime `mvn -o '-Pisolated-build,deploy-dist' -pl 'common,server' -am package '-DskipTests'` và tạo bundle bằng `deploy/bundle.py` thành công; log `.integration-backups/groups-deploy-package.log`. Chưa SSH/deploy, không cập nhật các class đang được IDE sử dụng.
- V6–V9 cần chủ dự án xác nhận trước khi chạy. Chưa thử chức năng mới với MySQL thật, nhiều GUI Client hoặc camera/micro/LAN/VPS; test service dùng DAO trong bộ nhớ chỉ là test, không thay DAO sản phẩm. Chưa commit/push. Thư mục `Đạt Lỏ` giữ nguyên và tiếp tục được Git bỏ qua.

Tiếp theo: đối chiếu/sao lưu schema MySQL và xin xác nhận V6 → V9, rồi nghiệm thu ba Client và hồi quy chức năng cũ. Không tự chạy migration hoặc deploy vì đã tích hợp mã.

## CI/CD VPS — đã soạn và kiểm thử cục bộ, chưa triển khai

Workflow `.github/workflows/deploy.yml` build/test Common+Server, đóng gói runtime bằng profile `deploy-dist`, chỉ push main hoặc manual main mới SSH deploy. Phiên XFCE được ghi từ desktop thật; preflight kiểm tra trước stop, systemd user service chạy Admin `--auto-start`, health kiểm đúng release/PID/4 listener/PING/JDBC và giữ listener AI 8081 nếu đã hoạt động trước đó. Rollback đổi code release trước, không đổi DB/config/upload. Tài liệu setup một lần: `docs/CICD_SETUP.md`.

Kiểm chứng: 12 test Python safety/rollback/protocol/archive đạt, Bash syntax đạt. `mvn -B -ntp '-Pisolated-build,deploy-dist' -pl 'common,server' -am verify '-Dstudyconnect.test.gui=true'`: BUILD SUCCESS, 54 test phát hiện, 47 đạt, 7 test DB/E2E opt-in bỏ qua. Runtime dependencies đã được đóng gói thật. Chưa SSH vào VPS, chưa chạy workflow/deploy, chưa commit/push theo yêu cầu phiên này. Bước tiếp theo là chủ dự án bootstrap từ XFCE và kiểm thử deploy/rollback thật; không coi unit test mô phỏng service là bằng chứng VPS hoạt động.

Mốc bàn giao Git: chủ dự án đã yêu cầu commit/push toàn bộ đợt tích hợp và các bản sửa Client lên `origin/main`. Phiên tiếp theo lấy HEAD mới nhất của `main`; `66237a1` chỉ là nền lịch sử. Chat nhóm, gọi nhóm, nhóm học tập và thư viện tài liệu chưa được triển khai trong đợt này.

## G5 — Hồi quy và bàn giao G1–G4 (13/12/2026) — XONG PHẦN TỰ ĐỘNG, CHỜ XÁC NHẬN MIGRATION VÀ NGHIỆM THU THỦ CÔNG

- **Hồi quy cuối:** `mvn -B -Pisolated-build clean package "-Dstudyconnect.test.gui=true"` → **BUILD SUCCESS**. Client **77/77**. Server **108 test: 99 đạt, 9 bỏ qua** (tất cả cần MySQL/E2E: DatabaseReadOnly 3, MilestoneReadOnly 2, GroupFeaturesReadOnly 2, CommittedUpload 1, MySqlWorkflow 1). 0 failure/error. `ServerMenuSmokeTest` 2/2 chạy thật (9 menu + tab mới). Fat JAR Client có 101 class `webcam-capture` thật. Log `.integration-backups/g-logs/g5-regression.log`.
- **Hồi quy chức năng cũ bằng test tự động không cần DB:** cuộc gọi 1–1 (`CallServiceTest`), relay thoại/video (`AudioRelayServerTest`, `VideoRelayServerTest`), hướng camera (`CameraCaptureTest`), truyền tệp bài viết/avatar (`FileTransferServerTest`, `FileTransferClientTest`), phiên và khóa tài khoản (`AuthServiceTest`, `SessionManagerTest`), soạn/gửi tin 1–1 trên Swing (`ClientResourcesTest` → `PackagedClientSmoke`), 9 menu (`ServerMenuSmokeTest`). Client cũ (v1) vẫn dùng chức năng cũ với Server mới trong các test socket G1–G4. **Chưa chạy lại** luồng chat 1–1 qua TCP + MySQL (`MySqlWorkflowTest`) và giữ tệp bài viết đã commit (`CommittedUploadTest`) vì cần MySQL/E2E.
- **Sau hồi quy:** vẽ panel Tài liệu bằng Swing thật ra ảnh để kiểm tra bố cục (danh sách, chi tiết, nút theo quyền, thanh tiến độ và Hủy). Phát hiện ghi chú xem trước bị cắt ở mép, đã sửa cho tự xuống dòng. Build lại Common+Client: 77/77 (`g5-client-recheck.log`).
- **Kiểm tra quy tắc:** không hardcode host/IP mới (Client nhận host/cổng qua tham số; Server bind theo `server.bind.host`); Server không dùng đường dẫn riêng Windows (`Paths.get` tương đối). Cổng giữ nguyên TCP 2006, File 2007, UDP 50000/50001. Trang Cài đặt Server có thêm 3 ô: `server.group.call.max.participants`, `storage.library.dir`, `storage.max.library.mb`.
- **Tài liệu:** README (tóm tắt, bảng định dạng, tương thích giao thức), CHANGELOG (G1–G5), HANDOVER (migration chờ xác nhận và cách áp dụng an toàn, cấu hình mới, lệnh đã chạy, NOT RUN, checklist nghiệm thu, hướng dẫn cập nhật VPS không mất DB/server-data/cấu hình AI, quy tắc đóng gói source).
- **Chờ chủ dự án:** xác nhận và áp dụng V6 → V7 → V8 → V9 (chưa chạy trên DB nào); chạy `GroupFeaturesReadOnlyTest` và các cờ MySQL/E2E; nghiệm thu GUI ≥3 Client, thiết bị âm thanh/hình ảnh, LAN/VPS theo checklist trong HANDOVER. Chưa commit/push.

## G4 — Thư viện tài liệu và tích hợp quản trị G1–G4 (13/12/2026) — XONG PHẦN MÃ/TEST, CHỜ ÁP DỤNG V9 VÀ NGHIỆM THU GUI

- **Mục "Tài liệu" của Client** (thay placeholder) và **tab "Tài liệu" trong từng nhóm học tập**: tìm theo tiêu đề/mô tả/tên tệp, lọc môn học, loại tệp, phạm vi (Tất cả/Công khai/Nhóm học tập của tôi/Tôi tải lên); phân trang 20 ("Tải thêm"); mỗi dòng hiện loại, dung lượng, môn, người tải lên, ngày, phạm vi chia sẻ. Chi tiết: Tải về (chọn nơi lưu, thanh tiến độ, Hủy), Xem trước, Sửa thông tin (chỉ người tải lên), Xóa (người tải lên hoặc chủ nhóm/quản trị viên nhóm), Báo cáo. Có trạng thái trống, đang tải, lỗi kèm "Thử lại", và Server chưa hỗ trợ.
- **Định dạng (bảng chung `common/.../DocumentFormats.java`):** PDF (`pdf`), Word (`doc`, `docx`), Trình chiếu (`ppt`, `pptx`), Bảng tính (`xls`, `xlsx`, `csv`), Văn bản (`txt`, `md`), Hình ảnh (`png`, `jpg`, `jpeg`, `gif`). **Xem trước:** ảnh ≤10 MB (thu nhỏ vừa cửa sổ); `txt`/`md`/`csv`: 256 KB đầu; `docx`/`pptx`: chỉ phần chữ (StAX, tắt DTD/thực thể ngoài, giới hạn giải nén 32 MB, tối đa 80.000 ký tự). `pdf`, `doc`, `ppt`, `xls`, `xlsx` ghi rõ "chưa hỗ trợ xem trước. Hãy tải về để mở"; nút Xem trước bị vô hiệu kèm lý do.
- **Giới hạn:** mặc định 25 MB/tệp (`storage.max.library.mb`, 1–200; Server gửi cho Client khi bắt tay). Tiêu đề ≤200, môn học ≤100 (bắt buộc), mô tả ≤2000 ký tự. Tên tệp được làm sạch: bỏ thư mục, ký tự điều khiển và `<>:"|?*`, chặn tên bắt đầu bằng ".", tên thiết bị Windows, tên >255 và đuôi không hỗ trợ.
- **Quyền (Server kiểm ở mọi request TCP và mọi lượt tải lên, tải về, xem trước):** tài liệu công khai mọi tài khoản đang hoạt động xem được; tài liệu nhóm chỉ thành viên ACTIVE của nhóm học tập còn hoạt động xem được, đọc trực tiếp bảng `chat_group_members` (không có danh sách thành viên thứ hai). Người ngoài đoán ID nhận "không tìm thấy" như ID không tồn tại. Bị xóa khỏi nhóm hoặc khóa tài khoản thì mất quyền ngay ở lần gọi kế tiếp. File Server xác thực token mỗi kết nối. Không có URL tải trực tiếp; tệp lưu bằng tên UUID trong `storage.library.dir` (mặc định `server-data/uploads/library`), tách khỏi tệp đính kèm bài viết. DB chỉ giữ tên lưu và SHA-256.
- **Tải lên:** kiểm tra metadata, quyền, tên, định dạng và dung lượng **trước khi nhận byte**. Sau khi nhận đủ thì kiểm chữ ký nội dung (PDF `%PDF-`, PNG/JPEG/GIF, OLE cho doc/ppt/xls, ZIP + `[Content_Types].xml` + thư mục `word/ppt/xl` cho OOXML, văn bản không chứa byte NUL), kiểm lại quyền rồi mới INSERT. Chống trùng theo (người tải lên, `requestId`): gửi lại sau lỗi mạng trả về đúng tài liệu đã tạo, và tệp nhận thừa của lượt trùng được dọn. **Khi DB đã tham chiếu tệp thì không xóa tệp dù lỗi gửi phản hồi.** Client tải về vào tệp tạm có tên riêng trong cùng thư mục rồi mới đổi tên, nên không ghi đè tệp sẵn có khi lỗi hoặc hủy.
- **Sửa/xóa/báo cáo:** sửa thông tin và phạm vi chia sẻ (công khai ⇄ nhóm mình tham gia); xóa mềm (`status=DELETED`, giữ tệp); tài liệu bị quản trị viên ẩn chỉ người tải lên còn thấy và không sửa được. Báo cáo theo lý do (Spam, Bản quyền, Không phù hợp, Sai thông tin, Khác — "Khác" bắt buộc mô tả); mỗi người chỉ một báo cáo đang mở cho mỗi tài liệu và không tự báo cáo tài liệu của mình.
- **Sự kiện `DOCUMENT_UPDATED`** chỉ mang mã tài liệu, mã nhóm, loại thay đổi và người làm, không có nội dung. Tài liệu nhóm chỉ gửi tới thành viên hiện tại; tài liệu công khai gửi tới Client v2. Đổi phạm vi chia sẻ thì người nhận cũ cũng được báo để gỡ khỏi danh sách. Client tải lại qua request có kiểm quyền.
- **Không đụng Nexora AI:** thư viện dùng bảng/thư mục/action riêng; không đưa tài liệu vào RAG, FastAPI hay n8n; nhánh upload AI giữ nguyên.
- **Quản trị Server — vẫn đúng 9 menu, chỉ thêm tab:**
  - Người dùng → "Nhóm & vai trò": thành viên, nhóm, vai trò, trạng thái, thời điểm vào/rời.
  - Nội dung → "Nhóm học tập", "Thảo luận nhóm" (chỉ metadata và độ dài, không hiện nội dung), "Tài liệu" (Ẩn/Hiện lại/Xóa mềm, có xác nhận, đóng các báo cáo đang mở), "Báo cáo tài liệu" (Ẩn tài liệu bị báo cáo/Đánh dấu đã xử lý/Bỏ qua, kèm ghi chú).
  - Giao tiếp → "Nhóm chat" (số thành viên/tin nhắn, thời điểm tin cuối, không hiện nội dung tin nhắn), "Gọi nhóm" (cuộc gọi đang diễn ra kèm người tham gia, cập nhật mỗi giây từ bộ nhớ Server; lịch sử từ V7; nút Kết thúc; số gói chuyển tiếp/loại bỏ thật của relay).
  - Tệp → "Thư viện tài liệu" (metadata tệp, kiểm tra có/thiếu trên đĩa) và nhãn phiên truyền `UPLOAD_DOCUMENT`/`DOWNLOAD_DOCUMENT`/`PREVIEW_DOCUMENT`.
  - Nhật ký: mọi thao tác quản trị ghi loại ADMIN.

  Truy vấn DB chạy trong SwingWorker. Khi Server đang dừng, thao tác trên tài liệu vẫn ghi DB nhưng nhật ký ghi rõ là không gửi được thông báo.
- **Migration V9** `V9__document_library.sql`: `documents`, `document_reports` (FK tới `users`/`study_groups`, UNIQUE (uploader_id, client_request_id), UNIQUE `stored_name`, một báo cáo mở/người/tài liệu qua cột sinh, CHECK phạm vi). **Chưa chạy — chờ chủ dự án xác nhận.** Cần V6 và V8 trước. Cũng thêm vào `database.sql` cho DB mới.
- **Kiểm thử:** `mvn -B -Pisolated-build clean package` → **BUILD SUCCESS, Client 77, Server 105 (8 bỏ qua vì cần cờ MySQL/E2E/GUI)**. Log `.integration-backups/g-logs/g4-build.log`. Test mới:
  - `DocumentServiceTest` (4) và `DocumentTransferHandlerTest` (5, luồng byte thật + thư mục tạm): chữ ký giả, nhóm người khác, quá cỡ không để lại tệp; XXE không được giải; mất phản hồi sau commit vẫn giữ tệp.
  - `DocumentSocketTest` (2, TCP thật, 3 Client v2 + 1 Client cũ).
  - `DocumentTransferClientTest` (8, File Server giả trên loopback: tiến độ, từ chối, đứt giữa chừng giữ tệp cũ, hủy dọn tệp tạm).
  - `DocumentLibraryPanelTest` (5), `DocumentLibraryControllerTest` (1).

  `ServerMenuSmokeTest` chạy với `-Dstudyconnect.test.gui=true` → 2/2 đạt: 9 menu vẫn dựng, chuyển trang và vẽ được; các tab mới nằm trong menu sẵn có. Log `g4-gui-smoke.log`. Thêm `GroupFeaturesReadOnlyTest` (chỉ đọc, cờ riêng `-Dstudyconnect.test.mysql.groups=true`, dùng sau khi áp dụng V6–V9).
- **Chưa chạy:** MySQL thật. DB cấu hình `localhost:3308` không chạy trên máy này. Máy có một MySQL khác ở cổng 3306 nhưng không phải DB của dự án, nên không dùng, không đổi cấu hình. Các test có DB ở trên dùng DAO trong bộ nhớ, không phải MySQL. Chưa nghiệm thu GUI nhiều máy: tải lên/tải về/xem trước giữa 3 Client, thành viên bị xóa mất quyền.

## G3 — Nhóm học tập (12/12/2026) — XONG PHẦN MÃ/TEST, CHỜ ÁP DỤNG V8 VÀ NGHIỆM THU GUI

- **Mục riêng "Nhóm học tập"** (thay placeholder): tìm theo tên/môn/chủ đề, lọc "Tất cả/Nhóm của tôi" và loại (Môn học/Lớp học/Chủ đề), phân trang 20; tạo/sửa nhóm (tên, môn/lớp/chủ đề, loại, công khai/riêng tư, cách tham gia, mô tả); tab Thảo luận (bài + trả lời một cấp, xóa theo quyền), Thành viên (đặt/gỡ quản trị viên, chuyển quyền chủ nhóm, xóa), Yêu cầu (duyệt/từ chối, thu hồi lời mời); hộp "Lời mời & yêu cầu"; trạng thái trống/đang tải/lỗi; nút "Mở trò chuyện nhóm" chuyển sang mục Tin nhắn và mở đúng hội thoại.
- **Một nguồn quyền:** mỗi nhóm học tập liên kết đúng một nhóm chat (`study_groups.chat_group_id` UNIQUE); thành viên, vai trò, tên, chủ nhóm lấy từ `chat_groups`/`chat_group_members`. Rời nhóm, xóa thành viên, chuyển quyền, đổi vai trò dùng chính lệnh `GROUP_*` (thêm `GROUP_SET_ROLE`). Nhóm chat thường không bắt buộc là nhóm học tập; chủ nhóm chat có thể liên kết nhóm chat có sẵn khi tạo.
- **Quy tắc công khai/riêng tư:** công khai — ai đăng nhập cũng tìm thấy và xem giới thiệu, tham gia tự do hoặc gửi yêu cầu chờ duyệt (hoặc chỉ qua lời mời); riêng tư — luôn chỉ qua lời mời, người ngoài tìm/đoán ID đều nhận "không tìm thấy" như ID không tồn tại. Bài thảo luận chỉ thành viên đang hoạt động đọc/ghi; bảng riêng `study_group_posts`, không dùng bảng `posts` nên không lọt vào Bảng tin/tìm kiếm công khai. Chuyển sang riêng tư/chỉ mời thì yêu cầu đang chờ bị hủy.
- **Chống trùng:** tạo nhóm và đăng bài dùng UUID do Client giữ khi gửi lại; mỗi người tối đa một yêu cầu/lời mời PENDING mỗi nhóm (khóa duy nhất trên cột sinh). Duyệt khi nhóm đầy thì yêu cầu được mở lại, không mất.
- **Sự kiện:** `STUDY_GROUP_UPDATED` (không kèm nội dung) chỉ tới thành viên/quản lý/người liên quan; người bị xóa chỉ nhận `GROUP_REMOVED`. Client tải lại qua request có kiểm quyền.
- **Migration V8** `V8__study_groups.sql`: `study_groups`, `study_group_requests`, `study_group_posts`. **Chưa chạy — chờ chủ dự án xác nhận.** Cần V6 trước.
- **Kiểm thử:** BUILD SUCCESS, **Client 63, Server 94 (8 bỏ qua)**. Mới: `StudyGroupServiceTest` (7), `StudyGroupSocketTest` (2 — TCP thật, 3 Client v2 + 1 Client cũ: nhóm riêng tư không lộ, mời/nhận, thảo luận, đặt quản trị viên, xóa thành viên mất quyền ngay, duyệt yêu cầu không hai lần), `StudyGroupsPanelTest` (3). **Chưa chạy với MySQL thật và chưa nghiệm thu GUI nhiều máy.**

## G2 — Cuộc gọi thoại/video nhóm (12/12/2026) — XONG PHẦN MÃ/TEST, CHƯA THỬ THIẾT BỊ THẬT

- **Giới hạn:** mặc định **6 người** cùng lúc (cấu hình `server.group.call.max.participants`, 3–8; Server gửi giới hạn cho Client, hiện ở tooltip nút gọi, nút “Tham gia (k/N)” và trạng thái cửa sổ gọi). Mỗi nhóm tối đa một cuộc đang diễn ra; bấm gọi khi nhóm đã có cuộc gọi thì tham gia cuộc đó.
- **Không thêm cổng:** dùng lại relay UDP thoại 50000 và video 50001. Gói nhóm có byte đầu `0xA7` (gói 1–1 bắt đầu bằng ký tự ASCII của callId) nên relay 1–1 giữ nguyên. Định dạng trong `common/.../GroupMediaPacket.java`.
- **Xác thực media:** Server cấp mã 64 bit ngẫu nhiên cho từng người qua TCP khi bắt đầu/tham gia; địa chỉ UDP chỉ được gắn nếu IP thuộc kết nối TCP của chính người đó. Server thay mã bằng userId trước khi chuyển tiếp, không gửi lại cho người nói, giới hạn kích thước và số gói/giây mỗi người. Rời, bị xóa khỏi nhóm, nhóm giải tán, mất kết nối/khóa tài khoản, im lặng media 30 giây hay kết thúc cuộc gọi đều thu hồi mã ngay.
- **Quyền:** chỉ thành viên ACTIVE (danh sách thành viên chat nhóm G1, không có danh sách riêng); không đồng thời ở cuộc gọi 1–1 và cuộc gọi nhóm. Ai cũng rời được; kết thúc cho mọi người: người bắt đầu, chủ nhóm hoặc quản trị viên nhóm. Lời mời hết hạn sau thời gian đổ chuông → bỏ lỡ.
- **Client:** thoại trộn nhiều nguồn (bộ đệm jitter riêng từng người, phát hiện giọng nói để không gửi khung im lặng, không phát lại tiếng mình); video 240x180, 8 khung/giây, JPEG 0,55, ghép theo từng người gửi (tối đa 2 frame dang dở/người, bỏ sau 500 ms). Cửa sổ lưới ô theo người, viền khi đang nói, danh sách trạng thái mời/tham gia/từ chối/bỏ lỡ/rời, mic/camera, rời, kết thúc cho mọi người. Ảnh của mình hiển thị soi gương và gửi bằng `CameraCapture.takeFrame` như cuộc gọi 1–1 — không thêm nút lật, không đổi quy ước hướng ảnh.
- **Migration V7** `V7__group_calls.sql`: `group_calls`, `group_call_participants` (lịch sử, kết quả tham gia, thời lượng). **Chưa chạy — chờ chủ dự án xác nhận.** Chưa có V7 thì cuộc gọi nhóm vẫn chạy, chỉ báo lỗi ghi lịch sử trong log.
- **Kiểm thử (JDK 17, `-Pisolated-build clean package`):** BUILD SUCCESS, **Client 60, Server 85 (8 bỏ qua vì cần cờ MySQL/E2E/GUI)**. Mới: `GroupMediaRouterTest` (7), `GroupCallServiceTest` (9, đồng hồ giả), `GroupCallSocketTest` (2 — TCP + relay UDP thật trên loopback với 3 người, Client cũ, người ngoài đoán mã, xóa thành viên giữa cuộc gọi, mất kết nối), `GroupMediaClientTest` (5) và smoke Swing cửa sổ gọi nhóm. **Chưa thử camera/micro/loa thật và chưa thử 3 máy qua LAN/Internet.**

## G1 — Chat nhóm trong mục Tin nhắn (12/12/2026) — XONG PHẦN MÃ/TEST, CHỜ ÁP DỤNG V6 VÀ NGHIỆM THU GUI

Đồng bộ: working tree cũ (M3–M6 trước PR #3) được sao lưu ở `.integration-backups/20261212-pre-sync-07d66ae/` (zip + diff + danh sách) và `git stash` cục bộ, rồi `git merge --ff-only origin/main` lên `07d66ae`. Bản cũ chỉ khác 4 file và đều cũ hơn `origin/main`; không reset hard, không xóa gì.

- **Giao thức v2 có bắt tay:** action mới `CLIENT_HELLO`; Server ghi phiên bản trên từng kết nối và chỉ gửi sự kiện mới (`GROUP_*`) cho Client v2. Client cũ không gửi HELLO nên vẫn dùng được chat 1–1/cuộc gọi như trước và không bị ngắt vì sự kiện lạ. Client mới gặp Server cũ thì tự về v1, nút “Tạo nhóm” bị vô hiệu kèm lý do. Client mới cũng bỏ qua loại sự kiện chưa biết thay vì đóng kết nối.
- **Server:** `GroupChatDAO`, `GroupChatService`, 11 action `GROUP_*`, sự kiện `GROUP_MESSAGE_RECEIVED/GROUP_RECEIPT_UPDATED/GROUP_UPDATED/GROUP_REMOVED`. Quyền kiểm tra ở Server theo bảng thành viên: người ngoài đoán `groupId` nhận FORBIDDEN; tin TEXT chỉ được ghi khi người gửi còn ACTIVE ngay tại câu INSERT. Chống trùng theo (người gửi, `clientMessageId`) và đối chiếu đúng nhóm.
- **Quy định lịch sử:** thành viên mới/được thêm lại chỉ xem tin sau thời điểm được thêm; người rời/bị xóa mất quyền xem ngay, nhận `GROUP_REMOVED` rồi không nhận thêm sự kiện. Chủ nhóm rời: chuyển quyền cho người được chọn hoặc tự động (quản trị viên rồi thành viên tham gia sớm nhất); người cuối rời thì nhóm giải tán. Tối thiểu 3 người khi tạo, tối đa 50 (Server gửi giới hạn cho Client).
- **Client:** danh sách hội thoại chung 1–1 + nhóm; tạo nhóm chọn nhiều người (tìm kiếm SEARCH_USERS); thông tin nhóm (vai trò, đổi tên, thêm/xóa, chuyển quyền, rời nhóm); tin hệ thống; tên người gửi; “Đã nhận/Đã xem x/y” và danh sách người đã xem; gửi lại tin lỗi cùng mã; tải tin cũ hơn (cả 1–1); đồng bộ lại sau kết nối lại; gỡ nhóm khi bị xóa.
- **Migration V6** `server/src/main/resources/db/migration/V6__group_conversations.sql` (chỉ CREATE TABLE IF NOT EXISTS): `chat_groups`, `chat_group_members`, `chat_group_messages`; cũng thêm vào `database.sql` cho DB mới. **Chưa chạy trên DB nào — chờ chủ dự án xác nhận.**
- **Kiểm thử đã chạy (JDK 17, `-Pisolated-build clean package`):** BUILD SUCCESS, Client 55 test, Server 67 test (8 bỏ qua vì cần cờ MySQL/E2E/GUI). Mới: `GroupChatServiceTest` (10, DAO trong bộ nhớ), `GroupChatSocketTest` (3, socket TCP thật, 5 Client gồm 1 Client cũ), `TCPClientProtocolTest` (4), smoke Swing nhóm trong `PackagedClientSmoke`. **Chưa chạy MySQL thật** (máy này không có MySQL), chưa nghiệm thu 3 GUI Client thật.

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
