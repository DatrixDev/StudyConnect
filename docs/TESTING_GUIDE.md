# Kiểm thử StudyConnect

Tài liệu này ghi cách chạy từng bộ test, các cờ bật test cần môi trường riêng, và bảng đối chiếu yêu cầu kiểm thử (spec §44–45) với test có trong repo. Kết quả lần chạy gần nhất nằm ở mục 6. Không có test nào dùng kết quả giả: test cần dịch vụ thật mà máy không có thì **bỏ qua** (skipped) và được ghi lại, không bị coi là đạt.

## 1. Các bộ test

| Bộ test | Vị trí | Công cụ | Chạy trong CI |
|---|---|---|---|
| Client | `client/src/test` | JUnit 5 (Maven Surefire) | không (CI hiện chỉ build Common + Server) |
| Server và Common | `server/src/test` (test của `common` cũng nằm đây, gói `com.studyconnect.common.*`) | JUnit 5 | `deploy.yml` |
| Workflow n8n | `n8n/tests/*.test.mjs`, `n8n/tools/validate-workflows.mjs` | Node 22+ (`node --test`) | `ai-ci.yml` |
| Extractor | `ai-document-extractor/tests` | Python 3.12+ `unittest` | `ai-ci.yml` |
| Script triển khai | `deploy/tests/test_deployment.py`, `deploy/ci-deploy.sh` | Python `unittest`, `bash -n` | `deploy.yml` |

## 2. Lệnh chạy

Lệnh mặc định không cần MySQL, giao diện hay máy AI:

```powershell
mvn -B -ntp test
```

Chạy một lớp test:

