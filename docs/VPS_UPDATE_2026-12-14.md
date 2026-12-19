# Cập nhật VPS ngày 14/12/2026

Đã thực hiện qua SSH theo yêu cầu chủ dự án, bằng tài khoản `studyadmin` và key riêng đã có. Không sử dụng mật khẩu root từ ảnh, không tắt xác minh host key.

- VPS: `161.248.4.200:8686`; working directory `/opt/studyconnect`.
- Source cập nhật fast-forward từ `07d66ae` tới `a7257d3`. Thay đổi local `docker-compose.yml` được sao lưu và giữ nguyên; cấu hình MySQL, uploads và AI không bị ghi đè.
- Common/Server build/profile runtime thành công trên VPS; 108 test phát hiện, 97 đạt, 11 test opt-in bỏ qua ở lượt build đầu.
- Sau xác nhận riêng của chủ dự án, sao lưu MySQL rồi áp dụng V6 → V9: xác minh đủ 10 bảng mới. MySQL VPS 8.4.13.
- Dump trước migration: `/home/studyadmin/studyconnect-backups/20261214-020839/studyconnect-before-v6-v9.sql`, 35.461 byte; SHA-256 `c922a81c23423bd649db908e2c4e8158d697eda61eb1e53ac7b027bef26b283d`.
- Server được chuyển từ tiến trình chạy thủ công sang `studyconnect-admin.service` của user. Giữ đúng phiên XFCE `:10.0`, cấu hình và các biến ứng dụng của tiến trình cũ; secret chỉ lưu trên VPS với quyền hạn chế.
- Release đang dùng: `/opt/studyconnect/releases/a7257d3-20261214`; symlink `/opt/studyconnect/current`. Có runtime phục hồi `legacy-07d66ae-20261214`, đã khởi động/health thành công trước khi chuyển bản mới. Runtime phục hồi giữ code cũ và chỉ thêm bootstrap startup/health.
- Health cuối: đúng release/PID, TCP 2006/2007 và UDP 50000/50001 thuộc tiến trình Java, TCP PING/PONG và JDBC đạt. AI HTTP 8081 không có listener ở bản cũ và không được bật thêm; chưa nghiệm thu AI end-to-end.
- Chạy thêm **7 test MySQL chỉ đọc**, gồm DatabaseReadOnlyTest, MilestoneReadOnlyTest, GroupFeaturesReadOnlyTest: đều đạt, không lỗi/bỏ qua. Health sau test vẫn đạt.

Backup source/runtime/config, process snapshot có môi trường nhạy cảm và log triển khai nằm trong `/home/studyadmin/studyconnect-backups/20261214-020839/`; không tải secret hoặc dump về Git. Chưa kiểm thử ba GUI Client, media/LAN/Internet đầy đủ. Không tạo commit/push trong phiên cập nhật VPS này.

Xem trạng thái trên VPS (chạy với user studyadmin):

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DBUS_SESSION_BUS_ADDRESS="unix:path=$XDG_RUNTIME_DIR/bus"
systemctl --user status studyconnect-admin.service --no-pager
python3 /opt/studyconnect/current/deploy/runtime.py preflight
journalctl --user -u studyconnect-admin.service -n 100 --no-pager
```

Client cần dùng bản mới và kết nối host `161.248.4.200`, TCP `2006`, File `2007`. Khi reboot VPS cần đăng nhập lại XFCE/XRDP; autostart ghi phiên và mở service. Không xóa `server-data`, shared hoặc release đang dùng.
