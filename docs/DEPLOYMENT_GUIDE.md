# Hướng dẫn triển khai và vận hành

Tài liệu tổng hợp: thành phần chạy ở đâu, cổng, biến môi trường, build, chạy, thứ tự triển khai đợt nâng cấp, rollback và
lỗi thường gặp. Các bước có ghi **[Chủ dự án]** chỉ chủ dự án thực hiện; tài liệu này không tự thay đổi VPS, máy AI,
database hay n8n.

| Chủ đề chi tiết | Tài liệu |
|---|---|
| Sơ đồ thành phần, luồng dữ liệu | [ARCHITECTURE.md](ARCHITECTURE.md) |
| CI/CD, bootstrap VPS, systemd, rollback code | [CICD_SETUP.md](CICD_SETUP.md) |
| Migration V10–V15 | [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md) |
| Sao lưu, khôi phục, chế độ bảo trì | [BACKUP_RESTORE.md](BACKUP_RESTORE.md) |
| Cấu hình và kiểm tra bảo mật | [SECURITY_GUIDE.md](SECURITY_GUIDE.md), [SECURITY_AUDIT.md](SECURITY_AUDIT.md) |
| Workflow n8n | [N8N_WORKFLOWS.md](N8N_WORKFLOWS.md), [n8n/README.md](../n8n/README.md) |
| Compose máy AI, extractor/OCR | [deploy/ai-stack/README.md](../deploy/ai-stack/README.md), [OCR_GUIDE.md](OCR_GUIDE.md) |
| Kiểm thử | [TESTING_GUIDE.md](TESTING_GUIDE.md) |

## 1. Thành phần và nơi chạy

