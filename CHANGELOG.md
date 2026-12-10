# Changelog

## 2026-12-10 — M2: Phiên đăng nhập và kiểm tra MySQL

- Xác nhận MySQL 8.4.11 hoạt động sau khi chủ dự án bật Docker; 3 test schema/index/UserDAO chỉ đọc đạt.
- Phiên có hạn tuyệt đối 12 giờ mặc định, có tùy chỉnh VM option; hỗ trợ thu hồi theo user và dọn/đóng socket hết phiên.
- Kiểm tra tài khoản ACTIVE phía Server, chặn token bị thu hồi trong lúc chờ DB và dọn token mới nếu đăng nhập bị khóa/lỗi DB.
- Khóa tài khoản thu hồi mọi token, disconnect TCP và ghi log quản trị; mở khóa yêu cầu đăng nhập lại.
- Đồng bộ membership socket/token, online theo kết nối hợp lệ, lọc event theo phiên và đóng socket dùng chung token sau logout.
- Kết thúc call/audio relay khi người dùng mất kết nối cuối cùng; kiểm tra ACTIVE cho upload/download bài viết.
- Hoàn thiện validation độ dài đăng ký; giữ PBKDF2 và giao thức frame cũ.
- Build/package thành công, 31 test đạt khi bật MySQL. Không thay dữ liệu/schema hoặc xử lý AI riêng; GUI và nghiệp vụ ghi MySQL chưa được nghiệm thu.

## 2026-12-10 — M1: Giám sát mạng và vòng đời socket Server

- Thêm trang giám sát TCP/UDP theo ServerTheme, dữ liệu thật mỗi giây và ngắt kết nối quản trị theo connection ID.
- Đếm request/response, byte TCP và packet/byte/lỗi UDP bằng LongAdder.
- Giới hạn TCP worker 128 và File worker 16, không xếp hàng socket vô hạn.
- File stop đóng các socket đang truyền; áp dụng read timeout 30 giây.
- Chặn chạy lại đối tượng đã dừng; trì hoãn bind UDP tới start; giải phóng TCP khi UDP bind thất bại.
- Giữ peer khi đăng ký relay call lặp.
- Bắt lỗi cấu hình thiếu AI internal secret trong controller khởi động; không thay đổi API hoặc xử lý AI.
- Thêm 9 kiểm thử socket thật với JUnit test scope; build/package thành công.
- Ghi audit ban đầu, phần chưa hoàn thiện và hướng dẫn chạy trong README/IMPLEMENTATION_PROGRESS.

Tại thời điểm M1, MySQL localhost:3308 chưa kết nối được; vấn đề môi trường đã được giải quyết ở M2. Chưa hoàn tất toàn bộ yêu cầu nâng cấp hoặc QA GUI/LAN/media. Không thay đổi database hoặc logic Nexora AI.
