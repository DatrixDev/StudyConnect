# Học tập với Nexora (Giai đoạn 5)

Trang **Học tập** của Client gồm năm tab: Tóm tắt, Trắc nghiệm, Thẻ ghi nhớ, Gợi ý tài liệu và Thống kê. Phần tạo nội dung
dùng model Qwen đang chạy trên máy AI, qua 4 workflow n8n v3. Các việc sau đều do Server làm: kiểm tra quyền, chấm điểm, lên
lịch ôn tập và đếm số liệu. Client chỉ gửi lựa chọn của người dùng và hiển thị kết quả.

- Migration: `V14__ai_learning.sql` (xem `docs/DATABASE_MIGRATION.md`).
- Workflow: `n8n/workflows/studyconnect-v3-{summarize-document,generate-quiz,generate-flashcard,recommend-document}.json`.
  Cách import nằm trong `n8n/README.md`, mục "Workflow học tập v3".
- Giao thức: v3, cờ `AI_LEARNING`, sự kiện `LEARNING_UPDATED`.

## Khi nào trang Học tập hiện ra

| Điều kiện | Kết quả |
|---|---|
| Database chưa có V14 | Menu **Học tập** ẩn. Mọi chức năng cũ (Nexora chat, thư viện…) chạy như trước. |
| Có V14, chưa đặt URL workflow nào | Menu hiện. Xem, làm bài, ôn thẻ, tự tạo bộ thẻ và gợi ý theo thống kê vẫn dùng được. Nút tạo bằng AI bị tắt, kèm chú thích biến môi trường còn thiếu. |
| Có V14 và có URL | Bật đúng chức năng có URL. Mỗi loại bật hoặc tắt riêng. |

Server tự nhận ra V14 trong vòng 60 giây sau khi áp dụng, không cần khởi động lại. Client chỉ hiện menu khi Server gửi cờ
`AI_LEARNING`, nên **Client mới chạy với Server cũ không hiện menu này và không có màn hình chết**.

## Cấu hình Server

URL đọc từ biến môi trường trước, rồi tới `server.properties`. Để trống nghĩa là chức năng đó tắt.

| Biến môi trường | Khóa `server.properties` | Workflow |
|---|---|---|
| `NEXORA_SUMMARY_URL` | `ai.summary.url` | `.../webhook/studyconnect/ai/v3/learning/summary` |
| `NEXORA_QUIZ_URL` | `ai.quiz.url` | `.../learning/quiz` |
| `NEXORA_FLASHCARD_URL` | `ai.flashcard.url` | `.../learning/flashcard` |
| `NEXORA_RECOMMEND_URL` | `ai.recommend.url` | `.../learning/recommend` |

| Khóa | Mặc định | Giới hạn | Ý nghĩa |
|---|---|---|---|
| `ai.summary.timeout.seconds` | 1800 | 60–7200 | Thời gian tối đa của một lần tóm tắt (tài liệu dài đọc nhiều lượt) |
| `ai.learning.timeout.seconds` | 600 | 30–3600 | Thời gian tối đa của một lần tạo đề hoặc tạo thẻ |
| `ai.learning.max.concurrent` | 1 | 1–8 | Số yêu cầu học tập chạy cùng lúc. Giữ 1 khi chỉ có một GPU. |
| `ai.learning.queue.capacity` | 16 | 1–200 | Số yêu cầu chờ tối đa. Vượt mức thì yêu cầu mới bị từ chối và báo "đang quá tải". |

- Gợi ý tài liệu có timeout cố định 60 giây.
- Xác thực webhook dùng chung header với chat (`NEXORA_RAG_AUTH_HEADER` / `NEXORA_RAG_AUTH_VALUE`).
- Model dùng chung `NEXORA_CHAT_MODEL`.
- Hạn mức ngày dùng chung với chat (`ai.daily.requests.per.user`, mặc định 200). Mỗi lần tạo tóm tắt, đề hoặc bộ thẻ tính 1 lượt.
  Xem, làm bài, ôn thẻ và gợi ý không tính lượt.

