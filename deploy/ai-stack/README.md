# AI stack (máy AI)

`docker-compose.yml` chạy **n8n 2.45.7**, **Qdrant** và **extractor** (`ai-document-extractor`) cho Nexora AI.
**Không có container Ollama**: Ollama chạy trên Windows ở cổng 11434, container gọi qua `host.docker.internal`.

## Nguyên tắc

- Cổng chỉ bind `AI_BIND_IP` (mặc định `127.0.0.1`). Khi VPS cần gọi thẳng (webhook n8n, snapshot Qdrant), đặt IP
  Tailscale của máy AI. Không bind `0.0.0.0`, không mở n8n Admin UI, Qdrant, Ollama ra Internet.
- Volume dữ liệu là `external`: compose **dùng lại** volume đang có. Không chạy `docker compose down -v`, không xóa volume.
- Không có secret trong compose. Giá trị nằm trong `.env` (không commit) và Credential của n8n.
- Phiên bản Qdrant phải ghi đúng bản đang chạy (`QDRANT_IMAGE`), để tránh nâng cấp dữ liệu ngoài ý muốn.

## Chuyển từ container đang chạy sang compose này (chủ dự án tự làm)

1. Sao lưu trước: xuất workflow n8n (`n8n export:workflow --all`) và tạo snapshot Qdrant.
2. Ghi lại tên volume, phiên bản image, khóa mã hóa n8n:
   ```powershell
   docker volume ls
   docker inspect <container-n8n> --format "{{.Config.Image}}"
   docker inspect <container-qdrant> --format "{{.Config.Image}}"
   docker exec <container-n8n> cat /home/node/.n8n/config
   ```
3. Tạo `deploy/ai-stack/.env` từ `.env.example` và `n8n/.env` từ `n8n/.env.example`. Điền `N8N_VOLUME`,
   `QDRANT_VOLUME`, `QDRANT_IMAGE`, `N8N_ENCRYPTION_KEY`.
4. Dừng container cũ, **không xóa volume**: `docker stop <n8n-cũ> <qdrant-cũ> <extractor-cũ>`.
5. Chạy `docker compose --env-file .env up -d`, rồi kiểm tra `docker compose ps`: cả ba phải `healthy`.
6. Mở trang **Quản lý Nexora AI → Dịch vụ** trên GUI Server để kiểm tra kết nối từ VPS.
7. Nếu có lỗi, dừng compose bằng `docker compose stop` rồi `docker start` container cũ. Dữ liệu vẫn nằm nguyên trong volume.

## Chưa kiểm chứng

Máy phát triển không có Docker. Tệp đã được kiểm cú pháp YAML và kiểm rằng mọi cổng mặc định bind `127.0.0.1`,
nhưng chưa chạy `docker compose config` hay `up` thật. Hãy chạy `docker compose --env-file .env config` trên máy AI trước.