| Thành phần | Máy | Chạy bằng | Ghi chú |
|---|---|---|---|
| Java Server: TCP, File Server, relay UDP, HTTP nội bộ AI, GUI quản trị Swing | VPS Ubuntu, trong phiên XFCE | User service `studyconnect-admin.service` → `deploy/runtime.py run` → `ServerApplication --auto-start` | Java 17. Thư mục làm việc `/opt/studyconnect` |
| MySQL 8.4 | VPS | Docker, container `studyConnect-mysql` (`docker-compose.yml` ở gốc repo) | Cổng 3308 → 3306. Xem cảnh báo ở [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 1 |
| n8n 2.45.7 | Máy AI (Windows + Docker Desktop) | `deploy/ai-stack/docker-compose.yml` hoặc container đang có | Chạy 8 workflow v3 |
| Qdrant | Máy AI | Như trên | Collection `studyconnect_documents` |
| ai-document-extractor | Máy AI | Như trên, image build từ `ai-document-extractor/` | Trích xuất, OCR |
| Ollama | Máy AI, **chạy trực tiếp trên Windows** | Không phải container | Cổng 11434; container gọi qua `host.docker.internal` |
| Tailscale | VPS và máy AI | | Kênh duy nhất giữa Server và máy AI |
| Client Swing | Máy người dùng | `run-client.ps1` hoặc `java -jar` | Java 17 |

> **Ollama:** không khởi động container Ollama nào (ví dụ `studyconnect-ollama`, nếu máy AI còn container cũ) khi Ollama
> trên Windows đang giữ cổng 11434. Compose trong repo cố ý không có service Ollama.

## 2. Cổng và dịch vụ

| Cổng | Giao thức | Dịch vụ | Máy | Cấu hình | Mở ra Internet |
|---|---|---|---|---|---|
| 2006 | TCP | TCP Server (TLS cùng cổng khi bật) | VPS | `server.tcp.port` | Có |
| 2007 | TCP | File Server (TLS cùng cổng khi bật) | VPS | `server.file.port` | Có |
| 50000 | UDP | Relay thoại | VPS | `server.audio.udp.port` | Có |
| 50001 | UDP | Relay video | VPS | `server.video.udp.port` | Có |
| 8081 | TCP | HTTP nội bộ cho n8n | VPS | `ai.http.bind.host`, `ai.http.port` | **Không**, chỉ IP Tailscale |
| 3308 | TCP | MySQL | VPS | `db.url` | **Không**, chỉ `127.0.0.1` |
| SSH | TCP | Quản trị, CI deploy | VPS | [CICD_SETUP.md](CICD_SETUP.md) | Có (CI dùng khóa SSH riêng) |
| 5678 | TCP | n8n (webhook, Admin UI) | Máy AI | `N8N_PORT`, `AI_BIND_IP` | **Không** |
| 6333 | TCP | Qdrant | Máy AI | `QDRANT_PORT`, `AI_BIND_IP` | **Không** |
| 8001 | TCP | extractor (container 8000) | Máy AI | `EXTRACTOR_PORT`, `AI_BIND_IP` | **Không** |
| 11434 | TCP | Ollama | Máy AI | `STUDYCONNECT_OLLAMA_URL` (n8n) | **Không** |

TCP/File/UDP nghe trên `server.bind.host` (mặc định `0.0.0.0`). Health check của `deploy/runtime.py` cố định các cổng
2006, 2007, 50000, 50001 (và 8081 nếu bản trước đó có) và gửi `PING` tới `127.0.0.1:2006`, nên trên VPS giữ nguyên các cổng
này và để `server.bind.host` là `0.0.0.0` hoặc `127.0.0.1`.

## 3. Biến môi trường và cấu hình

Thứ tự ưu tiên của Server: biến môi trường > `server-data/config/server.properties` > mặc định trong mã. Biến môi trường
chỉ được đọc khi tiến trình khởi động. Chi tiết thời điểm có hiệu lực: [SECURITY_GUIDE.md](SECURITY_GUIDE.md) mục 1.

### 3.1 Server (`/opt/studyconnect/shared/server.env`, mẫu `deploy/vps/server.env.example`)

| Biến | Khóa `server.properties` | Mặc định | Bí mật |
|---|---|---|---|
| `STUDYCONNECT_DB_PASSWORD` | `db.password` | rỗng (lấy từ `database.properties`) | Có |
| `STUDYCONNECT_AI_INTERNAL_SECRET` | — | trống: HTTP nội bộ AI không chạy | Có |
| `NEXORA_RAG_URL` | `ai.rag.url` | `http://localhost:5678/webhook/studyconnect/ai/rag/query` (luồng `AI_RAG_QUERY` cũ) | |
| `NEXORA_RAG_AUTH_HEADER` | — | `X-StudyConnect-Secret` | |
| `NEXORA_RAG_AUTH_VALUE` | — | trống: dùng `STUDYCONNECT_AI_INTERNAL_SECRET` | Có |
| `NEXORA_CHAT_URL` | `ai.chat.url` | trống: chat dùng luồng v2 | |
| `NEXORA_INGEST_URL` | `ai.ingest.url` | trống: không lập chỉ mục | |
| `NEXORA_QUIZ_URL`, `NEXORA_FLASHCARD_URL`, `NEXORA_SUMMARY_URL`, `NEXORA_RECOMMEND_URL` | `ai.quiz.url`, `ai.flashcard.url`, `ai.summary.url`, `ai.recommend.url` | trống: tính năng tương ứng tắt | |
| `NEXORA_MODERATION_URL`, `NEXORA_SECURITY_URL` | `ai.moderation.url`, `ai.security.url` | trống | |
| `NEXORA_CHAT_MODEL` | `ai.chat.model` | trống: model mặc định của workflow | |
| `NEXORA_N8N_HEALTH_URL` | `ai.health.n8n.url` | trống | |
| `NEXORA_OLLAMA_URL` | `ai.health.ollama.url` | trống | |
| `NEXORA_QDRANT_URL` | `ai.health.qdrant.url` | trống | |
| `NEXORA_QDRANT_API_KEY` | — | trống | Có |
| `NEXORA_EXTRACTOR_URL` | `ai.health.extractor.url` | trống | |
| `NEXORA_QDRANT_COLLECTION` | `backup.qdrant.collection` | trống: không snapshot Qdrant | |
| `NEXORA_N8N_API_URL` | `backup.n8n.api.url` | trống | |
| `NEXORA_N8N_API_KEY` | — | trống: không xuất workflow khi sao lưu | Có |
| `STUDYCONNECT_BACKUP_DIR` | `backup.dir` | `server-data/backups` | |
| `STUDYCONNECT_BACKUP_OFFSITE_DIR` | `backup.offsite.dir` | trống | |
| `STUDYCONNECT_BACKUP_VERIFY_DB_URL` | `backup.verify.db.url` | trống: không khôi phục thử | |
| `STUDYCONNECT_BACKUP_VERIFY_DB_USERNAME` | `backup.verify.db.username` | trống | |
| `STUDYCONNECT_BACKUP_VERIFY_DB_PASSWORD` | — | trống | Có |
| `STUDYCONNECT_TLS_KEYSTORE` | `server.tls.keystore` | trống | |
| `STUDYCONNECT_TLS_KEYSTORE_PASSWORD` | — | trống | Có |
| `STUDYCONNECT_RESTORE_DB_PASSWORD` | — (chỉ `BackupTool restore-test`) | trống | Có |
| `STUDYCONNECT_RELEASE` | — | `runtime.py` tự đặt bằng tên release, dùng cho health check | |

Thuộc tính JVM `-Dstudyconnect.session.timeout.minutes` đổi giá trị mặc định (720) của `server.session.timeout.minutes`.

### 3.2 Khóa `server.properties` liên quan triển khai

| Khóa | Mặc định | Ghi chú |
|---|---|---|
| `server.bind.host` | `0.0.0.0` | Xem mục 2 |
| `server.tcp.port` / `server.file.port` | `2006` / `2007` | Phải khác nhau |
| `server.audio.udp.port` / `server.video.udp.port` | `50000` / `50001` | Phải khác nhau |
| `server.tls.mode` | `off` | `off` / `optional` / `required` ([SECURITY_GUIDE.md](SECURITY_GUIDE.md) mục 4.2) |
| `ai.http.bind.host` / `ai.http.port` | `0.0.0.0` / `8081` | Production: IP Tailscale của VPS |
| `db.url`, `db.username` | từ `database.properties` trên classpath | Trên VPS là `shared/database.properties` |
| `db.connect.timeout.seconds` / `db.query.timeout.seconds` | `5` / `15` | |
| `storage.upload.dir`, `storage.avatar.dir`, `storage.library.dir`, `ai.upload.dir` | `server-data/uploads/posts`, `…/avatars`, `…/library`, `…/ai` | Đường dẫn tương đối theo thư mục làm việc |
| `log.file.dir` | `server-data/logs` | |
| `backup.dir` | `server-data/backups` | |

Các khóa AI, học tập, sao lưu còn lại: [NEXORA_AI_GUIDE.md](NEXORA_AI_GUIDE.md), [AI_LEARNING_GUIDE.md](AI_LEARNING_GUIDE.md),
[AI_ADMIN_GUIDE.md](AI_ADMIN_GUIDE.md), [BACKUP_RESTORE.md](BACKUP_RESTORE.md).

### 3.3 Client

| Tham số / biến | Mặc định | Bí mật | Ghi chú |
|---|---|---|---|
| Tham số 1: host | `localhost` | | `java -jar <jar> <host> <tcp> <file>` |
| Tham số 2: cổng TCP | `2006` | | |
| Tham số 3: cổng File | cổng TCP + 1 | | |
| `run-client.ps1 -ServerHost / -TcpPort / -FilePort / -SkipBuild` | `localhost` / `2006` / `2007` / không | | `-SkipBuild` dùng bản đã build |
| `STUDYCONNECT_TLS` hoặc `-Dstudyconnect.tls` | tắt | | `on`, `true`, `1`, `required` để bật |
| `STUDYCONNECT_TLS_PIN` hoặc `-Dstudyconnect.tls.pin` | trống | | SHA-256 chứng chỉ Server |
| `STUDYCONNECT_TLS_TRUSTSTORE` hoặc `-Dstudyconnect.tls.truststore` | trống | | PKCS12 |
| `STUDYCONNECT_TLS_TRUSTSTORE_PASSWORD` | trống | Có | Chỉ biến môi trường |

### 3.4 Máy AI: `deploy/ai-stack/.env` (mẫu `.env.example`)

| Biến | Mặc định | Bí mật | Ghi chú |
|---|---|---|---|
| `AI_BIND_IP` | `127.0.0.1` | | Hoặc IP Tailscale của máy AI. Không dùng `0.0.0.0` |
| `N8N_VOLUME`, `QDRANT_VOLUME` | bắt buộc | | Tên volume đang có (`docker volume ls`) |
| `QDRANT_SNAPSHOT_VOLUME` | `studyconnect_qdrant_snapshots` | | Được tạo nếu chưa có |
| `N8N_VERSION` | `2.45.7` | | |
| `QDRANT_IMAGE` | bắt buộc | | Đúng phiên bản Qdrant đang chạy |
| `N8N_CONTAINER_NAME`, `QDRANT_CONTAINER_NAME`, `EXTRACTOR_CONTAINER_NAME` | `studyconnect-n8n`, `studyconnect-qdrant`, `studyconnect-extractor` | | |
| `N8N_PORT`, `QDRANT_PORT`, `EXTRACTOR_PORT` | `5678`, `6333`, `8001` | | |
| `N8N_ENCRYPTION_KEY` | bắt buộc | Có | Phải đúng khóa của volume n8n hiện tại |
| `N8N_HOST`, `N8N_PROTOCOL`, `N8N_WEBHOOK_URL`, `N8N_SECURE_COOKIE` | `localhost`, `http`, `http://localhost:5678/`, `true` | | |
| `N8N_WORKFLOW_ENV_FILE` | `../../n8n/.env` | | Biến `STUDYCONNECT_*` cho workflow |
| `TZ` | `Asia/Ho_Chi_Minh` | | |
| `QDRANT_API_KEY` | trống | Có | Nên đặt khi `AI_BIND_IP` khác `127.0.0.1` |
| `EXTRACTOR_INSTALL_LIBREOFFICE`, `EXTRACTOR_MAX_MB`, `EXTRACTOR_OCR_LANGUAGES` | `true`, `25`, `vie+eng` | | |
| `EXTRACTOR_API_KEY` | trống | Có | Header `X-Extractor-Key` |

### 3.5 Container n8n: `n8n/.env` (mẫu `n8n/.env.example`)

Không chứa bí mật. Gồm `N8N_BLOCK_ENV_ACCESS_IN_NODE=false`, `EXECUTIONS_TIMEOUT_MAX=3600`,
`STUDYCONNECT_SERVER_INTERNAL_URL` (IP Tailscale của VPS, cổng 8081), `STUDYCONNECT_OLLAMA_URL`, `STUDYCONNECT_QDRANT_URL`,
`STUDYCONNECT_EXTRACTOR_URL` (mặc định qua `host.docker.internal`), collection, model embedding và model trả lời,
`STUDYCONNECT_NUM_CTX` (8192), `STUDYCONNECT_OLLAMA_THINK` (`false`). Bảng đầy đủ: [N8N_WORKFLOWS.md](N8N_WORKFLOWS.md)
mục "Biến môi trường".

## 4. Build

Cần JDK 17 và Maven 3.9 trở lên.

| Mục đích | Lệnh | Kết quả |
|---|---|---|
| Build và test toàn bộ | `mvn -B -ntp clean package` | `common/target`, `client/target`, `server/target` |
| Build khi Server/Client đang chạy từ IDE | Thêm `-Pisolated-build` | Ghi vào `.verification-build/<module>/`, không đè `target/classes` |
| Như CI (Common + Server, có test GUI bằng Xvfb) | `xvfb-run -a mvn -B -ntp -pl common,server -am -Pdeploy-dist verify -Dstudyconnect.test.gui=true` | `server-1.0-SNAPSHOT.jar` và `lib/*.jar` |
| Gói release thủ công (bootstrap) | `mvn -B -ntp '-Pisolated-build,deploy-dist' -pl 'common,server' -am verify` rồi `python deploy/bundle.py --target .verification-build/server --output <tệp>.tar.gz --revision <tên>` | `.tar.gz` gồm `server.jar`, `lib/`, `deploy/runtime.py`, `RELEASE` |
| Client | `mvn -B -ntp -Pisolated-build -pl client -am package` | `.verification-build/client/client-1.0-SNAPSHOT-jar-with-dependencies.jar` |
| Workflow n8n | `node n8n/tools/validate-workflows.mjs` và test ở [N8N_WORKFLOWS.md](N8N_WORKFLOWS.md) | Báo `ok` cho từng tệp |
| Extractor | Compose tự build `studyconnect-extractor:local`, hoặc `docker build` ([OCR_GUIDE.md](OCR_GUIDE.md)) | Image có Tesseract, LibreOffice |

Profile Maven:

- `deploy-dist` (`server/pom.xml`): ở pha `package`, chép thư viện runtime (gồm Common) vào `server/target/lib`.
- `isolated-build` (`pom.xml` gốc): đặt thư mục build thành `.verification-build/<artifactId>`.

`deploy/bundle.py` loại `database.properties` khỏi `server.jar`, để cấu hình DB của runner không bao giờ thay cấu hình VPS.

## 5. Chạy Server

### Máy phát triển (GUI)

```powershell
mvn -B -ntp -Pdeploy-dist -pl common,server -am package
java -cp "server/target/server-1.0-SNAPSHOT.jar;server/target/lib/*" com.studyconnect.server.ServerApplication
```

- Trên Linux dùng `:` thay `;` trong classpath. Thư mục `server-data/` được tạo ở thư mục làm việc hiện tại.
- GUI mở ở trạng thái dừng. Thêm `--auto-start` để khởi động dịch vụ ngay, giống bấm **Khởi động**.
- `database.properties` trong JAR khi build từ repo trỏ tới DB thật cổng 3308. Muốn dùng DB khác, đổi `db.url` ở
  **Cài đặt Server** trước khi bấm Khởi động. Không chạy test ghi dữ liệu vào DB thật ([TESTING_GUIDE.md](TESTING_GUIDE.md)).

### VPS (systemd)

`deploy/studyconnect-admin.service` là user unit: `WorkingDirectory=/opt/studyconnect`,
`EnvironmentFile=-/opt/studyconnect/shared/server.env`, `Restart=on-failure`, `UMask=0077`. Service chỉ khởi động khi đã có
phiên XFCE (autostart gọi `runtime.py session`), không gắn vào `default.target`. `runtime.py run` chạy:

```
/usr/bin/java -Xms128m -Xmx768m -Dfile.encoding=UTF-8 \
  -cp /opt/studyconnect/shared:/opt/studyconnect/current/server.jar:/opt/studyconnect/current/lib/* \
  com.studyconnect.server.ServerApplication --auto-start
```

| `runtime.py <lệnh>` | Việc làm |
|---|---|
| `session` | Ghi lại phiên XFCE đang đăng nhập rồi start service. Chạy trong XFCE Terminal |
| `run` | Chạy Server (service gọi) |
| `preflight` | Kiểm release `current`, `shared/database.properties`, phiên đồ họa và health. Không dừng gì |
| `health` | Kiểm PID đúng release, listener TCP/UDP, `PING`/`PONG`, kết nối JDBC |
| `unpack`, `deploy` | Dùng bởi CI (`deploy/ci-deploy.sh`) |

Bootstrap lần đầu, lệnh xem trạng thái/journal và đổi release thủ công: [CICD_SETUP.md](CICD_SETUP.md) §4–§6.
Sau khi reboot VPS phải đăng nhập lại XFCE/XRDP; không Sign out XFCE khi cần Server hoạt động.

## 6. Chạy Client

```powershell
.\run-client.ps1 -ServerHost <địa chỉ Server> -TcpPort 2006 -FilePort 2007
.\run-client.ps1 -SkipBuild -ServerHost <địa chỉ Server>      # mở thêm Client từ bản đã build
java -jar client-1.0-SNAPSHOT-jar-with-dependencies.jar <địa chỉ Server> 2006 2007
```

`run-client.ps1` build bằng `-Pisolated-build`, chép JAR sang `.runtime/client/<SHA-256>/client.jar`, kiểm lại SHA-256 rồi
mới chạy, nên một lần build lại không ảnh hưởng Client đang mở. Bật TLS cho Client (khi Server đã `optional`/`required`):

```powershell
$env:STUDYCONNECT_TLS = 'on'
$env:STUDYCONNECT_TLS_PIN = '<dấu vân tay SHA-256 ở Trung tâm bảo mật>'
.\run-client.ps1 -SkipBuild -ServerHost <địa chỉ Server>
# hoặc: java -Dstudyconnect.tls=on -Dstudyconnect.tls.pin=<…> -jar client-…jar <địa chỉ Server> 2006 2007
```

## 7. Thứ tự triển khai đợt nâng cấp (GĐ1–GĐ8)

Trạng thái hiện tại: mỗi giai đoạn GĐ1–GĐ8 là một commit cục bộ trên nhánh riêng, **chưa push**. VPS đang chạy bản G1–G4,
database đã có V6–V9 ([VPS_UPDATE_2026-12-14.md](VPS_UPDATE_2026-12-14.md)). V10–V15 chưa áp dụng; GĐ7 và GĐ8 không có
migration.

| Bước | Việc | Ai làm |
|---|---|---|
| 0 | Kiểm MySQL 3308 và xử lý nếu đang mở ra Internet | [Chủ dự án] |
| 1 | Sao lưu database và tệp | [Chủ dự án] |
| 2 | Áp dụng V10 → V15 | [Chủ dự án] |
| 3 | Deploy Server mới | [Chủ dự án] quyết định push; CI deploy |
| 4 | Phát hành Client v4 | [Chủ dự án] |
| 5 | Import workflow n8n 01–08 v3 | [Chủ dự án] |
| 6 | Cấu hình máy AI và `NEXORA_*` trên VPS, build extractor | [Chủ dự án] |
| 7 | Kiểm tra | [Chủ dự án] |

**Bước 0.** Theo [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 1. Nếu cổng 3308 mở ra Internet, xử lý trước mọi bước khác.

**Bước 1.** Server đang chạy trên VPS chưa có trang Sao lưu & khôi phục (có từ GĐ7), nên lần này sao lưu thủ công:

1. Dump database bằng `mysqldump --single-transaction --routines --triggers` và ghi SHA-256, đúng lệnh ở
   [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md) mục V10, bước "Áp dụng" 1.
2. Chép `/opt/studyconnect/server-data/uploads/` (posts, avatars, library, ai), `server-data/config/server.properties`,
   `shared/server.env`, `shared/database.properties` sang nơi lưu trữ có kiểm soát truy cập.
3. Kiểm kích thước, SHA-256 của bản dump trước khi sang bước 2.

**Bước 2.** Áp dụng lần lượt V10, V11, V12, V13, V14, V15 theo [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md): mỗi bản
chạy thử trên database nháp trước, sau đó kiểm `SELECT version FROM schema_migrations`. Server cũ vẫn chạy được trên schema
mới, nên có thể làm bước này trước bước 3.

**Bước 3.** Chuẩn bị rồi deploy:

1. Trong `server.env`: có `STUDYCONNECT_AI_INTERNAL_SECRET` (thiếu thì HTTP nội bộ AI không chạy). Nếu đổi giá trị, sửa
   credential n8n cùng lúc theo [SECURITY_GUIDE.md](SECURITY_GUIDE.md) mục 7.3. Giữ `STUDYCONNECT_DB_PASSWORD` đúng. Nếu đặt
   `ai.http.bind.host` là IP Tailscale, Tailscale phải chạy trước khi Server khởi động.
2. Đưa thay đổi vào `main` và push. Mỗi nhánh `feature/phase…` tách từ commit của giai đoạn trước
   ([IMPLEMENTATION_PROGRESS.md](../IMPLEMENTATION_PROGRESS.md)), nên nhánh GĐ8 đã chứa GĐ1–GĐ7. Push `main` có thay đổi
   `server/**`, `common/**`, `pom.xml` hoặc `deploy/**` sẽ chạy build, test và **tự deploy** lên VPS
   ([CICD_SETUP.md](CICD_SETUP.md)). Nên bật bảo vệ nhánh trước.
3. Sau deploy: Nhật ký hệ thống phải có `Database ở migration V15.`; thiết lập SUPER_ADMIN đầu tiên
   ([RBAC_GUIDE.md](RBAC_GUIDE.md)); trang Sao lưu & khôi phục → **Sao lưu ngay** rồi **Khôi phục thử**
   ([BACKUP_RESTORE.md](BACKUP_RESTORE.md)).

**Bước 4.** Build Client (mục 4) và phát hành JAR cho người dùng. Client mới dùng giao thức v4 (mã hóa media). Client cũ vẫn
đăng nhập được Server mới ở chế độ tương thích ([RBAC_GUIDE.md](RBAC_GUIDE.md) mục "Chế độ tương thích"), nhưng không có
chức năng mới và cuộc gọi không được mã hóa. Chỉ phát kèm `STUDYCONNECT_TLS`/`STUDYCONNECT_TLS_PIN` khi Server đã bật TLS.

**Bước 5.** Import workflow theo mục 8. Sao lưu workflow đang có trước; không ghi đè, tắt hay xóa workflow đang chạy; gán
credential thủ công.

**Bước 6.** Máy AI và VPS:

1. Máy AI: tạo `n8n/.env` từ mẫu (`STUDYCONNECT_SERVER_INTERNAL_URL` = IP Tailscale của VPS, cổng 8081), khởi động lại
   container n8n. Nếu chuyển sang `deploy/ai-stack`, sao lưu workflow và snapshot Qdrant trước, làm theo
   [deploy/ai-stack/README.md](../deploy/ai-stack/README.md).
2. Build/chạy extractor mới (Tesseract `vie`/`eng`/`jpn`, LibreOffice): [OCR_GUIDE.md](OCR_GUIDE.md) mục "Cài đặt trên máy AI".
3. VPS: đặt các `NEXORA_*_URL` = `http://<IP Tailscale máy AI>:5678/webhook/<path>` cho workflow đã kích hoạt,
   `NEXORA_CHAT_MODEL` = tên model có trong `ollama list`, các URL kiểm tra sức khỏe nếu dùng. Đặt `ai.http.bind.host` = IP
   Tailscale của VPS. Khởi động lại service.

**Bước 7.** Kiểm tra:

- `python3 /opt/studyconnect/current/deploy/runtime.py health` báo `Health OK`.
- GUI Server → **Quản lý Nexora AI**: các bảng ở [N8N_WORKFLOWS.md](N8N_WORKFLOWS.md) mục "Quy trình import" bước 9; rồi
  **Nạp tài liệu chưa có chỉ mục**.
- Trung tâm bảo mật → Tổng quan: không có cảnh báo HIGH/CRITICAL. Cảnh báo MEDIUM "TLS đang tắt" còn cho tới khi bật TLS.
- Client: đăng nhập, đăng bài có tệp, tải tài liệu thư viện, hỏi Nexora, gọi 1–1 và gọi nhóm giữa hai máy thật
  ([TESTING_GUIDE.md](TESTING_GUIDE.md) mục 7).

Sau khi ổn định: bật TLS theo [SECURITY_GUIDE.md](SECURITY_GUIDE.md) mục 4.2 và đi hết checklist mục 8 của tài liệu đó.

## 8. Import workflow n8n

Quy trình đầy đủ: [N8N_WORKFLOWS.md](N8N_WORKFLOWS.md) mục "Quy trình import". Tóm tắt:

1. `node n8n/tools/validate-workflows.mjs` phải báo `ok`.
2. Sao lưu: **Download** từng workflow đang kích hoạt, hoặc `n8n export:workflow --all` trong container. Bản export có thể
   chứa secret: không commit, không chia sẻ.
3. **Workflows → Import from File** các tệp `n8n/workflows/studyconnect-v3-*.json`. Workflow mới ở trạng thái không kích
   hoạt. Không import `legacy/`, không import một tệp hai lần.
4. Gán credential bằng tay: Header Auth cho node `Webhook`; `StudyConnect Internal Secret` cho các node gọi về Server; `api-key`
   cho node Qdrant nếu bật khóa; `X-Extractor-Key` nếu extractor có khóa.
5. Kích hoạt, đặt URL tương ứng trên Server, khởi động lại Server.

## 9. Sao lưu và khôi phục

Từ GĐ7, Server tự sao lưu lúc `02:00` mỗi ngày (database, tệp, cấu hình đã che bí mật, tùy chọn snapshot Qdrant và workflow
n8n), giữ 30 ngày, khôi phục thử vào database riêng nếu đã cấu hình. Khôi phục thật chỉ làm trên GUI, cần dừng TCP Server,
gõ tên bản sao lưu và nhập lại mật khẩu; Server tự sao lưu trước và rollback khi lỗi. Toàn bộ quy trình, công cụ dòng lệnh
`BackupTool` và cấu hình: [BACKUP_RESTORE.md](BACKUP_RESTORE.md). `server.env` không nằm trong bản sao lưu, phải lưu riêng.

## 10. Rollback

| Thành phần | Cách làm | Ai làm |
|---|---|---|
| Code Server | CI tự trả symlink `current` về release trước khi health check lỗi (workflow vẫn báo failed). Đổi release thủ công: [CICD_SETUP.md](CICD_SETUP.md) §6. Release cũ được giữ trong `/opt/studyconnect/releases` | CI / [Chủ dự án] |
| Database | Thường không cần khi rollback code: V10–V15 chỉ thêm bảng, cột, chỉ mục, trigger và dữ liệu vào bảng mới, không sửa hay xóa dữ liệu cũ; Server bản cũ vẫn chạy trên schema mới ([DATABASE_MIGRATION.md](DATABASE_MIGRATION.md)). Hoàn tác từng migration hoặc nạp lại bản dump làm mất dữ liệu ghi sau thời điểm đó: chỉ làm khi chủ dự án quyết định, sau khi sao lưu lại | [Chủ dự án] |
| Dữ liệu từ bản sao lưu GĐ7 | **Khôi phục thật** ở trang Sao lưu & khôi phục ([BACKUP_RESTORE.md](BACKUP_RESTORE.md)) | [Chủ dự án] |
| Workflow n8n | v3 dùng path riêng, workflow cũ và bản `legacy/` giữ nguyên. Xóa biến `NEXORA_*_URL` tương ứng rồi khởi động lại Server: chat quay về v2, các tính năng khác tự tắt. Nếu cần, tắt (không xóa) workflow v3 | [Chủ dự án] |
| Compose máy AI | `docker compose stop`, rồi `docker start` container cũ; dữ liệu vẫn trong volume. Không `down -v` | [Chủ dự án] |
| TLS | Đặt `server.tls.mode=optional` (hoặc `off`), Dừng rồi Khởi động Server | [Chủ dự án] |
| Client | Client cũ vẫn kết nối Server mới, trừ khi Server đặt `server.tls.mode=required` | Người dùng |

Mỗi lần deploy làm ngắt cuộc gọi đang diễn ra; Client có thể cần kết nối lại.

## 11. Xử lý lỗi thường gặp

Thông báo trong bảng là chuỗi thật trong mã; `…` là phần thay đổi theo ngữ cảnh. Nhật ký hệ thống xem ở GUI Server, trên
VPS xem thêm `journalctl --user -u studyconnect-admin.service`.

### Server và database

| Triệu chứng / thông báo | Nguyên nhân | Cách xử lý |
|---|---|---|
| `Không thể khởi động server tại cổng 2006: …` hoặc `[ERROR] Không thể chạy File Server tại cổng 2007: …` (kèm lỗi "Address already in use") | Một Server khác (bản trong IDE, Admin cũ chạy tay) đang giữ cổng | `ss -ltnp \| grep 2006` (Linux) hoặc `netstat -ano \| findstr :2006` (Windows); dừng bản kia bằng nút **Dừng**. Trên VPS không `pkill java` |
| `Cấu hình không hợp lệ: … Hãy sửa trong menu "Cài đặt Server".` | Giá trị sai khoảng, ví dụ `server.tls.mode chỉ nhận off, optional hoặc required`, `Cổng TCP và File Server phải khác nhau` | Sửa ở Cài đặt Server hoặc trong tệp, bấm **Tải lại từ file** |
| `Kết nối MySQL thất bại: …`, `Không đọc được phiên bản schema: …`, Cài đặt Server báo `Kết nối database thất bại: …` | Container MySQL dừng; sai `db.url`/`db.username`; thiếu `STUDYCONNECT_DB_PASSWORD` sau khi đổi mật khẩu | `docker ps`; nút **Kiểm tra kết nối database**; dòng mật khẩu phải hiện "Đang dùng biến môi trường STUDYCONNECT_DB_PASSWORD" |
| `Database đang ở migration V…, mã hiện tại cần V15. Chưa bật: …` hoặc `Database chưa áp dụng migration V10 …` | Chưa chạy đủ migration | Server vẫn chạy ở chế độ tương thích. Áp dụng phần còn thiếu theo [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md) |
| `Hệ thống đang bảo trì: …` | Đang bật chế độ bảo trì (tự bật khi khôi phục) | Tắt ở trang Sao lưu & khôi phục sau khi kiểm dữ liệu |

### Mạng, TLS, phiên bản giao thức

| Triệu chứng / thông báo | Nguyên nhân | Cách xử lý |
|---|---|---|
| Client: `Không thể kết nối đến Server <host>:<cổng> …` | Server dừng, sai host/cổng, firewall chặn | Kiểm tham số Client, `ss -ltnp`, `sudo ufw status`, firewall của nhà cung cấp |
| Client: `Không thiết lập được kết nối an toàn (TLS) tới <host>:<cổng>: …` | Client bật TLS nhưng Server đang `off`; hoặc không ghim và tên máy không khớp SAN của chứng chỉ | Đặt Server `optional`; dùng ghim `STUDYCONNECT_TLS_PIN`, hoặc tạo chứng chỉ có SAN đúng |
| Client: `… Chứng chỉ Server không khớp dấu vân tay đã cấu hình (STUDYCONNECT_TLS_PIN). Không kết nối để tránh bị nghe lén.` | Đã đổi chứng chỉ, hoặc ghim sai | Lấy dấu vân tay mới ở Trung tâm bảo mật. Nếu chứng chỉ không đổi thì coi là dấu hiệu bị chặn giữa đường, không tắt ghim |
| Client: `Dấu vân tay TLS phải là SHA-256 (64 ký tự hex)` | Sai định dạng ghim | 64 ký tự hex, cho phép dấu `:` |
| Client: `Cấu hình TLS của Client không hợp lệ: …` | Truststore sai đường dẫn hoặc mật khẩu | Sửa `STUDYCONNECT_TLS_TRUSTSTORE(_PASSWORD)` |
| Server: `Lỗi giao tiếp với client …: Server chỉ nhận kết nối TLS; hãy cập nhật cấu hình Client` | Server `required`, Client chưa bật TLS | Phát cấu hình TLS cho Client, hoặc tạm về `optional` |
| `Không thể khởi động Server: Không bật được TLS: chưa cấu hình server.tls.keystore` (hoặc `chưa đặt biến môi trường STUDYCONNECT_TLS_KEYSTORE_PASSWORD`, `không đọc được keystore …`) | `required` mà keystore lỗi. Với `optional`, Server chạy dạng rõ và Trung tâm bảo mật báo "Không bật được TLS" | Sửa đường dẫn, quyền đọc, mật khẩu keystore; khởi động lại service |
| `Cuộc gọi nhóm này mã hóa âm thanh và hình ảnh. Hãy cập nhật StudyConnect lên bản mới để tham gia.` | Client cũ hơn giao thức v4 | Cài Client mới |
| `Phiên bản giao thức không hợp lệ` | `CLIENT_HELLO` báo phiên bản nhỏ hơn 1, không phải Client StudyConnect hợp lệ | Dùng Client chính thức |
| Client mới không thấy Nexora, Học tập, kiểm duyệt | Server cũ thương lượng phiên bản thấp hơn, hoặc database thiếu migration của tính năng | Deploy Server mới, áp dụng V10–V15 |
| `Từ chối kết nối: IP … đã mở … kết nối (giới hạn …)` hoặc `… mở quá … kết nối mới trong một phút` | Vượt giới hạn theo IP, thường do nhiều máy sau một NAT | Tăng `server.tcp.max.connections.per.ip` / `…per.minute.per.ip` ([SECURITY_GUIDE.md](SECURITY_GUIDE.md) mục 4.4) |
| `Từ chối kết nối: đã đạt giới hạn Client hoặc Server đang dừng.` | Đủ `server.tcp.max.clients` (128) | Tăng giá trị, khởi động lại Server |
| `Đăng nhập sai quá nhiều lần. Vui lòng thử lại sau N phút.` | Bộ chống dò mật khẩu | Chờ, hoặc gỡ chặn ở Trung tâm bảo mật (`SECURITY_MANAGE`) |

### Nexora AI

| Triệu chứng / thông báo | Nguyên nhân | Cách xử lý |
|---|---|---|
| `Không thể khởi động AI HTTP Server: Chưa cấu hình STUDYCONNECT_AI_INTERNAL_SECRET` | Thiếu secret trong `server.env` | Đặt secret, khởi động lại service |
| `Không thể khởi động AI HTTP Server: …` (lỗi bind) | `ai.http.bind.host` là IP Tailscale nhưng Tailscale chưa chạy hoặc IP sai; cổng 8081 bị chiếm | Khởi động Tailscale trước Server, đối chiếu IP Tailscale của VPS với `ai.http.bind.host`, `ss -ltnp \| grep 8081` |
| Lỗi AI trên GUI: `Không tìm thấy webhook (HTTP 404) — workflow chưa được kích hoạt?` | Workflow chưa kích hoạt, hoặc path trong `NEXORA_*_URL` sai | Kích hoạt workflow; so path với [N8N_WORKFLOWS.md](N8N_WORKFLOWS.md) |
| `Không kết nối được workflow`; người dùng thấy `Không kết nối được Nexora AI. Vui lòng thử lại sau ít phút.` | Máy AI tắt, Tailscale mất, n8n dừng, hoặc n8n chỉ bind `127.0.0.1` trong khi VPS gọi qua Tailscale; bộ ngắt mạch đang mở | Kiểm máy AI, `AI_BIND_IP`, Tailscale ACL; chờ `ai.circuit.open.seconds` (30) |
| `Workflow từ chối xác thực của Server (HTTP 401/403)` | Header Auth của node Webhook khác `NEXORA_RAG_AUTH_HEADER` / giá trị Server gửi | Đồng bộ credential ([SECURITY_GUIDE.md](SECURITY_GUIDE.md) mục 6.2) |
| Workflow trong n8n lỗi `403` khi gọi `/internal/ai/…` | Credential `StudyConnect Internal Secret` khác `STUDYCONNECT_AI_INTERNAL_SECRET` | Đổi cả hai cùng giá trị |
| Workflow trong n8n nhận `503` từ Server | Server đang bảo trì | Chờ tắt bảo trì; n8n thử lại sau |
| `Quá thời gian chờ workflow` | Model chậm, tài liệu lớn | Tăng timeout tương ứng (`ai.rag.timeout.seconds`, `ai.summary.timeout.seconds`…) và Timeout Workflow trong n8n |
| `Nexora AI chưa được cấu hình trên Server.` | URL workflow trống | Đặt `NEXORA_*_URL`, khởi động lại service |
| Trang Dịch vụ: `Không tìm thấy model <tên>` | `NEXORA_CHAT_MODEL` không có trong `ollama list` | Đặt đúng tên model đã cài; workflow và Server không tự tải model |
| Trang Dịch vụ báo Ollama/Qdrant/extractor "Không kết nối được" trong khi chat vẫn chạy | Dịch vụ chỉ nghe `127.0.0.1` trên máy AI, VPS không dò được | Bình thường nếu cố ý; muốn dò thì bind IP Tailscale và mở ACL, hoặc để trống URL kiểm tra |
| Container Ollama không khởi động được, cổng 11434 đã bị chiếm | Ollama Windows đang giữ 11434 | Không chạy container Ollama; dùng Ollama Windows |

Sự cố riêng của workflow và OCR: [N8N_WORKFLOWS.md](N8N_WORKFLOWS.md) mục "Xử lý sự cố", [OCR_GUIDE.md](OCR_GUIDE.md) mục
"Xử lý sự cố".

### Deploy (`deploy/runtime.py`, in dạng `ERROR: …`)

| Thông báo | Nguyên nhân | Cách xử lý |
|---|---|---|
| `No rollback release: finish the one-time bootstrap` | Chưa có symlink `current` | Bootstrap theo [CICD_SETUP.md](CICD_SETUP.md) §3–§4 |
| `External database.properties is missing; refusing deployment` | Thiếu `shared/database.properties` | Tạo từ bản VPS đang dùng (CICD_SETUP §4), quyền `600` |
| `No saved local X11 session for this user`, `Saved XFCE session is no longer alive; existing Server will not be stopped` | Chưa có hoặc đã mất phiên XFCE | Đăng nhập XRDP, chạy `runtime.py session` trong XFCE Terminal, rồi chạy lại workflow |
| `Admin does not own all required TCP/UDP listeners` | Đã đổi cổng khác 2006/2007/50000/50001; hoặc bản trước có 8081 mà bản mới không mở được HTTP nội bộ (thiếu secret, Tailscale chưa chạy) | Trả cổng về mặc định; xem Nhật ký hệ thống dòng "Không thể khởi động AI HTTP Server" |
| `TCP application PING failed`, `Incomplete TCP health response`, `… over plain TCP and TLS` | Server chưa nghe ở `127.0.0.1:2006` (`server.bind.host` không gồm `127.0.0.1`), hoặc lỗi bắt tay TLS (keystore hỏng). Health check tự thử lại qua TLS khi `server.tls.mode=required` | Đặt bind `0.0.0.0`; xem log Server và mục TLS ở SECURITY_GUIDE |
| `Health check timed out: inspect journalctl --user -u studyconnect-admin.service` | Server không lên trong 60 giây | Xem journal; CI đã tự rollback |
| `Deployment AND rollback failed; inspect the local service journal` | Cả bản mới và bản cũ đều không healthy | Đổi release thủ công theo [CICD_SETUP.md](CICD_SETUP.md) §6 |

## 12. Chưa kiểm chứng

- Thứ tự ở mục 7 chưa chạy trên VPS và máy AI thật. Workflow GitHub Actions và service systemd chưa chạy với bản GĐ1–GĐ8.
- Lệnh chạy Server bằng `java -cp` ở mục 5 suy ra từ profile `deploy-dist` và classpath của `runtime.py`, chưa thử trên máy
  phát triển khi viết tài liệu.
- Health check khi `server.tls.mode=required` đã kiểm bằng test đơn vị và socket TLS thử trên máy phát triển, chưa thử
  trên VPS.