Nếu tăng timeout của Server, hãy tăng cả "Timeout Workflow" trong n8n (mặc định 1780 s cho tóm tắt, 590 s cho đề/thẻ, 55 s cho
gợi ý). Nếu không, n8n sẽ dừng trước Server.

Phần **Dịch vụ** trên GUI Server ghi rõ từng workflow đã cấu hình hay chưa. Trang **Quản lý Nexora AI** hiện thêm các loại việc
`SUMMARY`, `QUIZ`, `FLASHCARD`, `RECOMMEND` trong hàng đợi và lịch sử xử lý.

## Nguồn nội dung và phân quyền

| Nguồn | Tóm tắt | Trắc nghiệm | Thẻ ghi nhớ | Điều kiện |
|---|---|---|---|---|
| Tài liệu thư viện | có | có | có | Người dùng xem được tài liệu đó theo quy tắc thư viện (tài liệu nhóm cần là thành viên; tài liệu bị ẩn bị chặn) |
| Tệp tải lên từ máy | có | có | có | Định dạng như Nexora chat; Server kiểm tra nội dung thật của tệp |
| Tệp đính kèm bài viết / tệp AI | có | có | có | Như Nexora chat (`AiAccess`) |
| Chủ đề tự nhập | — | có | có | Không gửi tài liệu nào; model dùng kiến thức chung |
| Cuộc trò chuyện Nexora | — | có | có | Chỉ cuộc trò chuyện của chính mình |

| Thao tác | Quyền cần có |
|---|---|
| Tóm tắt | `AI_CHAT` |
| Tạo đề | `AI_GENERATE_QUIZ` |
| Tạo thẻ bằng AI | `AI_GENERATE_FLASHCARD` |
| Gợi ý tài liệu | `DOCUMENT_DOWNLOAD` |
| Xem, làm bài, ôn thẻ, tự tạo hoặc sửa bộ thẻ, thống kê | Đăng nhập |

- Mỗi người chỉ thấy và sửa được dữ liệu của chính mình.
- Hạn chế quyền có thời hạn của Giai đoạn 2 (`AI_CHAT`, `AI_GENERATE_QUIZ`, `AI_GENERATE_FLASHCARD`, `DOCUMENT_DOWNLOAD`) chặn
  thao tác tương ứng ở bảng trên. Dữ liệu đã có vẫn xem và học được.
- Workflow chỉ đọc được tài liệu qua **grant ngắn hạn** đúng nguồn đó, cấp cho đúng một yêu cầu.

## Tóm tắt tài liệu

Có 8 kiểu tóm tắt:

- ngắn;
- chi tiết;
- theo chương;
- theo trang;
- ý chính;
- từ khóa;
- công thức;
- đề cương ôn tập.

Ngôn ngữ: Tiếng Việt, English hoặc 日本語.

Workflow đọc **toàn bộ** tài liệu theo từng trang, có OCR cho trang ảnh, rồi xử lý theo độ dài:

- Tài liệu ngắn được viết thành bản tóm tắt ngay.
- Tài liệu dài được chia thành nhiều phần (mỗi phần vừa với `STUDYCONNECT_NUM_CTX` của model). Từng phần được ghi chú, rồi gộp
  ghi chú theo nhóm, rồi mới viết bản cuối. Workflow **không** chỉ lấy vài đoạn RAG.

Mỗi bản tóm tắt ghi rõ phạm vi đã đọc, ví dụ: **"Đã đọc 96/120 trang • 24 phần • 3 trang đọc bằng OCR"**.

- Nếu tài liệu vượt giới hạn đọc (400.000 ký tự) hoặc một phần bị lỗi, bản tóm tắt vẫn được lưu. Kèm theo đó là cảnh báo màu cam
  rằng nội dung chỉ dựa trên phần đã đọc.
- Nếu hơn 20% số phần bị lỗi, yêu cầu thất bại hẳn, không trả về bản tóm tắt thiếu.
- Trang đọc bằng OCR có cảnh báo về khả năng sai chính tả, số liệu hoặc công thức. Bản này **không** cam kết đọc đúng chữ viết tay.

Từ một bản tóm tắt có thể bấm **Tạo đề từ tài liệu này** hoặc **Tạo thẻ ghi nhớ**: hộp thoại mở sẵn với cùng tài liệu.

