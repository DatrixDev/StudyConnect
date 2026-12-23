# Xác minh Demo Data Seeder và Activity Simulator

Ngày kiểm tra: 22/12/2026. Toàn bộ lần seed và cleanup trong quá trình phát triển chạy trên database thử nghiệm tên ngẫu nhiên trong container MySQL riêng. Database StudyConnect đang dùng trên máy chính chưa được seed hay cleanup bởi tính năng này. Không SSH, deploy, commit hoặc push.

## Kết quả build

Lệnh Maven cuối dùng Java 17, profile `isolated-build,deploy-dist`, bật GUI smoke test và bài test demo MySQL; chạy `clean verify` cho Common, Client và Server.

| Module | Kết quả |
|---|---|
| Common | Build thành công |
| Client | 153 test, 0 lỗi, 0 bỏ qua |
| Server | 360 test, 0 lỗi, 38 bỏ qua theo cấu hình opt-in có sẵn |
| Demo | 5 unit test và 1 bài tích hợp MySQL nằm trong số test Server, đều qua |
| GUI Server | `ServerMenuSmokeTest` 3 test và `ServerThemeRenderTest` 3 test đều qua |

Log: `.integration-backups/demo-seeder-20261222/final-tests.log` (chỉ ở máy phát triển, không đưa vào Git). `git diff --check` không báo lỗi.

## Phạm vi tích hợp đã kiểm tra

- Seed đúng số lượng mặc định: 20 tài khoản, 20 avatar, 80 bài đăng gồm 30 ảnh, 250 bình luận gồm trả lời, 500 like, 100 follow, 25 tài liệu, 5 nhóm, 200 tin nhắn riêng, 100 tin nhắn nhóm, 30 cuộc gọi lịch sử và khoảng 100 thông báo có nguồn từ hoạt động đã tạo. Seed lần hai không nhân đôi bản ghi.
- Tài khoản dùng vai trò USER, mật khẩu hash bằng cơ chế của dự án; ngày đăng ký và thời điểm bài viết, bình luận, tin nhắn có thứ tự hợp lệ. Kiểm tra tệp ảnh/tài liệu bằng checksum, giải mã ảnh và tải tệp qua File Server thực.
- Đăng nhập qua TCP thực, đọc bài viết, bình luận, hội thoại, nhóm và thư viện tài liệu; thống kê bảng xếp hạng khớp số tài liệu đã đăng.
- Mỗi loại hoạt động simulator được thử qua giao thức TCP/Service thật: bài viết, ảnh, tài liệu, bình luận, trả lời, like, follow, tin nhắn cá nhân và nhóm. Một client quan sát nhận Server Event. Lệnh stop kết thúc vòng chạy. Tài liệu demo không khởi chạy lập chỉ mục AI.
- Backup toàn database thử nghiệm được phục hồi vào database khác; so sánh số hàng, dấu vân tay bản ghi và hai audit trigger. Cleanup từ chối khi tài khoản thật đã bình luận vào bài demo; từ chối tệp bị sửa checksum. Sau khi gỡ xung đột trong fixture, cleanup chỉ xóa dữ liệu demo, giữ nguyên tài khoản thật. Thử quota 1 MB xác nhận seed thất bại có rollback.
- Kiểm tra tải tài nguyên thật từ Wikimedia Commons: ảnh JPEG Arduino (213.034 byte) và PDF hướng dẫn Python (692.856 byte), đều có giấy phép CC BY-SA 4.0 và metadata nguồn. Bộ lọc chủ đề loại kết quả PDF không liên quan. Log tải: `.integration-backups/demo-seeder-20261222/online-assets-verified.log`.

## Giới hạn xác minh

- Chưa chạy seed trên database StudyConnect chính hoặc trên VPS. Chủ dự án chủ động chạy một lệnh khi sẵn sàng: `./deploy/demo.ps1 seed` trên PowerShell, hoặc `bash deploy/demo.sh seed` trên Ubuntu theo [hướng dẫn](DEMO_DATA.md).
- Chưa quan sát thủ công giao diện Client nhiều máy, camera/micro hay mạng LAN. Bài tích hợp đã kiểm tra giao thức TCP, File Server, Server Event và nội dung tệp; GUI smoke test Server đã qua.
- 38 bài test Server opt-in ngoài phạm vi cấu hình lệnh cuối được bỏ qua, không có bài test nào bị vô hiệu hóa để tính năng demo qua kiểm thử.
- Nguồn tài nguyên mạng có thể thay đổi. Khi không tải được tài nguyên phù hợp, seeder dùng ảnh minh họa Java2D và tài liệu TXT nguyên bản đã chuẩn bị sẵn; không dùng AI hay file giả/rỗng.

## File thay đổi

- Cấu hình và lệnh chạy: `deploy/demo.properties`, `deploy/demo.ps1`, `deploy/demo.sh`, `.gitignore`, `README.md`.
- Nội dung: `server/src/main/resources/demo/topics.tsv`.
- Module mới `server/src/main/java/com/studyconnect/server/demo/`: `DemoConfig`, `DemoSql`, `DemoBackup`, `DemoContent`, `DemoAssets`, `DemoSeeder`, `DemoCleanup`, `DemoRegistry`, `DemoPeer`, `DemoSimulator`, `DemoCli`.
- Tích hợp giao thức và Event: `ClientHandler.java`, `RequestRouter.java`.
- Test: `DemoUnitTest.java`, `DemoMySqlTest.java`.
- Tài liệu: `docs/DEMO_DATA.md`, file này.

Không thay đổi migration V1–V16, cấu hình AI, workflow n8n, dữ liệu MySQL chính, volume Docker hay thư mục upload thật.
