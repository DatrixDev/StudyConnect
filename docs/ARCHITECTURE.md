# Kiến trúc StudyConnect

Mô tả kiến trúc theo mã nguồn hiện tại: giao thức TCP v4, database V15, sau đợt nâng cấp GĐ1–GĐ8. Mọi tên lớp, khóa cấu hình và cổng dưới đây lấy từ mã và tệp cấu hình trong repo. Hướng dẫn chi tiết từng chức năng nằm ở các tài liệu được liên kết, không chép lại ở đây.

## Mục lục

1. [Kiến trúc tổng thể](#1-kiến-trúc-tổng-thể)
2. [Luồng dữ liệu](#2-luồng-dữ-liệu)
3. [Cấu trúc package](#3-cấu-trúc-package)
4. [Database](#4-database)
5. [API: ActionType, sự kiện, File Server, HTTP](#5-api-actiontype-sự-kiện-file-server-http)
6. [Permission](#6-permission)
7. [Cổng và dịch vụ](#7-cổng-và-dịch-vụ)
8. [Giao thức và tương thích](#8-giao-thức-và-tương-thích)
9. [Điểm chưa xác minh](#9-điểm-chưa-xác-minh)

## 1. Kiến trúc tổng thể

### 1.1 Thành phần

| Thành phần | Chạy ở | Công nghệ | Vai trò |
|---|---|---|---|
| Client | Máy người dùng | Java 17, Swing, FlatLaf 3.7 | Giao diện người dùng. Nói chuyện với Server qua TCP, File Server và UDP. Không gọi thẳng máy AI. |
| GUI Server | VPS (Ubuntu 24.04, phiên XFCE; systemd `studyconnect-admin.service` chạy `deploy/runtime.py`) | Java 17, Swing, FlatLaf | Một tiến trình Java: giao diện quản trị và mọi dịch vụ bên dưới. Trang quản trị gọi thẳng service/DAO, không đi qua TCP. |
| TCP Server | VPS, trong tiến trình Server | `ServerSocket`, một luồng mỗi kết nối | Nhận request, kiểm quyền, điều phối (`RequestRouter`), đẩy sự kiện. |
| File Server | VPS, trong tiến trình Server | `ServerSocket` riêng | Tải lên/tải về tệp: ảnh đại diện, tệp bài viết, tài liệu thư viện, tệp gửi Nexora. |
| UDP relay | VPS, trong tiến trình Server | `DatagramSocket` | Chuyển tiếp media thoại và video (1–1 và nhóm). Không giải mã. |
| AI HTTP nội bộ | VPS, trong tiến trình Server | `com.sun.net.httpserver` | n8n gọi về để xác thực grant, lọc nguồn theo quyền, tải nội dung tệp. |
| Bộ lập lịch sao lưu | VPS, trong tiến trình Server | `BackupScheduler` | Sao lưu MySQL, `server-data`, tùy chọn snapshot Qdrant và export n8n. Xem [BACKUP_RESTORE.md](BACKUP_RESTORE.md). |
| MySQL 8.4 | VPS (Docker), cổng host 3308 | JDBC `mysql-connector-j` 8.4.0 | Dữ liệu chính. Server không tự chạy migration. |
| n8n 2.45.7 | Máy AI (Windows + Docker Desktop) | Docker | 8 workflow v3 của Nexora (và workflow v2 cũ). |
| Ollama | Máy AI, chạy thẳng trên Windows | — | Model trả lời họ Qwen (ghi trong `NEXORA_CHAT_MODEL` / `STUDYCONNECT_CHAT_MODEL`), embedding `bge-m3:latest`. Không có container. |
| Qdrant | Máy AI | Docker | Vector của tài liệu thư viện. |
| ai-document-extractor | Máy AI | Docker, Python 3.12, FastAPI | Trích văn bản, OCR (Tesseract), chuyển DOC/XLS/PPT bằng LibreOffice. Xem [ai-document-extractor/README.md](../ai-document-extractor/README.md). |

VPS và máy AI nối với nhau qua Tailscale. Theo [n8n/README.md](../n8n/README.md), ACL chỉ cho máy AI gọi VPS:8081 và VPS gọi máy AI:5678.

### 1.2 Sơ đồ triển khai

```mermaid
flowchart LR
    subgraph U["Máy người dùng"]
        C["Client Swing"]
    end
    subgraph V["VPS — một tiến trình Java Server"]
        TCP["TCP Server 2006"]
        FS["File Server 2007"]
        UDP["UDP relay 50000 thoại / 50001 video"]
        HTTP["AI HTTP nội bộ 8081"]
        GW["AiGateway + AiHealthMonitor<br/>(HTTP client)"]
        BK["BackupScheduler"]
        DISK[("server-data/<br/>config, uploads, logs, backups")]
    end
    DB[("MySQL 8.4<br/>Docker, host 3308")]
    subgraph A["Máy AI — Windows + Docker Desktop"]
        N8N["n8n 5678"]
        OL["Ollama 11434<br/>(Windows)"]
        QD[("Qdrant 6333")]
        EX["extractor 8001→8000"]
    end
    C -->|"TCP, khung nhị phân + JSON, TLS tùy chọn"| TCP
    C -->|"truyền tệp, TLS tùy chọn"| FS
    C -->|"UDP media hai chiều, AES-GCM với Client v4"| UDP
    TCP -->|"JDBC"| DB
    FS -->|"JDBC"| DB
    HTTP -->|"JDBC"| DB
    FS --> DISK
    HTTP --> DISK
    GW -->|"webhook qua Tailscale"| N8N
    GW -.->|"dò sức khỏe nếu cấu hình"| OL
    GW -.-> QD
    GW -.-> EX
    BK -.->|"snapshot / export nếu cấu hình"| QD
    BK -.-> N8N
    N8N -->|"grant, lọc quyền, tải tệp, qua Tailscale"| HTTP
    N8N --> OL
    N8N --> QD
    N8N --> EX
```

### 1.3 Nguyên tắc chung

- Server quyết định mọi quyền. Client chỉ dùng quyền để ẩn hoặc hiện nút. Xem [RBAC_GUIDE.md](RBAC_GUIDE.md).
- Client không bao giờ gọi n8n, Ollama, Qdrant hay extractor. Session token đăng nhập không rời Server; n8n chỉ nhận grant ngắn hạn `aig_…` (`AiRequestGrants`).
- Khởi động (`ServerController.startServices`): đọc `SchemaStatus`, tạo `ServerTls`, tạo `TCPServer` (kèm hai relay UDP, `RequestRouter` và các service), `FileTransferServer`, rồi `InternalAiHttpServer`. AI HTTP chỉ chạy khi có `STUDYCONNECT_AI_INTERNAL_SECRET`; lỗi ở bước này chỉ tắt AI, không chặn TCP/File.
- Cấu hình: `ServerConfig` lấy giá trị mặc định trong mã, `db.*` từ `database.properties` trên classpath, rồi ghi đè bằng `server-data/config/server.properties`. Một số khóa còn được ghi đè bằng biến môi trường (`STUDYCONNECT_DB_PASSWORD`, `NEXORA_*_URL`, `STUDYCONNECT_TLS_KEYSTORE`…). Secret chỉ đặt ở biến môi trường. Danh sách biến: `deploy/vps/server.env.example` và [DEPLOYMENT_GUIDE.md](DEPLOYMENT_GUIDE.md).
- Database thiếu migration: Server vẫn chạy, chức năng của migration còn thiếu chạy ở chế độ tương thích. Xem [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md).

## 2. Luồng dữ liệu

### 2.1 Đăng nhập và phiên

```mermaid
sequenceDiagram
    autonumber
    participant C as Client (TCPClient)
    participant H as ClientHandler
    participant R as RequestRouter
    participant A as AuthService
    participant SM as SessionManager
    participant P as PermissionService
    participant DB as MySQL
    C->>H: Kết nối TCP 2006
    Note over H: ConnectionGuard giới hạn theo IP. ServerTls đọc byte đầu, 0x16 là TLS.
    C->>R: CLIENT_HELLO {protocolVersion: 4}
    R-->>C: SUCCESS ProtocolHelloDTO (phiên bản đã thống nhất, cờ tính năng, giới hạn)
    C->>R: LOGIN {username hoặc email, password}
    R->>A: login(requestId, LoginDTO, IP)
    A->>A: LoginRateLimiter.checkLogin(IP, tài khoản)
    A->>DB: tìm users theo tên hoặc email
    A->>A: PasswordUtils.verify (PBKDF2, chạy cả khi tài khoản không tồn tại)
    A->>DB: security_events LOGIN_FAILED hoặc LOGIN_SUCCEEDED
    A->>SM: createSession(userId) trả token UUID
    R->>R: ClientConnectionManager.authenticate(kết nối, userId, token)
    R->>P: getAccess(userId)
    R-->>C: SUCCESS AuthResponseDTO {token, user, access}
    loop mỗi 20 giây (ConnectionMonitor)
        C->>R: PING kèm token
        R-->>C: PONG
    end
    Note over C,R: Mất kết nối thì thử lại sau 1, 2, 4, 8, 15, 30 giây, gửi lại CLIENT_HELLO rồi RESUME_SESSION(token)
```

- Phiên nằm trong bộ nhớ Server (`SessionManager`), hết hạn sau `server.session.timeout.minutes` tính từ lúc tạo. Khởi động lại Server thì mọi phiên mất.
- Mỗi request cần đăng nhập đều gọi `AuthService.requireActiveUser`: tài khoản bị khóa thì mọi phiên của người đó bị xóa.
- Đổi mật khẩu thu hồi các phiên khác (`SESSION_REVOKED`). Giới hạn đăng nhập sai: [RBAC_GUIDE.md](RBAC_GUIDE.md).

### 2.2 Request thông thường

```mermaid
flowchart TD
    A["Client: TCPClient gửi khung Request"] --> B["ClientHandler.readRequest<br/>ActionType.valueOf"]
    B -->|"tên action lạ"| E1["BAD_REQUEST"]
    B --> C["RequestRouter.route / dispatch"]
    C --> D{"ActionPermissions.ruleFor"}
    D -->|"chưa khai báo"| E1
    D --> M{"Chế độ bảo trì?"}
    M -->|"bật, action khác PING, CLIENT_HELLO, LOGOUT"| E2["SERVER_ERROR + thông báo bảo trì"]
    M --> L{"Rule cần đăng nhập?"}
    L -->|"PUBLIC"| HD
    L -->|"có"| V["verifyCaller: AuthService.requireActiveUser<br/>(SessionManager + trạng thái tài khoản)"]
    V -->|"thiếu hoặc hết hạn"| E3["UNAUTHORIZED"]
    V --> P{"Kind = PERMISSION?"}
    P -->|"AUTHENTICATED / CONTEXTUAL"| HD
    P -->|"có"| Q["PermissionService.allows<br/>(cache 30 giây, hạn chế từ V11)"]
    Q -->|"thiếu quyền"| E4["FORBIDDEN + security_events PERMISSION_DENIED"]
    Q --> HD["Handler trong RequestRouter"]
    HD --> SV["Service: quyền sở hữu, vai trò trong nhóm, nghiệp vụ"]
    SV --> DAO["DAO"]
    DAO --> DB[("MySQL qua JDBC")]
    SV --> EV["ClientConnectionManager: đẩy ServerEvent"]
    HD --> R["Response: ClientHandler.sendResponse<br/>RequestStatistics.record"]
```

- Bị từ chối vì đang bị **hạn chế** (V11) thì vẫn trả FORBIDDEN kèm lý do và thời gian còn lại, nhưng không ghi `security_events`.
- `CONTEXTUAL` (chỉ `REQUEST_CALL`): handler tự chọn `AUDIO_CALL` hoặc `VIDEO_CALL` theo loại cuộc gọi.
- `DatabaseConnection` mở kết nối JDBC bằng `DriverManager` cho mỗi lần dùng; không có pool.
- Request `AI_RAG_QUERY` trả về `DEFERRED`: Server gửi phản hồi sau, từ luồng nền, trên cùng kết nối.
- Cách ánh xạ ngoại lệ sang `StatusCode`: mục 8.3.

### 2.3 Tải tệp lên và tải về

Mỗi thao tác mở một kết nối mới tới File Server. Ví dụ tải tài liệu thư viện lên:

```mermaid
sequenceDiagram
    autonumber
    participant C as Client (FileTransferClient)
    participant F as File Server 2007
    participant D as DocumentTransferHandler
    participant S as DocumentService
    participant DB as MySQL
    participant R as RequestRouter
    C->>F: Kết nối mới (TLS tùy chọn, ConnectionGuard theo IP)
    C->>F: "UPLOAD_DOCUMENT", token, metadata JSON, tên tệp, MIME, độ dài, nội dung
    Note over F: Chế độ bảo trì bật thì từ chối mọi thao tác tệp
    F->>D: handle(operation)
    D->>D: requireActiveUser(token), require(DOCUMENT_UPLOAD)
    D->>S: prepareUpload: định dạng, dung lượng, quota (V12)
    D->>D: ghi tệp tạm, tính SHA-256, kiểm chữ ký nội dung thật
    D->>S: saveUpload: bỏ qua bản trùng SHA-256 của chính người tải
    S->>DB: INSERT documents
    D-->>C: true, thông điệp, DocumentDTO (JSON)
    D->>R: publishDocumentChange
    R-->>C: DOCUMENT_UPDATED (mọi người, hoặc thành viên nhóm học tập)
    R->>R: AiIndexingService.documentChanged (mục 2.6)
```

- Tệp bài viết: `UPLOAD_POST_ATTACHMENT` (cần `POST_CREATE`) lưu tệp và tạo bản ghi `post_attachments` tạm, trả `PostAttachmentDTO`. Sau đó Client gửi `CREATE_POST` qua TCP kèm `attachmentIds`.
- Server không tin phần mở rộng và MIME do Client gửi: nội dung được kiểm lại (`DocumentTransferHandler.verifyContent`).
- Danh sách thao tác của File Server: mục 5.3.

### 2.4 Cuộc gọi và media UDP

```mermaid
sequenceDiagram
    autonumber
    participant A as Client A (người gọi)
    participant R as RequestRouter + CallService
    participant B as Client B
    participant U as UDP relay 50000 và 50001
    A->>R: REQUEST_CALL {calleeId, type AUDIO hoặc VIDEO}
    R->>R: kiểm AUDIO_CALL hoặc VIDEO_CALL, ghi call_history
    R-->>B: CALL_UPDATED (đổ chuông, quá server.call.ring.timeout.seconds thì tự kết thúc)
    B->>R: ACCEPT_CALL {callId}
    R->>R: mediaKey = MediaCrypto.newKey() nếu mọi kết nối của A và B đạt v4, nếu không thì để trống
    R->>U: registerCall(callId, IP các kết nối TCP của A và B)
    R-->>A: CALL_UPDATED {audioPort, videoPort, mediaKey}
    R-->>B: CALL_UPDATED {audioPort, videoPort, mediaKey}
    loop trong cuộc gọi
        A->>U: gói = callId 36 byte + dữ liệu (AES-256-GCM nếu có mediaKey)
        U->>B: chuyển nguyên gói tới địa chỉ còn lại của phiên
        B->>U: gói chiều ngược lại
        U->>A: chuyển tiếp
    end
    A->>R: END_CALL
    R->>U: removeCall(callId)
    R-->>B: CALL_UPDATED (kết thúc)
```

- Relay chỉ nhận gói từ IP đang có kết nối TCP của hai người. Hai địa chỉ gửi đầu tiên của một `callId` được ghép thành cặp. Relay video chỉ mở cho cuộc gọi `VIDEO`.
- Gọi nhóm: `GROUP_CALL_START`/`GROUP_CALL_JOIN` trả `GroupCallDTO` có cổng và khóa. Gói nhóm bắt đầu bằng byte `0xA7` (`GroupMediaPacket.MAGIC`) và đi qua `GroupMediaRouter` trên cùng hai cổng UDP. Cuộc gọi nhóm do Client v4 bắt đầu thì được mã hóa, và Client cũ hơn không vào được.
- Khóa media do Server tạo và gửi qua TCP, nên cần bật TLS để khóa không đi dạng rõ (`MediaCrypto`, [SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 3).

### 2.5 Nexora AI: hội thoại và RAG

```mermaid
sequenceDiagram
    autonumber
    participant C as Client (NexoraController)
    participant R as RequestRouter
    participant S as AiChatService
    participant G as AiGateway, làn INTERACTIVE
    participant DB as MySQL (V13)
    participant N as n8n, workflow v3 chat
    participant H as AI HTTP nội bộ 8081
    participant E as extractor
    participant Q as Qdrant
    participant O as Ollama
    C->>R: AI_CHAT_SEND (AiCommandDTO)
    R->>R: quyền AI_CHAT, kết nối v3, DB có V13
    R->>S: gửi câu hỏi
    S->>S: AiAccess kiểm nguồn đính kèm, quota ngày, số yêu cầu đang chờ, bộ ngắt mạch
    S->>DB: ai_messages (câu hỏi + câu trả lời PENDING), ai_jobs
    S->>S: AiRequestGrants.issue: grant gắn người hỏi, nguồn, mục đích QUERY
    S->>G: submit(job)
    R-->>C: SUCCESS "Nexora AI đã nhận câu hỏi"
    G->>N: POST ai.chat.url {version 3, correlationId, grantToken, question, history, source, model}
    N->>H: POST /internal/ai/rag/authorize (X-StudyConnect-Internal-Secret)
    H-->>N: phạm vi của grant
    alt có tệp hoặc tài liệu đã chọn
        N->>H: GET .../{id}/content (X-StudyConnect-AI-Grant)
        N->>E: POST /extract (OCR khi cần)
    else tìm trong thư viện
        N->>O: embedding câu hỏi
        N->>Q: tìm vector
        N->>H: POST /internal/ai/rag/filter {grantToken, candidates}
        H->>H: AiAccess.find từng nguồn: bị ẩn, bị xóa, mất quyền thì loại
        H-->>N: nguồn được phép, tên lấy từ database
    else chỉ trò chuyện
        Note over N: không lấy tài liệu
    end
    N->>O: /api/chat
    N-->>G: {success, answer, analysis, model, sources}
    G->>S: finished(outcome)
    S->>S: kiểm lại nguồn trích dẫn bằng AiAccess, thu hồi grant
    S->>DB: ai_messages hoàn tất, ai_jobs, ai_usage
    S-->>C: AI_JOB_UPDATED tới mọi kết nối v3 của người hỏi
```

- `AiGateway` là cổng duy nhất gọi n8n: ba làn `INTERACTIVE`, `LEARNING`, `BACKGROUND`; mỗi workflow (`CHAT`, `INGEST`, `LEARNING`, `RECOMMEND`, `INSIGHT`) có bộ ngắt mạch riêng; thử lại có giới hạn; hủy được khi đang chờ. Xem [NEXORA_AI_GUIDE.md](NEXORA_AI_GUIDE.md).
- Server gọi webhook kèm header `NEXORA_RAG_AUTH_HEADER` (mặc định `X-StudyConnect-Secret`), giá trị `NEXORA_RAG_AUTH_VALUE` hoặc `STUDYCONNECT_AI_INTERNAL_SECRET`, và `X-Correlation-Id`.
- Luồng cũ `AI_RAG_QUERY` (khi chưa cấu hình `ai.chat.url` hoặc Client cũ): `NexoraRagService` gọi `ai.rag.url` trên executor riêng, không lưu lịch sử, mỗi người tối đa 2 câu đang chờ.
- Học tập, gợi ý tài liệu, gợi ý kiểm duyệt và báo cáo bảo mật đi cùng đường `AiGateway` → n8n → Ollama, với làn và URL ở mục 5.5. Chi tiết: [AI_LEARNING_GUIDE.md](AI_LEARNING_GUIDE.md), [AI_ADMIN_GUIDE.md](AI_ADMIN_GUIDE.md), [N8N_WORKFLOWS.md](N8N_WORKFLOWS.md).

### 2.6 Nạp tài liệu và trích xuất

```mermaid
sequenceDiagram
    autonumber
    participant R as RequestRouter
    participant I as AiIndexingService
    participant G as AiGateway, làn BACKGROUND
    participant DB as MySQL
    participant N as n8n, workflow v3 ingest
    participant H as AI HTTP nội bộ 8081
    participant E as extractor
    participant O as Ollama
    participant Q as Qdrant
    R->>I: documentChanged(documentId) khi tài liệu được tạo, sửa, ẩn, xóa
    I->>DB: đọc trạng thái ai_document_index
    alt ACTIVE và chưa có chỉ mục, lỗi hoặc đã gỡ
        I->>I: grant mục đích INDEX cho đúng documentId
        I->>DB: ai_jobs
        I->>G: submit {action index, documentId, grantToken, fileName, mimeType, title, subject}
    else đã xóa và còn chỉ mục
        I->>G: submit {action remove, documentId}
    end
    G->>N: POST ai.ingest.url
    N->>H: POST /internal/ai/rag/authorize (grant INDEX)
    N->>H: GET /internal/ai/documents/{id}/content (X-StudyConnect-AI-Grant)
    N->>E: POST /extract (multipart, X-Extractor-Key nếu bật)
    E-->>N: văn bản theo trang, ocrPages, truncated, warnings
    N->>N: cắt đoạn khoảng 1.200 ký tự, chồng lấn 200
    N->>O: embedding theo lô
    N->>Q: tạo collection nếu chưa có, xóa vector cũ, upsert điểm mới
    N-->>G: {chunks, pages, ocrPages, characters}
    G->>I: finished
    I->>DB: ai_document_index INDEXED, REMOVED hoặc FAILED, ai_jobs, thu hồi grant
```

- Chỉ chạy khi đã cấu hình `ai.ingest.url` và DB có V13. Tài liệu bị ẩn hoặc đổi phạm vi xem không cần nạp lại, vì mỗi câu hỏi đều qua `/internal/ai/rag/filter`.
- Trên GUI Server (quyền `AI_MONITOR`): **Lập chỉ mục lại tài liệu** và **Nạp tài liệu chưa có chỉ mục**.
- OCR chỉ chạy cho trang không có lớp chữ; giới hạn trang và thời gian: [ai-document-extractor/README.md](../ai-document-extractor/README.md), [OCR_GUIDE.md](OCR_GUIDE.md).

## 3. Cấu trúc package

Maven nhiều module (`pom.xml` gốc): `common`, `client`, `server`, Java 17. `common` dùng Gson 2.11.0; `client` và `server` phụ thuộc `common`.

### 3.1 `common` (`com.studyconnect.common`)

| Package | Nội dung |
|---|---|
| `protocol` | `ActionType`, `Request`, `Response`, `ServerEvent`, `ServerEventType`, `ServerFrameType`, `StatusCode`, `ProtocolInfo`, `Permission`, `FrameData` (đóng khung chuỗi dài), `MediaPacket`/`GroupMediaPacket` (định dạng gói UDP), `MediaCrypto` (AES-256-GCM) |
| `dto` | 83 DTO trao đổi qua giao thức: xác thực (`LoginDTO`, `AuthResponseDTO`, `AccessDTO`, `ProtocolHelloDTO`), bài viết, tin nhắn, nhóm, cuộc gọi, tài liệu (`DocumentCommandDTO`), kiểm duyệt (`ModerationCommandDTO`, `ReportDTO`), Nexora (`AiCommandDTO`, `AiJobEventDTO`), học tập (`LearningCommandDTO`, `QuizDTO`, `FlashcardDeckDTO`) |
| `ui` | `DesignTokens`, `ThemeHtml`, `StateView`, dùng chung cho Client và GUI Server. Xem [UI_GUIDE.md](UI_GUIDE.md). |
| `util` | `JsonUtils` (Gson), `DocumentFormats` (định dạng thư viện), `AiFormats` (định dạng gửi AI, phải khớp `formats.py` của extractor) |

### 3.2 `client` (`com.studyconnect.client`)

| Package | Nội dung |
|---|---|
| (gốc) | `ClientApplication`: tham số `host [tcpPort] [filePort]`, mặc định `localhost 2006` và cổng tệp = cổng TCP + 1 |
| `network.tcp` | `TCPClient` (khung giao thức, `CLIENT_HELLO`, nhận sự kiện), `ConnectionMonitor` (PING, kết nối lại, `RESUME_SESSION`) |
| `network.file` | `FileTransferClient`: mỗi thao tác một kết nối tới File Server |
| `network.udp` | Media cuộc gọi: `VideoTransport`, `VideoFrameAssembler`, `GroupAudioSession`, `GroupAudioMixer`, `GroupVideoSession`, `GroupVideoAssembler`, `MediaEncryption` |
| `network` | `ClientTls`: bật TLS bằng `studyconnect.tls` / `STUDYCONNECT_TLS`, ghim chứng chỉ (`STUDYCONNECT_TLS_PIN`) hoặc truststore |
| `service` | 14 lớp gói request theo chức năng: `AuthService`, `UserService`, `AvatarService`, `PostService`, `CommentService`, `MessageService`, `NotificationService`, `CallService`, `AudioCallService`, `StudyGroupClientService`, `DocumentClientService`, `NexoraClientService`, `LearningClientService`, `ModerationClientService` |
| `controller` | 11 lớp nối view với service và sự kiện: `AuthController`, `MainController`, `MessageController`, `CallController`, `GroupCallController`, `StudyGroupController`, `DocumentLibraryController`, `DocumentStatsController`, `NexoraController`, `LearningController`, `ModerationController` |
| `model` | `CurrentUser`: người đang đăng nhập và quyền hiệu lực |
| `view.*` | Swing: `auth`, `main` (`MainFrame`), `component` (thẻ bài viết, `MainTheme`, `ThemeManager`…), `message`, `call`, `study`, `document`, `ai` (trang Nexora), `learning`, `moderation`, `profile` |

### 3.3 `server` (`com.studyconnect.server`)

| Package | Nội dung |
|---|---|
| (gốc) | `ServerApplication` (mở GUI; `--auto-start` khởi động dịch vụ ngay), `DeploymentDatabaseCheck` (kiểm JDBC khi triển khai) |
| `controller` | `ServerController` (khởi động/dừng dịch vụ, nối GUI với dữ liệu), `SecurityBackupPages` (Trung tâm bảo mật, Sao lưu) |
| `view` | `ServerFrame` và các trang GUI quản trị: Dashboard, Giám sát mạng, Người dùng, Nội dung, Kiểm duyệt, Gọi thoại & video, Quản lý tệp, Nexora AI, Vai trò & quyền, Nhật ký kiểm toán, Trung tâm bảo mật, Sao lưu, Nhật ký hệ thống, Cài đặt |
| `network.tcp` | `TCPServer`, `ClientHandler` (một luồng mỗi kết nối), `RequestRouter` (kiểm quyền và điều phối mọi action), `ClientConnectionManager` (kết nối theo người dùng, đẩy sự kiện), `RequestStatistics` |
| `network.file` | `FileTransferServer`, `FileUploadHandler` (ảnh đại diện, tệp bài viết), `DocumentTransferHandler` (thư viện), `AiFileUploadHandler` (tệp gửi Nexora) |
| `network.udp` | `UDPServer` (relay), `AudioRelayServer`, `VideoRelayServer`, `GroupMediaRouter` (gọi nhóm) |
| `network.http` | `InternalAiHttpServer` |
| `network.session` | `SessionManager`: token phiên trong bộ nhớ |
| `network.guard` | `ConnectionGuard` (giới hạn kết nối theo IP), `ServerTls` (TLS trên cùng cổng) |
| `security` | `ActionPermissions`, `PermissionService`, `UserAccess`, `DefaultRoles`, `RoleManagementService`, `AdminConsoleService`, `AdminSession`, `AuditService`, `LoginRateLimiter`, `SecurityEventThrottle`, `AiRequestGrants`, `PermissionDeniedException` |
| `service` | Nghiệp vụ: `AuthService`, `UserService`, `PostService`, `CommentService`, `MessageService`, `NotificationService`, `CallService`, `GroupChatService`, `GroupCallService`, `StudyGroupService`, `DocumentService`, `DocumentStatsService`, `ModerationService`, `ModerationContentGateway`, `NexoraRagService` (luồng AI v2), `StatsTimeline`, `LegacyDocumentReports` |
| `service.ai` | `AiGateway`, `HttpAiTransport`, `CircuitBreaker`, `Cancellation`, `AiChatService`, `AiIndexingService`, `AiHealthMonitor`, `AiAccess`, `AiSettings`, `AiException`, `AiTransport` |
| `service.learning` | `LearningService`, `LearningGenerator`, `QuizService`, `FlashcardService`, `SpacedRepetition`, `RecommendationService`, `LearningContentValidator`, `LearningSettings` |
| `service.insight` | `InsightService`, `SecuritySignals`, `SecretRedactor`, `InsightValidator`, `InsightSettings` |
| `model.dao` | 30 lớp: DAO JDBC và các interface `*Store` để test không cần MySQL |
| `model.database` | `DatabaseConnection`, `SchemaStatus`/`SchemaFeatures` (đọc `schema_migrations`, bật chức năng theo migration), `DatabaseTime`, `DatabaseTest` |
| `model.dto`, `model.entity` | DTO riêng cho GUI quản trị; `User` |
| `backup` | `BackupService`, `BackupScheduler`, `MySqlDumper`, `MySqlRestorer`, `RemoteExports` (snapshot Qdrant, export n8n), `MaintenanceMode`, `BackupTool` (dòng lệnh) |
| `event` | `ServerEventListener`: TCP Server báo trạng thái cho GUI |
| `util` | `ServerConfig`, `ServerLog`, `PasswordUtils`, `CsvWriter` |

### 3.4 Thư mục khác

| Thư mục | Nội dung |
|---|---|
| `n8n/` | `workflows/` (8 workflow v3, 2 workflow v2, `legacy/`), `code/` (mã Code node), `tools/` (build, validate), `tests/`. Xem [n8n/README.md](../n8n/README.md). |
| `ai-document-extractor/` | `main.py` (FastAPI), `extractor_core.py`, `formats.py`, `Dockerfile`, `tests/` |
| `deploy/` | `runtime.py`, `ci-deploy.sh`, `bundle.py`, `studyconnect-admin.service`, `vps/` (mẫu `server.env`, compose MySQL), `ai-stack/` (compose máy AI). Xem [CICD_SETUP.md](CICD_SETUP.md), [deploy/ai-stack/README.md](../deploy/ai-stack/README.md). |

## 4. Database

`server/src/main/resources/database.sql` là schema đầy đủ (50 bảng) cho cài đặt mới. Migration nằm ở `server/src/main/resources/db/migration/` (V2–V15). Không có tệp V1: các bảng gốc chỉ có trong `database.sql`. Từ V10, mỗi migration ghi một dòng vào `schema_migrations`; mã hiện tại cần V15 (`SchemaStatus.REQUIRED_VERSION`). Cách áp dụng: [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md).

| Nhóm | Bảng | Nguồn |
|---|---|---|
| Người dùng, bài viết, tin nhắn gốc | `users`, `posts`, `comments`, `messages`, `post_attachments` | `database.sql` (gốc) |
| Tin nhắn qua Server | thêm cột `client_message_id`, `delivery_mode`, `status`, `created_at`, `delivered_at` cho `messages` | V2 |
| Lượt thích | `post_likes` | V3 |
| Tệp gửi Nexora | `ai_attachments` | V4 |
| Theo dõi, thông báo, cuộc gọi 1–1 | `user_follows`, `notifications`, `call_history` | V5 |
| Nhóm chat | `chat_groups`, `chat_group_members`, `chat_group_messages` | V6 |
| Gọi nhóm | `group_calls`, `group_call_participants` | V7 |
| Nhóm học tập | `study_groups`, `study_group_requests`, `study_group_posts` | V8 |
| Thư viện tài liệu | `documents`, `document_reports` | V9 |
| RBAC, kiểm toán, bảo mật | `schema_migrations`, `roles`, `permissions`, `role_permissions`, `user_roles`, `audit_logs` (2 trigger chặn UPDATE/DELETE), `security_events` | V10 |
| Kiểm duyệt | `content_reports`, `moderation_actions`, `user_restrictions` | V11 |
| Thống kê tài liệu | `document_downloads`, `document_views`, `document_quotas`; thêm `documents.view_count` và index | V12 |
| Nexora AI | `ai_conversations`, `ai_messages`, `ai_jobs`, `ai_usage`, `ai_document_index` | V13 |
| Học tập | `ai_summaries`, `quiz_sets`, `quiz_questions`, `quiz_attempts`, `quiz_attempt_answers`, `flashcard_decks`, `flashcards`, `flashcard_progress`, `flashcard_reviews`, `learning_preferences` | V14 |
| Nexora hỗ trợ quản trị | `ai_moderation_reviews`, `ai_security_reports` | V15 |

Tệp trên đĩa (`server-data/uploads/`): `posts`, `avatars`, `library`, `ai`. Database chỉ lưu tên tệp và metadata. Vector tài liệu nằm ở Qdrant, không nằm trong MySQL.

## 5. API: ActionType, sự kiện, File Server, HTTP

### 5.1 ActionType (134 action)

Cột **Quyền** lấy từ `ActionPermissions`: `công khai` = không cần đăng nhập; `đăng nhập` = cần phiên hợp lệ của tài khoản ACTIVE; mã quyền = cần quyền đó. Handler còn kiểm quyền sở hữu và vai trò trong nhóm. Action chưa có trong `ActionPermissions` bị từ chối; test `ActionPermissionsTest` bắt lỗi này.

**Kết nối và xác thực** (mọi phiên bản)

| Action | Mục đích | Quyền |
|---|---|---|
| `PING` | Kiểm tra kết nối; có token thì kiểm luôn phiên. Trả `PONG`. | công khai |
| `CLIENT_HELLO` | Thống nhất phiên bản giao thức, nhận cờ tính năng (mục 8.2) | công khai |
| `REGISTER` | Tạo tài khoản và đăng nhập luôn | công khai |
| `LOGIN` | Đăng nhập bằng tên hoặc email, trả token, hồ sơ, quyền | công khai |
| `RESUME_SESSION` | Khôi phục phiên bằng token sau khi kết nối lại (handler tự kiểm token) | công khai |
| `LOGOUT` | Hủy phiên | đăng nhập |
| `CHANGE_PASSWORD` | Đổi mật khẩu, thu hồi các phiên khác | đăng nhập |
| `GET_MY_PERMISSIONS` | Vai trò và quyền hiệu lực của mình (v3) | đăng nhập |

**Hồ sơ và theo dõi**

| Action | Mục đích | Quyền |
|---|---|---|
| `GET_PROFILE` | Xem hồ sơ | đăng nhập |
| `UPDATE_PROFILE` | Sửa hồ sơ | `PROFILE_UPDATE` |
| `SEARCH_USERS` | Tìm người dùng | đăng nhập |
| `GET_ONLINE_USERS` | Danh sách đang trực tuyến | đăng nhập |
| `FOLLOW_USER` | Theo dõi | `USER_FOLLOW` |
| `UNFOLLOW_USER` | Bỏ theo dõi, được phép cả khi đang bị hạn chế | đăng nhập |
| `GET_FOLLOWERS`, `GET_FOLLOWING` | Danh sách người theo dõi / đang theo dõi | đăng nhập |

**Bài viết và bình luận**

| Action | Mục đích | Quyền |
|---|---|---|
| `CREATE_POST` | Đăng bài, kèm `attachmentIds` đã tải qua File Server | `POST_CREATE` |
| `GET_POSTS` | Bảng tin | đăng nhập |
| `GET_USER_POSTS` | Bài của một người | đăng nhập |
| `GET_POST_DETAIL` | Chi tiết bài | đăng nhập |
| `UPDATE_POST` | Sửa bài của mình; bài người khác cần thêm `CONTENT_MODERATE` | `POST_UPDATE_OWN` |
| `DELETE_POST` | Xóa bài của mình; bài người khác cần `CONTENT_MODERATE` | đăng nhập |
| `LIKE_POST` | Thích bài | `POST_LIKE` |
| `UNLIKE_POST` | Bỏ thích | đăng nhập |
| `CREATE_COMMENT` | Bình luận | `COMMENT_CREATE` |
| `GET_COMMENTS` | Danh sách bình luận | đăng nhập |
| `DELETE_COMMENT` | Xóa bình luận của mình; của người khác cần `CONTENT_MODERATE` | đăng nhập |

**Tin nhắn 1–1 và thông báo**

| Action | Mục đích | Quyền |
|---|---|---|
| `SEND_MESSAGE` | Gửi tin qua Server, lưu `messages`, đẩy `MESSAGE_RECEIVED` | `MESSAGE_SEND` |
| `GET_CONVERSATIONS` | Danh sách hội thoại | đăng nhập |
| `GET_MESSAGES`, `GET_MESSAGE_HISTORY` | Lịch sử tin nhắn (tên thứ hai là tên cũ, cùng handler) | đăng nhập |
| `MARK_MESSAGES_READ`, `MARK_MESSAGE_READ` | Đánh dấu đã đọc, báo cho người gửi (tên thứ hai là tên cũ) | đăng nhập |
| `GET_NOTIFICATIONS` | Danh sách thông báo | đăng nhập |
| `MARK_NOTIFICATIONS_READ` | Đánh dấu thông báo đã đọc | đăng nhập |
| `REGISTER_PEER`, `UNREGISTER_PEER`, `REQUEST_PEER_INFO`, `SYNC_MESSAGE` | Nhắn tin P2P cũ. Server không còn xử lý: trả BAD_REQUEST sau bước kiểm đăng nhập. | đăng nhập |

**Cuộc gọi 1–1**

| Action | Mục đích | Quyền |
|---|---|---|
| `REQUEST_CALL` | Gọi thoại hoặc video, ghi `call_history`, đổ chuông người nhận | `AUDIO_CALL` hoặc `VIDEO_CALL` theo loại (CONTEXTUAL) |
| `ACCEPT_CALL` | Nhận cuộc gọi, Server mở phiên relay và cấp khóa media (mục 2.4) | đăng nhập |
| `REJECT_CALL` | Từ chối | đăng nhập |
| `END_CALL` | Kết thúc, đóng phiên relay | đăng nhập |
| `GET_CALL_HISTORY` | Lịch sử cuộc gọi | đăng nhập |

**Nhóm chat** (cần kết nối v2). Vai trò trong nhóm (OWNER/ADMIN/MEMBER) do `GroupChatService` kiểm.

| Action | Mục đích | Quyền |
|---|---|---|
| `GROUP_CREATE` | Tạo nhóm chat | `GROUP_CREATE` |
| `GROUP_LIST`, `GROUP_GET_DETAIL` | Danh sách nhóm của mình, chi tiết nhóm | đăng nhập |
| `GROUP_RENAME`, `GROUP_ADD_MEMBERS`, `GROUP_REMOVE_MEMBER` | Đổi tên, thêm, bớt thành viên | đăng nhập |
| `GROUP_LEAVE`, `GROUP_TRANSFER_OWNERSHIP`, `GROUP_SET_ROLE` | Rời nhóm, chuyển chủ nhóm, đổi vai trò thành viên | đăng nhập |
| `GROUP_SEND_MESSAGE` | Gửi tin nhóm | `GROUP_MESSAGE_SEND` |
| `GROUP_GET_MESSAGES`, `GROUP_MARK_READ` | Lịch sử tin nhóm, đánh dấu đã đọc | đăng nhập |

**Gọi nhóm** (cần kết nối v2)

| Action | Mục đích | Quyền |
|---|---|---|
| `GROUP_CALL_START` | Bắt đầu cuộc gọi nhóm, hoặc vào cuộc gọi đang có của nhóm | `GROUP_CALL` |
| `GROUP_CALL_JOIN` | Tham gia | `GROUP_CALL` |
| `GROUP_CALL_DECLINE`, `GROUP_CALL_LEAVE`, `GROUP_CALL_END` | Từ chối, rời, kết thúc | đăng nhập |
| `GROUP_CALL_GET_ACTIVE`, `GROUP_CALL_HISTORY` | Cuộc gọi đang diễn ra, lịch sử | đăng nhập |
| `GROUP_CALL_MEDIA_STATE` | Báo trạng thái mic/camera | đăng nhập |

**Nhóm học tập** (cần kết nối v2). Xem [GROUP_FEATURES_GUIDE.md](GROUP_FEATURES_GUIDE.md).

| Action | Mục đích | Quyền |
|---|---|---|
| `STUDY_GROUP_CREATE` | Tạo nhóm học tập | `STUDY_GROUP_CREATE` |
| `STUDY_GROUP_SEARCH`, `STUDY_GROUP_GET` | Tìm nhóm, xem nhóm | đăng nhập |
| `STUDY_GROUP_UPDATE` | Sửa thông tin nhóm | đăng nhập |
| `STUDY_GROUP_JOIN`, `STUDY_GROUP_CANCEL_REQUEST` | Tham gia (hoặc gửi yêu cầu chờ duyệt), hủy yêu cầu | đăng nhập |
| `STUDY_GROUP_INVITE`, `STUDY_GROUP_DECIDE_REQUEST` | Mời, chấp nhận hoặc từ chối yêu cầu | đăng nhập |
| `STUDY_GROUP_LIST_REQUESTS`, `STUDY_GROUP_MY_REQUESTS` | Yêu cầu của một nhóm; lời mời và yêu cầu của mình | đăng nhập |
| `STUDY_GROUP_MEMBERS`, `STUDY_GROUP_POSTS` | Thành viên, bài thảo luận | đăng nhập |
| `STUDY_GROUP_POST_CREATE` | Đăng bài thảo luận | `STUDY_GROUP_POST_CREATE` |
| `STUDY_GROUP_POST_DELETE` | Xóa bài thảo luận | đăng nhập |

**Thư viện tài liệu** (cần kết nối v2). Tải lên, tải về, xem trước đi qua File Server (mục 5.3). Xem [DOCUMENT_STATS_GUIDE.md](DOCUMENT_STATS_GUIDE.md).

| Action | Mục đích | Quyền |
|---|---|---|
| `DOCUMENT_SEARCH` | Tìm tài liệu | đăng nhập |
| `DOCUMENT_GET` | Xem chi tiết, ghi lượt xem | đăng nhập |
| `DOCUMENT_UPDATE` | Sửa thông tin tài liệu của mình | `DOCUMENT_UPLOAD` |
| `DOCUMENT_DELETE` | Xóa mềm; chỉ người tải lên hoặc quản lý nhóm học tập | đăng nhập |
| `DOCUMENT_REPORT` | Báo cáo tài liệu (tên cũ); có V11 thì ghi vào `content_reports` | `CONTENT_REPORT` |
| `DOCUMENT_MY_STATS`, `DOCUMENT_LEADERBOARD` | Thống kê đóng góp của mình, bảng xếp hạng (Client gọi khi có cờ `DOCUMENT_STATS`) | đăng nhập |

**Nexora AI.** Trừ `AI_RAG_QUERY`, các action cần kết nối v3 và DB có V13; chỉ thao tác trên hội thoại của chính mình. Xem [NEXORA_AI_GUIDE.md](NEXORA_AI_GUIDE.md).

| Action | Mục đích | Quyền |
|---|---|---|
| `AI_RAG_QUERY` | Luồng hỏi đáp cũ (workflow v2), trả lời trễ trên cùng kết nối | `AI_CHAT` |
| `AI_STATUS` | Trạng thái Nexora | `AI_CHAT` |
| `AI_CONVERSATION_LIST`, `AI_CONVERSATION_GET` | Danh sách, nội dung hội thoại | `AI_CHAT` |
| `AI_CONVERSATION_RENAME`, `AI_CONVERSATION_DELETE` | Đổi tên, xóa hội thoại | `AI_CHAT` |
| `AI_CHAT_SEND` | Gửi câu hỏi; kết quả đẩy qua `AI_JOB_UPDATED` | `AI_CHAT` |
| `AI_CHAT_CANCEL`, `AI_CHAT_RETRY` | Hủy câu đang chờ, tạo lại câu trả lời | `AI_CHAT` |

**Học tập với Nexora** (cần kết nối v3 và DB có V14). Xem, làm bài, ôn thẻ chỉ chạm dữ liệu của chính mình. Xem [AI_LEARNING_GUIDE.md](AI_LEARNING_GUIDE.md).

| Action | Mục đích | Quyền |
|---|---|---|
| `LEARNING_STATUS` | Chức năng tạo bằng AI nào đang dùng được | đăng nhập |
| `LEARNING_CANCEL` | Hủy yêu cầu tạo nội dung đang chờ | đăng nhập |
| `LEARNING_STATS` | Thống kê học tập | đăng nhập |
| `LEARNING_PREFERENCES_GET`, `LEARNING_PREFERENCES_UPDATE` | Tùy chọn gợi ý tài liệu | đăng nhập |
| `SUMMARY_CREATE` | Tóm tắt tài liệu bằng AI | `AI_CHAT` |
| `SUMMARY_LIST`, `SUMMARY_GET`, `SUMMARY_DELETE` | Xem, xóa bản tóm tắt | đăng nhập |
| `QUIZ_GENERATE` | Tạo đề trắc nghiệm bằng AI | `AI_GENERATE_QUIZ` |
| `QUIZ_LIST`, `QUIZ_GET`, `QUIZ_RENAME`, `QUIZ_DELETE` | Quản lý đề | đăng nhập |
| `QUIZ_ATTEMPT_START`, `QUIZ_ATTEMPT_ANSWER`, `QUIZ_ATTEMPT_SUBMIT` | Làm bài, lưu câu trả lời, nộp bài (Server chấm) | đăng nhập |
| `QUIZ_ATTEMPT_GET`, `QUIZ_ATTEMPT_LIST` | Chi tiết, lịch sử lần làm bài | đăng nhập |
| `FLASHCARD_GENERATE` | Tạo thẻ ghi nhớ bằng AI | `AI_GENERATE_FLASHCARD` |
| `FLASHCARD_DECK_CREATE`, `FLASHCARD_DECK_LIST`, `FLASHCARD_DECK_GET` | Tự tạo bộ thẻ, xem bộ thẻ | đăng nhập |
| `FLASHCARD_DECK_RENAME`, `FLASHCARD_DECK_DELETE` | Đổi tên, xóa bộ thẻ | đăng nhập |
| `FLASHCARD_CARD_SAVE`, `FLASHCARD_CARD_DELETE` | Thêm/sửa, xóa thẻ | đăng nhập |
| `FLASHCARD_REVIEW` | Ghi kết quả ôn tập (lịch ôn ngắt quãng) | đăng nhập |
| `RECOMMENDATION_LIST` | Gợi ý tài liệu, lọc lại theo quyền xem | `DOCUMENT_DOWNLOAD` |

**Báo cáo vi phạm và kiểm duyệt.** Xem [MODERATION_GUIDE.md](MODERATION_GUIDE.md), [AI_ADMIN_GUIDE.md](AI_ADMIN_GUIDE.md).

| Action | Mục đích | Quyền |
|---|---|---|
| `CONTENT_REPORT` | Báo cáo bài viết, bình luận, tài liệu hoặc tài khoản | `CONTENT_REPORT` |
| `MODERATION_REPORTS` | Danh sách báo cáo | `REPORT_VIEW` |
| `MODERATION_REPORT_UPDATE` | Xử lý báo cáo (đổi trạng thái) | `REPORT_HANDLE` |
| `MODERATION_SET_CONTENT_STATUS` | Ẩn, khôi phục, xóa nội dung | `CONTENT_MODERATE` |
| `MODERATION_WARN_USER` | Cảnh báo người dùng | `USER_WARN` |
| `MODERATION_RESTRICT_USER` | Hạn chế quyền có thời hạn; vô thời hạn cần thêm `USER_LOCK` | `USER_RESTRICT` |
| `MODERATION_LIFT_RESTRICTION` | Gỡ hạn chế | `USER_RESTRICT` |
| `MODERATION_RESTRICTIONS`, `MODERATION_HISTORY` | Danh sách hạn chế, lịch sử kiểm duyệt | `MODERATION_HISTORY_VIEW` |
| `MODERATION_AI_ANALYZE` | Nhờ Nexora phân tích một báo cáo, chỉ đề xuất (cần v3, V15) | `REPORT_HANDLE` |
| `MODERATION_AI_REVIEWS` | Xem đề xuất của Nexora (cần v3, V15) | `REPORT_VIEW` |

### 5.2 Sự kiện đẩy (`ServerEventType`)

Server chỉ gửi sự kiện cho kết nối có phiên bản giao thức ≥ phiên bản tối thiểu của sự kiện (`ClientHandler.supportsEvent`).

| Sự kiện | Từ | Khi nào / người nhận |
|---|---|---|
| `POST_CREATED`, `POST_UPDATED`, `POST_REMOVED`, `POST_LIKE_UPDATED` | v1 | Bài viết mới, sửa, bị gỡ, đổi lượt thích; mọi Client đã đăng nhập |
| `COMMENT_CREATED`, `COMMENT_REMOVED` | v1 | Bình luận mới, bị gỡ |
| `ONLINE_USERS_UPDATED` | v1 | Danh sách trực tuyến đổi |
| `MESSAGE_RECEIVED`, `MESSAGE_READ`, `MESSAGE_STATUS_UPDATED` | v1 | Tin 1–1 mới, đã đọc, đổi trạng thái |
| `PEER_STATUS_CHANGED` | v1 | Khai báo cho P2P cũ; Server hiện không gửi |
| `NOTIFICATION_CREATED`, `FOLLOW_UPDATED` | v1 | Thông báo mới, thay đổi theo dõi |
| `SESSION_REVOKED` | v1 | Phiên bị thu hồi (đổi mật khẩu ở nơi khác, quản trị thu hồi) |
| `CALL_UPDATED` | v1 | Trạng thái cuộc gọi 1–1, kèm cổng UDP và khóa media |
| `GROUP_MESSAGE_RECEIVED`, `GROUP_RECEIPT_UPDATED`, `GROUP_UPDATED`, `GROUP_REMOVED` | v2 | Tin nhóm, đã đọc, nhóm đổi; `GROUP_REMOVED` gửi người vừa bị bớt khỏi nhóm hoặc đã rời nhóm |
| `GROUP_CALL_UPDATED` | v2 | Trạng thái cuộc gọi nhóm |
| `STUDY_GROUP_UPDATED` | v2 | Nhóm học tập, yêu cầu, lời mời đổi |
| `DOCUMENT_UPDATED` | v2 | Tài liệu đổi; mọi người hoặc thành viên nhóm học tập |
| `PERMISSIONS_CHANGED` | v3 | Vai trò/quyền của người nhận đổi; data là `AccessDTO` mới |
| `MODERATION_QUEUE_CHANGED` | v3 | Hàng chờ báo cáo đổi; gửi người có `REPORT_VIEW`, data là số báo cáo đang mở |
| `AI_JOB_UPDATED` | v3 | Yêu cầu Nexora đổi trạng thái; chỉ người hỏi |
| `LEARNING_UPDATED` | v3 | Tóm tắt, đề, bộ thẻ, gợi ý đổi trạng thái |
| `MODERATION_AI_UPDATED` | v3 | Đề xuất kiểm duyệt của Nexora đổi trạng thái; người yêu cầu |

### 5.3 Thao tác của File Server

Client mở một kết nối tới `server.file.port`, gửi tên thao tác (`writeUTF`), rồi token và dữ liệu. Server trả `boolean` thành công, thông điệp và JSON (hoặc nội dung tệp). Chế độ bảo trì từ chối mọi thao tác.

| Thao tác | Mục đích | Kiểm tra |
|---|---|---|
| `UPLOAD_POST_ATTACHMENT` | Tệp đính kèm bài viết (tạo `post_attachments` tạm) | đăng nhập + `POST_CREATE`; kiểm nội dung tệp |
| `DOWNLOAD_POST_ATTACHMENT` | Tải tệp bài viết | đăng nhập + quyền xem tệp (`canUserAccessAttachment`) |
| `UPLOAD_AVATAR` | Ảnh đại diện | đăng nhập + `PROFILE_UPDATE` |
| `DOWNLOAD_AVATAR` | Tải ảnh đại diện của một người | đăng nhập |
| `UPLOAD_DOCUMENT` | Tài liệu thư viện | đăng nhập + `DOCUMENT_UPLOAD`; quota; kiểm chữ ký; chống trùng SHA-256 |
| `DOWNLOAD_DOCUMENT`, `PREVIEW_DOCUMENT` | Tải về, xem trước tài liệu | đăng nhập + `DOCUMENT_DOWNLOAD` + quyền xem tài liệu |
| `UPLOAD_AI_ATTACHMENT` | Tệp gửi Nexora (PDF, Office, văn bản, mã nguồn, ảnh), lưu `ai_attachments` | đăng nhập + `AI_CHAT`; Server tự xác định định dạng |

### 5.4 HTTP nội bộ cho n8n (`InternalAiHttpServer`)

Mặc định `0.0.0.0:8081` (`ai.http.bind.host`, `ai.http.port`). Mọi endpoint trừ `/health` cần header `X-StudyConnect-Internal-Secret` khớp `STUDYCONNECT_AI_INTERNAL_SECRET`. Không mở ra Internet.

| Endpoint | Phương thức | Thêm điều kiện | Mục đích |
|---|---|---|---|
| `/internal/ai/health` | GET | không cần secret | Kiểm tra sống |
| `/internal/ai/auth-check` | GET | — | n8n kiểm secret đúng |
| `/internal/ai/rag/authorize` | POST | body `{sessionToken}` hoặc `{grantToken}`, tối đa 4 KiB; chỉ nhận grant, từ chối session token | Đổi grant lấy phạm vi: người dùng, nguồn, mục đích `QUERY`/`INDEX` |
| `/internal/ai/rag/filter` | POST | body `{grantToken, candidates}`, tối đa 64 KiB và 50 nguồn; grant mục đích `QUERY` | Giữ lại nguồn người hỏi đang được xem, tên lấy từ database |
| `/internal/ai/documents/{id}/metadata`, `/content` | GET | `X-StudyConnect-AI-Grant` cấp cho đúng tài liệu | Tài liệu thư viện đang hiển thị |
| `/internal/ai/attachments/{id}/metadata`, `/content` | GET | — | Tệp đính kèm bài viết đang hiển thị |
| `/internal/ai/ai-attachments/{id}/metadata`, `/content` | GET | `X-StudyConnect-AI-Grant` của đúng câu hỏi dùng tệp đó | Tệp người dùng tải riêng cho AI |

### 5.5 HTTP Server gọi ra

Mọi URL để trống nghĩa là chưa cấu hình; biến môi trường được ưu tiên hơn `server.properties`. Path mẫu theo [n8n/README.md](../n8n/README.md), tính sau `http://<máy AI>:5678/webhook/`.

| Việc | Lớp | Làn `AiGateway` / bộ ngắt mạch | Khóa / biến môi trường | Path workflow |
|---|---|---|---|---|
| Hỏi đáp v3 | `AiChatService` | INTERACTIVE / CHAT | `ai.chat.url` / `NEXORA_CHAT_URL` | `studyconnect/ai/v3/chat` |
| Nạp, gỡ chỉ mục | `AiIndexingService` | BACKGROUND / INGEST | `ai.ingest.url` / `NEXORA_INGEST_URL` | `studyconnect/ai/v3/documents/ingest` |
| Tóm tắt | `LearningGenerator` | LEARNING / LEARNING | `ai.summary.url` / `NEXORA_SUMMARY_URL` | `studyconnect/ai/v3/learning/summary` |
| Trắc nghiệm | `LearningGenerator` | LEARNING / LEARNING | `ai.quiz.url` / `NEXORA_QUIZ_URL` | `studyconnect/ai/v3/learning/quiz` |
| Thẻ ghi nhớ | `LearningGenerator` | LEARNING / LEARNING | `ai.flashcard.url` / `NEXORA_FLASHCARD_URL` | `studyconnect/ai/v3/learning/flashcard` |
| Gợi ý tài liệu | `RecommendationService` | BACKGROUND / RECOMMEND | `ai.recommend.url` / `NEXORA_RECOMMEND_URL` | `studyconnect/ai/v3/learning/recommend` |
| Gợi ý kiểm duyệt | `InsightService` | INTERACTIVE / INSIGHT | `ai.moderation.url` / `NEXORA_MODERATION_URL` | `studyconnect/ai/v3/insight/moderation` |
| Báo cáo bảo mật (GUI Server) | `InsightService` | LEARNING / INSIGHT | `ai.security.url` / `NEXORA_SECURITY_URL` | `studyconnect/ai/v3/insight/security` |
| Hỏi đáp v2 (`AI_RAG_QUERY`) | `NexoraRagService` | không qua `AiGateway` | `ai.rag.url` / `NEXORA_RAG_URL`; trống thì `http://localhost:5678/webhook/studyconnect/ai/rag/query` | `studyconnect/ai/rag/query` hoặc `studyconnect/ai/v2/rag/query` |
| Dò sức khỏe | `AiHealthMonitor`, mỗi `ai.health.interval.seconds` | — | `NEXORA_N8N_HEALTH_URL`, `NEXORA_OLLAMA_URL` (`/api/version`, `/api/show`), `NEXORA_QDRANT_URL` (`/healthz`), `NEXORA_EXTRACTOR_URL` (`/health`, `/capabilities`) | — |
| Sao lưu | `RemoteExports` | — | Qdrant `/collections/{collection}/snapshots`; n8n `NEXORA_N8N_API_URL` + `/api/v1/workflows` | — |

## 6. Permission

43 quyền trong `common/.../protocol/Permission.java`, khớp bảng `permissions` (V10). Vai trò mặc định lấy quyền theo nhóm (`DefaultRoles.permissions`):

| Vai trò | Rank | Nhóm quyền mặc định |
|---|---|---|
| USER | 10 | Người dùng |
| MODERATOR | 40 | Người dùng + Kiểm duyệt |
| ADMIN | 70 | Người dùng + Kiểm duyệt + Quản trị |
| SUPER_ADMIN | 100 | Toàn bộ 43 quyền |

Vai trò tùy chỉnh, hạn chế tạm thời, chống leo thang quyền, cache 30 giây và chế độ tương thích khi chưa có V10: [RBAC_GUIDE.md](RBAC_GUIDE.md). Cột **Kiểm tra ở** liệt kê nơi mã gọi quyền (TCP = action ở mục 5.1, File = mục 5.3, GUI = GUI Server).

**Người dùng** (USER, MODERATOR, ADMIN, SUPER_ADMIN)

| Quyền | Mô tả | Kiểm tra ở |
|---|---|---|
| `PROFILE_UPDATE` | Sửa hồ sơ cá nhân và ảnh đại diện | TCP `UPDATE_PROFILE`; File `UPLOAD_AVATAR` |
| `USER_FOLLOW` | Theo dõi người dùng khác | TCP `FOLLOW_USER` |
| `POST_CREATE` | Đăng bài viết và tệp đính kèm | TCP `CREATE_POST`; File `UPLOAD_POST_ATTACHMENT` |
| `POST_UPDATE_OWN` | Sửa bài viết của mình | TCP `UPDATE_POST` |
| `POST_LIKE` | Thích bài viết | TCP `LIKE_POST` |
| `COMMENT_CREATE` | Bình luận bài viết | TCP `CREATE_COMMENT` |
| `CONTENT_REPORT` | Báo cáo nội dung vi phạm | TCP `CONTENT_REPORT`, `DOCUMENT_REPORT` |
| `MESSAGE_SEND` | Gửi tin nhắn 1-1 | TCP `SEND_MESSAGE` |
| `AUDIO_CALL` | Gọi thoại 1-1 | TCP `REQUEST_CALL` loại AUDIO |
| `VIDEO_CALL` | Gọi video 1-1 | TCP `REQUEST_CALL` loại VIDEO |
| `GROUP_CREATE` | Tạo nhóm chat | TCP `GROUP_CREATE` |
| `GROUP_MESSAGE_SEND` | Gửi tin nhắn nhóm | TCP `GROUP_SEND_MESSAGE` |
| `GROUP_CALL` | Bắt đầu hoặc tham gia cuộc gọi nhóm | TCP `GROUP_CALL_START`, `GROUP_CALL_JOIN` |
| `STUDY_GROUP_CREATE` | Tạo nhóm học tập | TCP `STUDY_GROUP_CREATE` |
| `STUDY_GROUP_POST_CREATE` | Đăng bài thảo luận trong nhóm học tập | TCP `STUDY_GROUP_POST_CREATE` |
| `DOCUMENT_UPLOAD` | Tải tài liệu lên thư viện và sửa tài liệu của mình | TCP `DOCUMENT_UPDATE`; File `UPLOAD_DOCUMENT` |
| `DOCUMENT_DOWNLOAD` | Tải về và xem trước tài liệu | TCP `RECOMMENDATION_LIST`; File `DOWNLOAD_DOCUMENT`, `PREVIEW_DOCUMENT` |
| `AI_CHAT` | Hỏi đáp với Nexora AI | TCP `AI_RAG_QUERY`, `AI_STATUS`, `AI_CONVERSATION_*`, `AI_CHAT_*`, `SUMMARY_CREATE`; File `UPLOAD_AI_ATTACHMENT` |
| `AI_GENERATE_QUIZ` | Tạo đề trắc nghiệm bằng Nexora AI | TCP `QUIZ_GENERATE` |
| `AI_GENERATE_FLASHCARD` | Tạo flashcard bằng Nexora AI | TCP `FLASHCARD_GENERATE` |

**Kiểm duyệt** (MODERATOR, ADMIN, SUPER_ADMIN)

| Quyền | Mô tả | Kiểm tra ở |
|---|---|---|
| `CONTENT_MODERATE` | Ẩn, khôi phục, xóa bài viết, bình luận, tài liệu của người khác | TCP `MODERATION_SET_CONTENT_STATUS`, sửa/xóa bài và xóa bình luận của người khác; GUI |
| `REPORT_VIEW` | Xem danh sách báo cáo vi phạm | TCP `MODERATION_REPORTS`, `MODERATION_AI_REVIEWS`; nhận `MODERATION_QUEUE_CHANGED`; GUI |
| `REPORT_HANDLE` | Xử lý báo cáo vi phạm | TCP `MODERATION_REPORT_UPDATE`, `MODERATION_AI_ANALYZE`; GUI |
| `USER_WARN` | Cảnh báo người dùng | TCP `MODERATION_WARN_USER`; GUI |
| `USER_RESTRICT` | Hạn chế quyền của người dùng có thời hạn | TCP `MODERATION_RESTRICT_USER`, `MODERATION_LIFT_RESTRICTION`; GUI |
| `MODERATION_HISTORY_VIEW` | Xem lịch sử kiểm duyệt | TCP `MODERATION_RESTRICTIONS`, `MODERATION_HISTORY`; GUI |

**Quản trị** (ADMIN, SUPER_ADMIN)

| Quyền | Mô tả | Kiểm tra ở |
|---|---|---|
| `DASHBOARD_VIEW` | Xem Dashboard và thống kê | chưa có chỗ kiểm trong mã; Dashboard mở cho người vận hành |
| `USER_VIEW` | Xem danh sách, chi tiết và vai trò người dùng | GUI Người dùng |
| `USER_LOCK` | Khóa và mở khóa tài khoản | GUI; hạn chế vô thời hạn (`ModerationService`); `RoleManagementService` |
| `SESSION_MANAGE` | Quản lý phiên đăng nhập, ngắt kết nối Client | GUI |
| `GROUP_MANAGE` | Quản lý nhóm chat và nhóm học tập | chưa có chỗ kiểm trong mã |
| `DOCUMENT_MANAGE` | Quản lý tài liệu và tệp toàn hệ thống | GUI Quản lý tệp |
| `CALL_MANAGE` | Theo dõi và kết thúc cuộc gọi | GUI Gọi thoại & video |
| `NETWORK_MONITOR` | Theo dõi mạng TCP/UDP | chưa có chỗ kiểm trong mã; Giám sát mạng mở cho người vận hành |
| `AI_MONITOR` | Theo dõi hoạt động Nexora AI | GUI Nexora AI (lập chỉ mục lại, nạp chỉ mục) |
| `SECURITY_VIEW` | Xem sự kiện bảo mật | GUI Trung tâm bảo mật |

**Hệ thống** (chỉ SUPER_ADMIN)

| Quyền | Mô tả | Kiểm tra ở |
|---|---|---|
| `ROLE_MANAGE` | Gán và thu hồi vai trò | GUI; `RoleManagementService` |
| `PERMISSION_MANAGE` | Tạo, sửa vai trò và phân quyền | GUI; `RoleManagementService` |
| `ADMIN_ACCOUNT_MANAGE` | Quản lý tài khoản có vai trò quản trị | `RoleManagementService` (vai trò rank ≥ 70) |
| `SYSTEM_CONFIG` | Thay đổi cấu hình hệ thống | chưa có chỗ kiểm trong mã; Cài đặt Server mở cho người vận hành |
| `BACKUP_MANAGE` | Sao lưu và khôi phục dữ liệu | GUI Sao lưu & khôi phục |
| `SECURITY_MANAGE` | Quản lý bảo mật cấp cao | GUI Trung tâm bảo mật (gỡ chặn) |
| `AUDIT_LOG_VIEW` | Xem nhật ký kiểm toán | GUI Nhật ký kiểm toán |

## 7. Cổng và dịch vụ

| Dịch vụ | Máy | Cổng mặc định | Khóa cấu hình | Mở ra Internet |
|---|---|---|---|---|
| TCP Server | VPS | TCP 2006 | `server.tcp.port`, bind `server.bind.host` (`0.0.0.0`) | Có, cho Client |
| File Server | VPS | TCP 2007 | `server.file.port` (cùng `server.bind.host`) | Có, cho Client |
| Relay thoại | VPS | UDP 50000 | `server.audio.udp.port` | Có, cho Client |
| Relay video | VPS | UDP 50001 | `server.video.udp.port` | Có, cho Client |
| AI HTTP nội bộ | VPS | TCP 8081 | `ai.http.port`, `ai.http.bind.host` (mặc định `0.0.0.0`, production đặt IP Tailscale) | **Không** |
| MySQL | VPS, Docker | host 3308 → container 3306 | `db.url` | **Không**. Mẫu `deploy/vps/mysql-compose.example.yml` bind `127.0.0.1:3308`; `docker-compose.yml` ở gốc publish mọi địa chỉ ([SECURITY_AUDIT.md](SECURITY_AUDIT.md) mục 1) |
| n8n (webhook và Admin UI) | Máy AI | 5678 | `N8N_PORT`, `AI_BIND_IP` (mặc định `127.0.0.1`) | **Không**; chỉ IP Tailscale |
| Ollama | Máy AI (Windows) | 11434 | — | **Không** |
| Qdrant | Máy AI | 6333 | `QDRANT_PORT`, `AI_BIND_IP` | **Không** |
| ai-document-extractor | Máy AI | host 8001 → container 8000 | `EXTRACTOR_PORT`, `AI_BIND_IP` | **Không** |

- `server.properties` lưu cổng và bind; `ServerConfig.validate` yêu cầu cổng TCP khác cổng File, cổng UDP thoại khác UDP video.
- Client nhận cổng UDP trong `CallDTO`/`GroupCallDTO`, không cấu hình riêng. Cổng File Server lấy từ tham số dòng lệnh, mặc định cổng TCP + 1.
- `server.bind.host` áp dụng cho TCP, File Server và hai relay UDP.
- Health check triển khai (`deploy/runtime.py`) kiểm tiến trình giữ TCP 2006/2007 và UDP 50000/50001, thêm 8081 nếu bản cũ có.

Giới hạn và timeout mặc định (`ServerConfig.defaults()`):

| Khóa | Mặc định | Ý nghĩa |
|---|---|---|
| `server.tcp.max.clients` | 128 | Số kết nối TCP xử lý đồng thời |
| `server.tcp.idle.timeout.seconds` | 120 | Đóng kết nối TCP im lặng (Client PING mỗi 20 giây) |
| `server.session.timeout.minutes` | 720 | Thời hạn phiên; đổi mặc định bằng `-Dstudyconnect.session.timeout.minutes` |
| `server.tcp.max.connections.per.ip` | 32 | Kết nối đang mở mỗi IP (TCP và File Server, bộ đếm riêng) |
| `server.tcp.connections.per.minute.per.ip` | 120 | Kết nối mới mỗi phút mỗi IP |
| `server.file.max.transfers` / `server.file.timeout.seconds` | 16 / 30 | Phiên truyền tệp đồng thời, timeout |
| `server.call.ring.timeout.seconds` | 45 | Thời gian đổ chuông |
| `server.group.call.max.participants` | 6 | Người tối đa trong cuộc gọi nhóm (3–8) |
| `server.tls.mode` | `off` | `off`, `optional`, `required`; keystore `STUDYCONNECT_TLS_KEYSTORE` |
| `ai.max.concurrent.requests` / `ai.queue.capacity` | 4 / 32 | Làn INTERACTIVE |
| `ai.learning.max.concurrent` / `ai.learning.queue.capacity` | 1 / 16 | Làn LEARNING |
| `ai.max.pending.per.user` / `ai.daily.requests.per.user` | 2 / 200 | Giới hạn mỗi người |
| `storage.max.library.mb` / `storage.library.quota.mb` | 25 / 1024 | Dung lượng mỗi tài liệu, quota mặc định |

## 8. Giao thức và tương thích

### 8.1 Khung TCP

Dữ liệu là chuỗi JSON (Gson) đặt trong khung nhị phân `DataOutputStream`. Khi bật TLS, khung giữ nguyên và chạy bên trong kết nối TLS.

| Khung | Trường theo thứ tự |
|---|---|
| Request (Client → Server) | `requestId` (UTF), `action` (UTF, tên `ActionType`), `hasToken` (boolean), `token` (UTF, nếu có), `data` (FrameData), `timestamp` (long) |
| Response | `"RESPONSE"`, `requestId`, `statusCode` (tên `StatusCode`), `message`, `data` (FrameData), `timestamp` |
| Event | `"EVENT"`, `type` (tên `ServerEventType`), `data` (FrameData), `timestamp` |

`FrameData`: chuỗi ngắn ghi bằng `writeUTF`; chuỗi từ 65.535 byte (modified UTF-8) trở lên ghi dấu `0xFFFF`, độ dài `int` rồi UTF-8, tối đa 16 MiB. Phản hồi vượt giới hạn được thay bằng lỗi SERVER_ERROR.

TLS (`ServerTls`): Server đọc byte đầu tiên; `0x16` là bản ghi TLS, còn khung cũ bắt đầu bằng `0x00`. `optional` nhận cả hai, `required` chỉ nhận TLS. Chỉ TLS 1.3/1.2, bắt tay tối đa 15 giây. Áp dụng cho TCP Server và File Server. Hướng dẫn cấu hình: [SECURITY_GUIDE.md](SECURITY_GUIDE.md).

### 8.2 Thống nhất phiên bản

| Phiên bản | Hằng (`ProtocolInfo`) | Thêm gì |
|---|---|---|
| 1 | `VERSION_LEGACY` | Mặc định của mọi kết nối chưa gửi `CLIENT_HELLO` |
| 2 | `VERSION_GROUPS` | Chat nhóm, gọi nhóm, nhóm học tập, thư viện tài liệu; sự kiện `GROUP_*`, `STUDY_GROUP_UPDATED`, `DOCUMENT_UPDATED` |
| 3 | `VERSION_RBAC` | Quyền trong `AuthResponseDTO`, `GET_MY_PERMISSIONS`, `PERMISSIONS_CHANGED`, kiểm duyệt, thống kê tài liệu, hội thoại Nexora, học tập, gợi ý kiểm duyệt |
| 4 | `VERSION_MEDIA_CRYPTO` (= `CURRENT`) | Client giải mã được media UDP |

Client gửi `CLIENT_HELLO {protocolVersion: 4}`. Server lấy `min(phiên bản Client, CURRENT)`, lưu vào `ClientHandler` và trả `ProtocolHelloDTO`: phiên bản, `features`, `maxDocumentBytes`, `documentExtensions`, `previewExtensions`, `maxGroupMembers`, `maxGroupCallParticipants`, `maxGroupNameLength`, `maxMessageLength`.

| Cờ tính năng | Bật khi |
|---|---|
| `GROUP_CHAT`, `GROUP_CALL` | Phiên bản ≥ 2 |
| `STUDY_GROUPS`, `DOCUMENT_LIBRARY` | Phiên bản ≥ 2 và Server có dịch vụ tương ứng |
| `RBAC`, `MODERATION` | Phiên bản ≥ 3 |
| `DOCUMENT_STATS` | Phiên bản ≥ 3 và Server có dịch vụ thống kê tài liệu |
| `AI_CONVERSATIONS` | Phiên bản ≥ 3, đã cấu hình `ai.chat.url` và DB có V13 |
| `AI_LEARNING` | Phiên bản ≥ 3, có `LearningService` và DB có V14 (từng chức năng tạo bằng AI hỏi thêm `LEARNING_STATUS`) |
| `AI_MODERATION` | Phiên bản ≥ 3, đã cấu hình `ai.moderation.url` và DB có V15 |

### 8.3 Mã trạng thái

| `StatusCode` | Khi nào (`RequestRouter.dispatch`, `ClientHandler`) |
|---|---|
| `SUCCESS` | Xử lý xong |
| `BAD_REQUEST` | Tên action lạ hoặc chưa có quy tắc quyền; dữ liệu sai (`IllegalArgumentException`, lỗi runtime khác); action P2P cũ; kết nối chưa đủ phiên bản cho chức năng |
| `UNAUTHORIZED` | Thiếu token, phiên hết hạn, tài khoản bị khóa (khi chưa có phiên hợp lệ); sai tài khoản hoặc mật khẩu |
| `FORBIDDEN` | Thiếu quyền hoặc đang bị hạn chế (`PermissionDeniedException`); `SecurityException` khi đã có phiên hợp lệ; đăng nhập bị tạm chặn; đăng nhập vào tài khoản bị khóa |
| `NOT_FOUND` | `NoSuchElementException` |
| `CONFLICT` | `IllegalStateException`: trạng thái không cho phép, hàng đợi AI đầy, chức năng chưa bật, DB thiếu migration cần thiết |
| `SERVER_ERROR` | Lỗi SQL; lỗi gọi Nexora v2; phản hồi quá 16 MiB; chế độ bảo trì |

### 8.4 Tương thích

| Trường hợp | Hành vi |
|---|---|
| Client v1 (không gửi `CLIENT_HELLO`) | Chạy ở v1. Action nhóm, nhóm học tập, tài liệu bị từ chối với lời nhắn cập nhật ứng dụng. Chỉ nhận sự kiện v1. |
| Client v2 | Dùng nhóm và thư viện. Không nhận sự kiện v3; quyền mới áp dụng khi đăng nhập lại. Hội thoại Nexora, học tập, gợi ý kiểm duyệt bị từ chối; vẫn dùng `AI_RAG_QUERY`. |
| Client v3 | Đủ chức năng trừ mã hóa media: cuộc gọi 1–1 có người này chạy dạng rõ; không vào được cuộc gọi nhóm đã mã hóa. |
| Client mới, Server cũ | `CLIENT_HELLO` lỗi thì Client giữ thông tin v1 và ẩn chức năng theo cờ tính năng. Quyền lạ được bỏ qua (`Permission.fromCode` trả null). |
| Server chưa cấu hình `ai.chat.url` | Không có cờ `AI_CONVERSATIONS`; Client dùng `AI_RAG_QUERY`. |
| `server.tls.mode=optional` | Nhận cả Client cũ dạng rõ và Client TLS. `required` từ chối Client không TLS. |
| Database thiếu migration | Server vẫn chạy; chức năng của migration thiếu ở chế độ tương thích và Nhật ký hệ thống báo phiên bản. Xem [DATABASE_MIGRATION.md](DATABASE_MIGRATION.md), [RBAC_GUIDE.md](RBAC_GUIDE.md). |
| Chế độ bảo trì | TCP chỉ nhận `PING`, `CLIENT_HELLO`, `LOGOUT`; File Server từ chối mọi thao tác. Xem [BACKUP_RESTORE.md](BACKUP_RESTORE.md). |

## 9. Điểm chưa xác minh

- Tài liệu dựng từ mã nguồn và tệp cấu hình trong repo, chưa đối chiếu với VPS và máy AI đang chạy (địa chỉ bind thật, cổng đã publish, workflow đang kích hoạt).
- `server/src/main/resources/database.properties` trỏ tới host DB thật (cổng 3308). Không rõ host này có phải chính VPS hay không.
- Bốn quyền `DASHBOARD_VIEW`, `GROUP_MANAGE`, `NETWORK_MONITOR`, `SYSTEM_CONFIG` có trong danh mục nhưng chưa được mã nào kiểm tra.
- [NEXORA_AI_GUIDE.md](NEXORA_AI_GUIDE.md) vẽ `AiGateway` với 2 làn; mã hiện tại có 3 làn (`INTERACTIVE`, `LEARNING`, `BACKGROUND`).
- Model trả lời: mẫu trong `n8n/.env.example` và `deploy/vps/server.env.example` khác giá trị ghi trong [n8n/README.md](../n8n/README.md). Model đang dùng thật cần xem trên máy AI.
- Các sơ đồ Mermaid chưa được kiểm bằng công cụ render.