## Trắc nghiệm

- Mỗi đề có 3–30 câu, 4 lựa chọn mỗi câu. Độ khó: Dễ, Trung bình, Khó hoặc Trộn. Có thể giới hạn khoảng trang và phạm vi (ví dụ
  "chương 2").
- Đề sinh từ nhiều đoạn rải đều trong tài liệu, không dồn vào phần đầu.
- Model trả JSON. Workflow chuẩn hóa trước: đáp án dạng chữ (A–D) được đổi thành số thứ tự, và số trang phải thuộc đoạn đã gửi
  cho model. Sau đó Server kiểm tra lại trước khi lưu:
  - mỗi câu có 2–6 lựa chọn, không trùng nhau;
  - đáp án trỏ đúng một lựa chọn;
  - không trùng câu hỏi;
  - văn bản bị loại ký tự điều khiển và cắt theo giới hạn database.
  Câu hỏng bị loại. Nếu còn dưới một nửa số câu đã yêu cầu, cả yêu cầu thất bại kèm lý do. Giải thích không bắt buộc; câu nào
  model không giải thích thì phần xem lại chỉ hiện đáp án đúng.
- **Kiểm tra:** Server **không gửi đáp án và giải thích** cho tới khi nộp bài. Được đổi lựa chọn trước khi nộp. Server chấm điểm.
- **Luyện tập:** trả lời từng câu thì Server trả ngay đúng/sai kèm giải thích. Câu đã trả lời không đổi được.
- Có các thao tác:
  - thanh tiến độ, bảng số câu để nhảy tới câu bất kỳ;
  - phím 1–6 để chọn đáp án, phím ←/→ để chuyển câu;
  - "Để sau" (bài làm dở lưu ở Server, mở lại bằng **Làm tiếp**);
  - cảnh báo khi nộp mà còn câu chưa trả lời.
- Sau khi nộp có:
  - điểm `x/n (p%)` và thời gian làm bài;
  - danh sách xem lại đáp án, lọc **Chỉ xem câu sai** kèm giải thích;
  - **Làm lại (kiểm tra)** và **Luyện tập**;
  - lịch sử các lần làm, điểm cao nhất.

## Thẻ ghi nhớ

Có hai cách tạo bộ thẻ:

- **Bằng Nexora AI:** từ tài liệu, tệp, chủ đề hoặc cuộc trò chuyện; 3–50 thẻ. Loại thẻ: Chủ đề, Từ vựng, Công thức, Lập trình,
  hoặc tự động theo nguồn.
- **Tự tạo:** tạo bộ thẻ rỗng rồi tự thêm thẻ.

Mặt trước tối đa 500 ký tự, mặt sau tối đa 2.000 ký tự. Thẻ do AI tạo vẫn sửa hoặc xóa được.

Cách học:

- Có ba chế độ: **Ôn thẻ đến hạn**, **Học tất cả**, **Ôn thẻ chưa nhớ**.
- Lật thẻ bằng phím Space hoặc nhấp chuột, rồi tự đánh giá: phím **1 = Chưa nhớ**, **2 = Đã nhớ**. Mỗi lần đánh giá được Server
  ghi lại ngay, nên tiến độ không mất khi tắt máy.

Lịch ôn (Server tính, biến thể đơn giản của SM-2):

- **Đã nhớ:** lần đầu ôn lại sau 1 ngày, lần hai sau 3 ngày. Sau đó khoảng cách nhân với hệ số dễ: bắt đầu 2,5, giảm 0,15 mỗi
  lần quên, thấp nhất 1,3, tối đa 365 ngày.
- **Chưa nhớ:** ôn lại sau 10 phút, ngay trong buổi học.
- Thẻ có khoảng cách ôn từ 21 ngày trở lên được tính là **đã thuộc**.

## Gợi ý tài liệu

- **Phần thống kê** tính bằng SQL trên thư viện, đúng quy tắc hiển thị. Tiêu chí: cùng môn với tài liệu đã xem/tải, khớp chủ đề
  quan tâm, được tải nhiều, mới đăng. Phần này không dùng AI.