```powershell
mvn -B -ntp -pl server -am test "-Dtest=AuthServiceTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

Các bộ test ngoài Maven:

```powershell
node n8n/tools/validate-workflows.mjs
node --test n8n/tests/chat.test.mjs n8n/tests/ingest.test.mjs n8n/tests/learn.test.mjs n8n/tests/insight.test.mjs
cd ai-document-extractor; python -m unittest discover -s tests -v; cd ..
python -m unittest discover -s deploy/tests -v
```

Extractor: chạy từ thư mục `ai-document-extractor`. Nếu chạy Python với `-I` thì không import được mã của extractor và 9 test sẽ bị bỏ qua. Test dùng PyMuPDF, python-pptx, openpyxl, Pillow (`requirements.txt`). OCR được giả lập, nên không cần cài Tesseract.

### Cờ bật test (mặc định tắt)

| Cờ | Bật test | Cần gì | Ghi dữ liệu? |
|---|---|---|---|
| `-Dstudyconnect.test.gui=true` | `ServerMenuSmokeTest`, `ServerThemeRenderTest`, `ClientThemeRenderTest` | máy có màn hình (không headless) | không; ảnh lưu ở `*/target/ui-screenshots` |
| `-Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:<cổng>/studyconnect?...` | `RbacMySqlTest`, `ModerationMySqlTest`, `DocumentStatsMySqlTest`, `AiMySqlTest`, `LearningMySqlTest`, `InsightMySqlTest`, `BackupMySqlTest` | MySQL 8 **cục bộ** đã có schema tới V15 | **có**: tài khoản thử `rbt_*`, database tạm `sc_backup_*` (xóa sau test). Dòng `audit_logs`/`security_events` không xóa được do trigger chặn. Test chỉ nhận URL `localhost`/`127.0.0.1` |
| `-Dstudyconnect.test.mysql=true` | `DatabaseReadOnlyTest`, `MilestoneReadOnlyTest` | database mà cấu hình Server trỏ tới (xem mục 3) | không, chỉ đọc |
| `-Dstudyconnect.test.mysql.groups=true` | `GroupFeaturesReadOnlyTest` | như trên | không |
| `-Dstudyconnect.test.e2e=true` | `MySqlWorkflowTest`, `CommittedUploadTest` | như trên; tự mở TCP Server và File Server ở cổng ngẫu nhiên | **có**: tạo tài khoản `qa_*`, bài viết, tin nhắn, tệp trong `server/.integration-backups/qa-files` |

**Không bao giờ bật `mysql`, `mysql.groups`, `e2e` khi cấu hình Server đang trỏ tới database thật.** `server/src/main/resources/database.properties` trỏ tới DB thật (cổng 3308). Nếu không có `server-data/config/server.properties` trong thư mục chạy test (`server/`), các test này sẽ đọc và ghi vào DB thật đó.

## 3. MySQL thử nghiệm cục bộ

Cách đã dùng khi phát triển (MySQL 8.0.44 cài sẵn trên Windows, chạy tiến trình riêng, không đụng dịch vụ MySQL của máy):

1. Tạo `my.ini` riêng: `port=3399`, `bind-address=127.0.0.1`, `datadir=<thư mục nháp>`, `character-set-server=utf8mb4`, `collation-server=utf8mb4_unicode_ci`, `mysqlx=OFF`.
2. Khởi tạo và chạy:

   ```powershell
   & "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqld.exe" --defaults-file=my.ini --initialize-insecure
   & "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqld.exe" --defaults-file=my.ini --console
   ```

3. Tạo database `studyconnect` và nạp `server/src/main/resources/database.sql`. Tệp này đã gồm V10–V15; muốn thử từng migration thì nạp schema cũ rồi chạy `server/src/main/resources/db/V*.sql` theo `docs/DATABASE_MIGRATION.md`.
4. Test chỉ đọc và test E2E dùng cấu hình Server. Để trỏ chúng tới DB thử nghiệm, tạo **tạm** `server/server-data/config/server.properties`:

   ```properties
   db.url=jdbc:mysql://127.0.0.1:3399/studyconnect?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8
   db.username=root
   db.password=
   ```

   Chạy test xong thì xóa `server/server-data` và `server/.integration-backups`.

## 4. Đối chiếu chức năng cũ (spec §44)

| Chức năng | Test tự động | Ghi chú |
|---|---|---|
| Đăng ký, đăng nhập | `AuthServiceTest`, `RbacSocketTest`, `SessionManagerTest`, `MySqlWorkflowTest` (E2E) | gồm khóa tài khoản, giới hạn đăng ký theo địa chỉ |
| Hồ sơ, follow | `MySqlWorkflowTest`, `AvatarServiceTest`, `FileTransferServerTest` | |
| Bài viết, bình luận, like | `MySqlWorkflowTest`, `PostFeedTest`, `TCPServerTest` | |
| Nhắn tin | `MySqlWorkflowTest`, `GroupChatServiceTest`, `GroupChatSocketTest` | |
| Gọi thoại, gọi video | `CallServiceTest`, `AudioRelayServerTest`, `VideoRelayServerTest`, `VideoTransportTest`, `VideoFrameAssemblerTest`, `MediaEncryptionTest`, `MySqlWorkflowTest` | thiết bị âm thanh/camera thật: kiểm tay |
| Nhóm chat, gọi nhóm | `GroupChatServiceTest`, `GroupCallServiceTest`, `GroupCallSocketTest`, `GroupMediaRouterTest`, `GroupMediaClientTest` | |
| Nhóm học tập | `StudyGroupServiceTest`, `StudyGroupSocketTest`, `StudyGroupsPanelTest`, `GroupFeaturesReadOnlyTest` | |
| Thư viện tài liệu | `DocumentServiceTest`, `DocumentTransferHandlerTest`, `DocumentSocketTest`, `DocumentLibraryPanelTest`, `DocumentLibraryControllerTest`, `DocumentTransferClientTest` | |
| Thông báo | `NotificationTextTest`, `MySqlWorkflowTest` (`GET_NOTIFICATIONS`) | |
| Nexora RAG | `AiChatServiceTest`, `NexoraAiSocketTest`, `NexoraConversationSocketTest`, `InternalAiRagFilterTest`, `n8n/tests/chat.test.mjs` | máy AI thật: kiểm tay |
| Quản trị Server | `ServerMenuSmokeTest`, `AdminConsoleServiceTest`, `MilestoneReadOnlyTest`, `DataTablePanelTest`, `UserManagementPanelTest`, `DocumentAdminPanelTest`, `ServerThemeRenderTest` | |
| Truyền tệp | `FileTransferClientTest`, `FileTransferServerTest`, `FileTransferTrackingTest`, `CommittedUploadTest` (E2E), `AiFileUploadHandlerTest` | |
| Kết nối lại, khôi phục phiên | `ConnectionMonitorTest`, `TCPClientProtocolTest`, `MySqlWorkflowTest` | |

## 5. Đối chiếu chức năng mới (spec §45)

| Chức năng | Test |
|---|---|
| RBAC, kiểm quyền | `PermissionServiceTest`, `ActionPermissionsTest`, `RoleManagementServiceTest`, `RbacSocketTest`, `RbacMySqlTest`, `CurrentUserTest` |
| Hạn chế quyền, hết hạn hạn chế | `ModerationServiceTest`, `ModerationMySqlTest`, `CurrentUserTest` |
| Báo cáo vi phạm, kiểm duyệt | `ModerationServiceTest`, `ModerationSocketTest`, `ModerationControllerTest`, `ModeratorCenterPanelTest`, `ModeratorCenterPanelStateTest`, `ReportDialogTest` |
| Xếp hạng tài liệu, quota tải lên | `DocumentStatsServiceTest`, `DocumentStatsMySqlTest`, `DocumentStatsPanelsTest`, `DocumentTransferHandlerTest` |
| OCR, trích xuất tài liệu | `ai-document-extractor/tests` (17, gồm `test_mixed_pdf_without_ocr_warns_about_unread_scanned_pages`), `n8n/tests/ingest.test.mjs`, `AiIndexingServiceTest` (`formatsTheExtractorCannotReadAreNeverSent`: định dạng extractor không đọc như GIF không được gửi đi) |
| AI Chat | `AiChatServiceTest`, `AiGatewayTest`, `NexoraAiSocketTest`, `NexoraConversationSocketTest`, `AiMySqlTest`, `AiAsianPanelTest`, `SafeMarkdownTest`, `MathTextTest` |
| Phân quyền RAG | `InternalAiRagFilterTest`, `InternalAiHttpServerTest`, `AiRequestGrantsTest`, `n8n/tests/chat.test.mjs` |
| Tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý | `LearningServiceTest`, `LearningContentValidatorTest`, `SpacedRepetitionTest`, `LearningSocketTest`, `LearningMySqlTest`, `LearningControllerTest`, `LearningPanelsTest`, `n8n/tests/learn.test.mjs` |
| AI kiểm duyệt và bảo mật | `InsightServiceTest`, `InsightValidatorTest`, `SecuritySignalsTest`, `ModerationAiSocketTest`, `InsightMySqlTest`, `SecretRedactorTest`, `n8n/tests/insight.test.mjs` |
| Sao lưu, khôi phục | `BackupServiceTest`, `BackupMySqlTest` (sao lưu schema thật rồi khôi phục sang database khác), `BackupToolTest`, `SqlScriptReaderTest`, `MaintenanceRouterTest` |
| Giới hạn tần suất | `LoginRateLimiterTest`, `ConnectionGuardTest`, `SecurityEventThrottleTest`, `AiGatewayTest` (giới hạn hàng đợi) |
| Sự kiện bảo mật, nhật ký kiểm toán | `SecuritySignalsTest`, `SecurityEventThrottleTest`, `RbacMySqlTest` (ghi audit khi đăng nhập quản trị; `auditLogRejectsUpdateAndDeleteAtTheDatabase`: database chặn sửa/xóa), `SecretRedactorTest`, `ServerLogTest` |
| TLS, mã hóa media | `ServerTlsTest`, `ClientTlsTest`, `MediaEncryptionTest`, `GroupCallServiceTest`, `deploy/tests` (`test_ping_retries_over_tls_when_the_server_requires_it`: health check triển khai chạy được với `server.tls.mode=required`) |
| Giao diện, Sáng/Tối | `DesignTokensTest`, `ThemeHtmlTest`, `HardcodedColorGuardTest` (Client, Server), `ServerThemeRenderTest`, `ClientThemeRenderTest` |

### Tình huống lỗi

| Tình huống | Test |
|---|---|
| Token hết hạn hoặc bị thu hồi | `SessionManagerTest.expiresAtDeadlineWithoutExtendingOnRead`, `TCPServerTest.revokedTokenCannotReadPostsThroughTcp`, `RbacSocketTest.missingPermissionIsForbiddenAndBadTokensAreUnauthorized` |
| Không có quyền | `RbacSocketTest`, `ActionPermissionsTest`, `InsightServiceTest.permissionsAndPreconditionsAreChecked`, `LearningServiceTest.refusesSourcesTheUserCannotUse` |
| Tệp không hợp lệ | `AiFileUploadHandlerTest.rejectsDisguisedOrUnsupportedFilesAndCleansUp`, `DocumentTransferHandlerTest.uploadInspectionRejectsMacrosZipBombsAndFakeExtensions`, extractor `test_fake_image`, `test_broken_pdf` |
| Tệp quá lớn | `DocumentTransferHandlerTest.rejectsWrongContentForeignGroupsAndOversizeWithoutLeavingFiles`, `FrameDataTest.rejectsOversizedLengthWhenReading`, `GroupMediaRouterTest` (gói tin quá cỡ) |
| Ollama hoặc n8n không hoạt động | `AiGatewayTest.circuitBreakerFailsFastAfterRepeatedOutages`, `AiAsianPanelTest.lateQueuedReplyDoesNotUndoAFinishedAnswer` (job lỗi ngay khi bị ngắt mạch, phản hồi chờ đến sau), `AiChatServiceTest.workflowErrorsBecomeFailedAnswersWithClearMessages`, `AiHealthMonitorTest`, `NexoraAiSocketTest.limitsConcurrentQuestionsPerUserAndReportsBackendErrors` |
| Qdrant không hoạt động | `AiIndexingServiceTest.failedIndexingIsRecordedAndBackfillRetriesIt`, `AiHealthMonitorTest`, n8n `collect-candidates` (lỗi embedding là lỗi tạm thời) |
| Extractor không hoạt động | n8n `read-pages: lỗi extractor tách 503/422`, `read-extraction` |
| Database mất kết nối | `AuthServiceTest.databaseFailureAfterSessionCreationRemovesThatSession`, `failedDatabaseUpdateDoesNotRevokeValidSessions` |
| AI trả JSON sai cấu trúc | `InsightValidatorTest`, `LearningContentValidatorTest`, `InsightServiceTest.parseSignalsToleratesBrokenJson`, n8n `generate/collect` |
| AI quá thời gian | `AiChatServiceTest` (TIMEOUT thử lại một lần rồi báo lỗi rõ ràng), n8n "workflow … có timeout" |
| Người dùng hủy yêu cầu | `AiChatServiceTest.cancelStopsAPendingAnswer`, `AiGatewayTest.cancelsQueuedAndRunningJobsExactlyOnce`, `LearningServiceTest.cancellingAPendingRequestClosesItsRecord`, `DocumentTransferClientTest` (hủy tải về) |
| Truy cập dữ liệu người khác | `AiChatServiceTest.conversationsArePrivateToTheirOwner`, `GroupChatServiceTest.outsiderCannotReadSendOrViewByGuessingGroupId`, `StudyGroupServiceTest.privateGroupsAreHiddenFromOutsidersAndOnlyJoinableByInvite`, `InternalAiHttpServerTest.privateAiFilesNeedTheMatchingGrant`, `NexoraAiSocketTest.attachmentsAreRoutedByTypeAndOwnershipIsChecked` |

## 6. Lần chạy gần nhất (20/12/2026, Giai đoạn 9)

Máy phát triển Windows 11, JDK 17.0.12, Maven 3.9.15, Node 24.14, Python 3.13.9, MySQL 8.0.44 thử nghiệm ở `127.0.0.1:3399` (không phải DB thật).

| Lệnh | Kết quả |
|---|---|
| `mvn -B -ntp clean test -Dstudyconnect.test.gui=true -Dstudyconnect.test.mysql.rbac.url=…3399…` | **BUILD SUCCESS**. Client 149/149. Server 352 test: 343 đạt, 9 bỏ qua (các test của 3 cờ dưới) |
| 9 test còn lại với `-Dstudyconnect.test.e2e=true -Dstudyconnect.test.mysql=true` và `-Dstudyconnect.test.mysql.groups=true`, cấu hình tạm trỏ DB thử nghiệm | **9/9 đạt**: `MySqlWorkflowTest` 1, `CommittedUploadTest` 1, `DatabaseReadOnlyTest` 3, `MilestoneReadOnlyTest` 2, `GroupFeaturesReadOnlyTest` 2. Lần đầu các test này chạy trong đợt nâng cấp |
| `node n8n/tools/validate-workflows.mjs` | 10 tệp workflow hợp lệ |
| `node --test n8n/tests/*.test.mjs` | 45/45 |
| `python -m unittest discover -s tests` (extractor) | 17/17 |
| `python -m unittest discover -s deploy/tests`; `bash -n deploy/ci-deploy.sh` | 15/15; cú pháp hợp lệ |

Tổng cộng 501 test Java (cả 9 test opt-in) cùng 77 test Node/Python đều đạt. Không có test nào được đánh dấu đạt mà không chạy.

Trong các lượt chạy GĐ9 có một lần lỗi: `AiChatServiceTest.retryRegeneratesOnlyTheLatestAnswer` (lỗi đua thời gian giữa
transport giả và lúc đọc trạng thái). Đã tìm nguyên nhân, sửa test và sửa lỗi Client liên quan (`IMPLEMENTATION_PROGRESS.md`,
phần GĐ9). Số liệu trên là của lượt chạy cuối, sau khi sửa.

### Chưa kiểm được và lý do

| Hạng mục | Lý do | Ai làm, khi nào |
|---|---|---|
| Database thật (VPS, cổng 3308) | Chưa được phép đụng; V10–V15 chưa áp dụng | Chủ dự án, theo `docs/DATABASE_MIGRATION.md` |
| Máy AI thật (Ollama Qwen, Qdrant, n8n, extractor qua Tailscale) | Workflow v3 chưa import, biến `NEXORA_*` chưa đặt; test dùng transport giả lập | Chủ dự án, sau khi import workflow 01–08 |
| OCR Tesseract thật, LibreOffice, lớp HTTP FastAPI của extractor | Máy này chưa cài Tesseract/LibreOffice, thiếu `fastapi`/`python-multipart`; phần xử lý (`extractor_core.py`) đã có test | Trên máy AI |
| Nhiều Client trên nhiều máy, micro/camera thật, mạng LAN/VPS | Cần nhiều máy và thiết bị | Nghiệm thu tay |
| TLS bằng chứng chỉ thật giữa hai máy | Chưa có keystore; test dùng chứng chỉ tự tạo trong JVM | Chủ dự án, `docs/SECURITY_GUIDE.md` |
| Sao lưu theo lịch trên VPS, chép ra ngoài máy chủ | Cần cấu hình thư mục và DB kiểm chứng | Chủ dự án, `docs/BACKUP_RESTORE.md` |
| Giao diện trên màn hình 125%/150% thật, trình đọc màn hình | Test chỉ mô phỏng tỉ lệ bằng `flatlaf.uiScale` | Nghiệm thu tay, `docs/UI_GUIDE.md` |
| Client trong CI | Workflow CI hiện chỉ build Common + Server; không thêm để tránh đổi CI khi chưa được duyệt | Tùy chủ dự án |

## 7. Kiểm thử tay đề xuất trước khi phát hành

1. Hai Client trên hai máy:
   - Đăng ký, đăng nhập, bài viết có tệp, like, bình luận, follow, nhắn tin, gọi thoại/video 1–1 và gọi nhóm (kiểm tra mã hóa media với Client v4).
   - Báo cáo một bài viết, xử lý trong Moderator Center, kiểm tra hạn chế quyền có hiệu lực rồi hết hạn.
2. Nexora: hỏi đáp có trích dẫn, hỏi về tài liệu không có quyền (phải bị lọc), hủy giữa chừng, thử lại; tạo tóm tắt, đề trắc nghiệm, bộ thẻ.
3. GUI Server:
   - Sao lưu ngay, khôi phục thử, xem Trung tâm bảo mật, đổi Sáng/Tối.
   - Phân trang/sắp xếp/menu chuột phải ở trang Tài khoản; khóa và mở khóa tài khoản (có hộp xác nhận).
4. Client: đổi Sáng/Tối khi đang mở cuộc gọi và popup thông báo; thu nhỏ cửa sổ tới 1180×720.
