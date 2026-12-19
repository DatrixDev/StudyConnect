# StudyConnect

Ứng dụng học tập Client–Server viết bằng Java 17. Gồm mạng xã hội học tập (bài viết, bình luận, theo dõi, thông báo), nhắn tin và nhóm chat, gọi thoại/video 1–1 và gọi nhóm, nhóm học tập, thư viện tài liệu có bảng xếp hạng, kiểm duyệt nội dung, và trợ lý **Nexora AI**: hỏi đáp có trích dẫn tài liệu, tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý tài liệu.

Tiến độ, kết quả kiểm thử và việc còn chờ: [IMPLEMENTATION_PROGRESS.md](IMPLEMENTATION_PROGRESS.md). Lịch sử thay đổi: [CHANGELOG.md](CHANGELOG.md). Bàn giao vận hành: [HANDOVER.md](HANDOVER.md).

## Thành phần

| Module / thư mục | Vai trò |
|---|---|
| `common` | DTO, giao thức TCP (`ActionType`, `ProtocolInfo`, `Permission`), định dạng tệp, design token giao diện |
| `client` | Ứng dụng desktop Swing + FlatLaf cho người dùng; chế độ Sáng/Tối |
| `server` | TCP Server, File Server, relay UDP cho cuộc gọi, GUI quản trị, MySQL (JDBC), HTTP nội bộ cho AI, sao lưu/khôi phục |
| `n8n/` | Mã nguồn và JSON của 8 workflow Nexora (RAG, lập chỉ mục, học tập, kiểm duyệt, bảo mật) |
| `ai-document-extractor/` | Dịch vụ Python trích xuất văn bản và OCR cho máy AI |
| `deploy/` | Triển khai Server lên VPS (CI/CD), compose cho máy AI |

Máy AI chạy riêng (Ollama với model Qwen, Qdrant, n8n, extractor) và chỉ kết nối với Server qua mạng nội bộ Tailscale. Không mở các dịch vụ này ra Internet. Xem [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Build và chạy

Cần JDK 17 và Maven 3.9 trở lên.

```powershell
mvn -B -ntp clean package
```

- Server: chạy lớp `com.studyconnect.server.ServerApplication` để mở GUI quản trị, hoặc thêm `--auto-start` để khởi động dịch vụ ngay (dùng cho systemd trên VPS). Cấu hình nằm ở `server-data/config/server.properties`; mật khẩu và secret lấy từ biến môi trường.
- Client:

  ```powershell
  .\run-client.ps1 -ServerHost <địa chỉ Server> -TcpPort 2006 -FilePort 2007
  ```

Chi tiết cổng, biến môi trường, thứ tự cập nhật và rollback: [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md).

## Kiểm thử

```powershell
mvn -B -ntp test
```

Test giao diện, MySQL và E2E cần bật cờ riêng. Test E2E không bao giờ được trỏ vào database thật. Xem [docs/TESTING_GUIDE.md](docs/TESTING_GUIDE.md).

## Tài liệu

| Chủ đề | Tài liệu |
|---|---|
| Kiến trúc, luồng dữ liệu, danh sách action, permission, cổng | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) |
| Triển khai, biến môi trường, rollback, lỗi thường gặp | [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md), [docs/CICD_SETUP.md](docs/CICD_SETUP.md) |
| Migration database | [docs/DATABASE_MIGRATION.md](docs/DATABASE_MIGRATION.md) |
| Vai trò và quyền | [docs/RBAC_GUIDE.md](docs/RBAC_GUIDE.md) |
| Kiểm duyệt | [docs/MODERATION_GUIDE.md](docs/MODERATION_GUIDE.md) |
| Nexora AI | [docs/NEXORA_AI_GUIDE.md](docs/NEXORA_AI_GUIDE.md), [docs/AI_LEARNING_GUIDE.md](docs/AI_LEARNING_GUIDE.md), [docs/AI_ADMIN_GUIDE.md](docs/AI_ADMIN_GUIDE.md) |
| Workflow n8n | [docs/N8N_WORKFLOWS.md](docs/N8N_WORKFLOWS.md), [n8n/README.md](n8n/README.md) |
| Trích xuất tài liệu, OCR | [docs/OCR_GUIDE.md](docs/OCR_GUIDE.md) |
| Bảo mật | [docs/SECURITY_GUIDE.md](docs/SECURITY_GUIDE.md), [docs/SECURITY_AUDIT.md](docs/SECURITY_AUDIT.md) |
| Sao lưu, khôi phục | [docs/BACKUP_RESTORE.md](docs/BACKUP_RESTORE.md) |
| Thống kê tài liệu, nhóm | [docs/DOCUMENT_STATS_GUIDE.md](docs/DOCUMENT_STATS_GUIDE.md), [docs/GROUP_FEATURES_GUIDE.md](docs/GROUP_FEATURES_GUIDE.md) |
| Giao diện, Sáng/Tối | [docs/UI_GUIDE.md](docs/UI_GUIDE.md) |
| Kiểm thử | [docs/TESTING_GUIDE.md](docs/TESTING_GUIDE.md) |
| Kế hoạch nâng cấp | [docs/UPGRADE_PLAN.md](docs/UPGRADE_PLAN.md) |