- **Phần nội dung tương tự** dùng workflow gợi ý: embedding của hồ sơ quan tâm, tìm trong Qdrant. Phần này chạy nền:
  - Lần đầu hiện "Đang tìm thêm…".
  - Server gửi `LEARNING_UPDATED` khi xong; tab tự tải lại nếu đang mở.
  - Kết quả lưu trong bộ nhớ 30 phút.
  - Nếu máy AI không sẵn sàng, chỉ dùng phần thống kê và ghi rõ trên màn hình.
- **Lịch sử xem/tải chỉ được dùng khi người dùng bật ô "Dùng tài liệu tôi đã xem/tải…"** (mặc định tắt). Khi tắt, hồ sơ gửi đi
  chỉ gồm chủ đề người dùng tự nhập.
- Mọi tài liệu gợi ý đều được kiểm tra lại quyền xem ở Server. Không gợi ý tài liệu của chính mình hoặc tài liệu đã xem/tải.
  Mỗi gợi ý có lý do cụ thể.
- Từ một gợi ý có thể **Xem trước** hoặc **Học với Nexora** (tóm tắt, tạo đề, tạo thẻ).

## Thống kê

Số liệu do Server đếm, không ước lượng bằng AI:

- ngày học liên tiếp;
- lượt ôn thẻ và tỉ lệ nhớ đúng trong 7 ngày;
- số thẻ đến hạn;
- số đề và số lần nộp bài;
- điểm trung bình và điểm cao nhất (hiện "--" khi chưa nộp bài nào);
- số bộ thẻ, số thẻ và số thẻ đã thuộc;
- số bản tóm tắt;
- biểu đồ 7 ngày gồm lượt ôn, số lần nhớ đúng và số bài trắc nghiệm.

## Lối vào khác

- Thư viện tài liệu (cả tab Tài liệu của nhóm): nút **Học với Nexora** trên tài liệu đang hiển thị.
- Nexora AI: menu chuột phải của một cuộc trò chuyện có **Tạo thẻ ghi nhớ / Tạo đề trắc nghiệm từ cuộc trò chuyện**.
- Các lối vào này chỉ hiện khi Server có tính năng học tập.

## Hủy, lỗi và khởi động lại

- Yêu cầu đang chờ hoặc đang chạy có nút **Hủy**. Server hủy cả lời gọi HTTP tới n8n.
- Lỗi cấu hình (model sai tên, grant hết hạn, nguồn không còn quyền) báo ngay, không thử lại. Lỗi tạm thời (máy AI quá tải,
  503) được thử lại có giới hạn.
- Khi Server khởi động lại, các yêu cầu còn dở được đánh dấu **Thất bại** với lý do "Server khởi động lại khi đang xử lý".
  Người dùng tạo lại được. Lượt đã dùng cho yêu cầu dở **không** được hoàn lại, giống Nexora chat.

## Triển khai và nghiệm thu (chủ dự án)

1. Sao lưu rồi áp dụng V14 sau V13 (`docs/DATABASE_MIGRATION.md`).
2. Import 4 workflow học tập vào n8n, gán credential, kích hoạt (`n8n/README.md`). Không cần tắt workflow đang chạy.
3. Đặt `NEXORA_SUMMARY_URL`, `NEXORA_QUIZ_URL`, `NEXORA_FLASHCARD_URL`, `NEXORA_RECOMMEND_URL` trên VPS, rồi khởi động lại Server.
4. Kiểm tra bằng tay:
   - tóm tắt một PDF dài (trên 50 trang) và một ảnh chụp bài giảng: phạm vi đã đọc phải đúng số trang;
   - tạo đề 10 câu, làm chế độ Kiểm tra, nộp bài: đáp án chỉ hiện sau khi nộp;
   - tạo bộ thẻ từ một cuộc trò chuyện và ôn vài thẻ, sau đó đăng xuất và đăng nhập lại: lịch ôn phải được giữ;
   - tài khoản không có quyền xem một tài liệu nhóm: tài liệu đó không được gợi ý, và chọn nguồn đó thì bị từ chối;
   - bật/tắt "dùng lịch sử" rồi xem lý do gợi ý thay đổi.
