# Giao diện StudyConnect — design token, Sáng/Tối, trạng thái, bảng dữ liệu

Tài liệu cho Giai đoạn 8 (spec §36–38). Áp dụng cho Client (Swing) và GUI Server. Giữ phong cách sẵn có của StudyConnect (xanh navy `#073B70`, xanh ngọc `#009B83`, FlatLaf, phông Segoe UI); không đổi thương hiệu.

## 1. Design token dùng chung

- Nơi định nghĩa: `common/src/main/java/com/studyconnect/common/ui/DesignTokens.java`. Client và Server cùng dùng một bảng màu (trước đây GUI Server có bảng màu riêng, lệch vài sắc độ).
- `DesignTokens.color(Token)` trả về `ThemeColor`, một `java.awt.Color` đọc giá trị theo chế độ hiện tại mỗi lần vẽ, giống `SystemColor` của JDK. Vì vậy đổi chế độ chỉ cần vẽ lại, không phải dựng lại màn hình.
- Các hằng cũ vẫn dùng được và trỏ về token:

  | Hằng cũ (`MainTheme`, `AuthTheme`, `ServerTheme`) | Token |
  |---|---|
  | `NAVY` | `HEADING` |
  | `TEAL` | `PRIMARY` |
  | `TEAL_DARK` | `PRIMARY_STRONG` |
  | `MINT` | `PRIMARY_SOFT` |
  | `BACKGROUND`, `TEXT`, `BORDER` | cùng tên |
  | `MUTED` | `TEXT_MUTED` |
  | `SUCCESS`, `DANGER` | cùng tên |

- Ngoài màu còn có token cỡ chữ (`FONT_CAPTION` 12 … `FONT_DISPLAY` 26), khoảng cách (`SPACE_XS` 4 … `SPACE_XXL` 32), bo góc (`RADIUS_S` 8, `RADIUS_M` 12, `RADIUS_COMPONENT` 14, `RADIUS_CARD` 18) và thông số FlatLaf chung (`componentDefaults()`).

### Màu theo ý nghĩa

| Nhóm | Token | Dùng cho |
|---|---|---|
| Nền | `BACKGROUND`, `SURFACE`, `SURFACE_ALT`, `SURFACE_SUNKEN` | nền ứng dụng; thẻ, hộp thoại, popup; vùng nhấn nhẹ; ô nhập, tiêu đề bảng |
| Tương tác | `HOVER`, `SELECTED`, `DIVIDER`, `BORDER`, `BORDER_STRONG` | rê chuột, dòng đang chọn, đường kẻ |
| Chữ | `TEXT`, `TEXT_MUTED`, `HEADING`, `PLACEHOLDER`, `DISABLED` | chữ chính, chữ phụ, tiêu đề, gợi ý, vô hiệu |
| Thương hiệu | `PRIMARY`, `PRIMARY_STRONG`, `PRIMARY_HOVER`, `PRIMARY_SOFT`, `ON_PRIMARY` | nút chính, liên kết, nền nhạt, chữ trên nền xanh ngọc |
| Trạng thái | `SUCCESS`, `WARNING`, `DANGER`, `INFO` (+ `_SOFT` làm nền; `DANGER_SOLID`, `SUCCESS_SOLID` cho nút đặc có chữ trắng) | xem mục 4 |
| Cuộc gọi | `MEDIA_BACKGROUND`, `MEDIA_SURFACE`, `MEDIA_CONTROL`, `ON_MEDIA`, `ON_MEDIA_MUTED`, `MEDIA_ACTIVE`, `MEDIA_ALERT` | khung video (luôn tối ở cả hai chế độ), viền "đang nói", nhãn "mic tắt" |
| Hiệu ứng | `SHADOW`, `SCRIM` | bóng đổ nhẹ, lớp phủ |

### Quy tắc cho View

1. Không viết `new Color(...)`, `Color.WHITE`… hoặc mã hex trong View. Dùng hằng của `MainTheme`/`ServerTheme`.
2. Cần độ trong suốt thì dùng `DesignTokens.alpha(màu, alpha)`. Chỉ gọi trong `paintComponent`/`paintIcon`, vì kết quả là ảnh chụp màu của chế độ lúc gọi.
3. Màu trong chuỗi HTML (`<span style='color:…'>`) lấy bằng `ThemeHtml.css(MainTheme.MUTED)`. Khi đổi chế độ, `ThemeHtml.retint` tự đổi mã màu chữ trong nhãn, nút và tooltip.
4. Ngoại lệ có chủ đích phải ghi `// token-exempt: lý do` trên cùng dòng. Hiện có 3 nhóm:
   - Màu nhận diện loại tệp PDF/Word/Excel… trong `AttachmentCard`.
   - Màu vàng của hình mặt trời trang trí trong `MainFrame`.
   - Màu trong suốt của nút menu Server.
5. Test `HardcodedColorGuardTest` (cả Client và Server) quét mã nguồn và báo lỗi nếu quy tắc 1–4 bị vi phạm.

### Tương phản (WCAG 2.x)

`DesignTokensTest` kiểm tra cả hai chế độ:

| Cặp màu | Ngưỡng tối thiểu |
|---|---|
| Chữ chính, chữ phụ, tiêu đề, liên kết, chữ trạng thái trên các nền | 4.5:1 |
| Chữ trắng trên nút đỏ/xanh lá đặc và nút điều khiển cuộc gọi | 4.5:1 |
| Chữ trắng trên nút xanh ngọc (chữ đậm cỡ lớn) | 3:1 |
| Chữ gợi ý (placeholder) | 3:1 |

Để đạt ngưỡng, ở chế độ Sáng chữ phụ (`#5E6E83`), màu lỗi (`#C8303F`) và màu thành công (`#0B8043`) đậm hơn bản cũ một chút nhưng giữ nguyên tông.

## 2. Chế độ Sáng/Tối

### Client

- Nút mặt trăng/mặt trời trên thanh trên cùng, cạnh chuông thông báo.
- Đổi ngay khi bấm, không phải đăng nhập lại.
- Lựa chọn lưu ở `~/.studyconnect/client-ui.properties` (`ui.theme=light|dark`). Có thể đổi đường dẫn bằng `-Dstudyconnect.ui.settings=...`. Giá trị hỏng thì dùng Sáng.

### GUI Server

- "Cài đặt Server" → "Giao diện" → Sáng/Tối. Áp dụng ngay khi bấm "Lưu cấu hình".
- Lưu ở `server-data/config/server.properties` (`ui.theme`). `ServerConfig.validate` chỉ nhận `light` hoặc `dark`; giá trị lạ trong file cũ được coi là Sáng.

### Cơ chế

`ThemeManager` (Client) và `ServerThemeManager` (Server) thực hiện theo thứ tự:
1. Đặt chế độ cho token.
2. Gán biến FlatLaf: `@background`, `@foreground`, `@accentColor`, màu chọn…
3. Gọi `FlatLightLaf`/`FlatDarkLaf.setup()`.
4. Đặt lại thông số chung.
5. Gọi `FlatLaf.updateUI()`, đổi màu HTML, vẽ lại mọi cửa sổ.

Popup đang ẩn (thông báo, kết quả tìm kiếm) được đăng ký bằng `ThemeManager.track(...)` để cũng đổi theo. Khung trả lời Nexora (`AiMessageView.HtmlView`) dựng lại stylesheet trong `updateUI()`.

## 3. Trạng thái đang tải / trống / lỗi

- Thành phần chung: `common/.../ui/StateView.java`, gồm biểu tượng, tiêu đề, mô tả và nút tùy chọn.
- Các trạng thái: `showLoading`, `showEmpty` (có thể kèm thao tác như "Xóa tìm kiếm và bộ lọc"), `showError(chi tiết, thửLại)` (nút "Thử lại"), `showInfo`.
- Mỗi trạng thái có biểu tượng và tiêu đề riêng, không chỉ khác màu.
- Biểu tượng vẽ bằng Java2D theo token, nên module `common` không cần thư viện SVG.
- Nơi dùng:
  - Bảng chung của GUI Server (`DataTablePanel`): khi chưa có dữ liệu thì trạng thái hiện ở giữa bảng. Nếu đã có dữ liệu mà tải lại lỗi, bảng giữ dữ liệu cũ và báo lỗi ở chân bảng.
  - Bảng tài liệu quản trị.
  - Các trang Client: Bảng xếp hạng, Đóng góp, Thư viện tài liệu, các mục Học tập, Thông báo, Lịch sử cuộc gọi, lịch sử Nexora, bình luận, ba danh sách của Moderator Center.

## 4. Màu trạng thái — ý nghĩa thống nhất

| Ý nghĩa | Token chữ/biểu tượng | Nền nhạt | Ví dụ |
|---|---|---|---|
| Thành công | `SUCCESS` | `SUCCESS_SOFT` | Server đang chạy, sao lưu đã kiểm chứng |
| Cảnh báo | `WARNING` | `WARNING_SOFT` | OCR chưa sẵn sàng, sắp hết hạn |
| Lỗi / nguy hiểm | `DANGER` (nút đặc: `DANGER_SOLID`) | `DANGER_SOFT` | Đã dừng, tải lỗi, xóa, kết thúc cuộc gọi |
| Thông tin | `INFO` | `INFO_SOFT` | Số liệu, ghi chú |
| Vô hiệu hóa | `DISABLED` | — | Nút/chữ không dùng được |

Trạng thái luôn có chữ hoặc biểu tượng đi kèm (ví dụ "● Đã dừng", "Không tải được dữ liệu"), không chỉ dựa vào màu.

## 5. Bảng dữ liệu GUI Server (spec §38)

`DataTablePanel` là bảng của hầu hết các trang quản trị. Trang "Tài khoản" (`UserManagementPanel`) cũng đã chuyển sang dùng nó. Bảng có:
- Tìm kiếm (có nút xóa nhanh) và bộ lọc theo nhóm.
- Sắp xếp theo cột trên toàn bộ dòng đã lọc rồi mới chia trang.
- Phân trang 100 dòng/trang (`setPageSize`). Làm mới giữ trang đang xem.
- Nút "Làm mới". Nút này cũng là "Thử lại" khi tải lỗi.
- Nhấp đúp hoặc Enter để xem chi tiết.
- Menu chuột phải (hoặc Shift+F10): "Xem chi tiết" và các thao tác trên dòng.
  - Mỗi mục đi theo nút tương ứng: nút bị ẩn theo quyền thì không hiện, nút bị vô hiệu thì mục cũng mờ.
  - Thao tác nguy hiểm vẫn qua hộp xác nhận của controller.
- Xuất CSV lấy mọi trang theo thứ tự đang sắp xếp.

Bảng tài liệu quản trị (`DocumentAdminPanel`) phân trang ở database. Bảng này dùng chung menu chuột phải (`RowMenu`) và `StateView`.

Trang "Tài khoản":
- Bộ lọc vai trò lấy từ vai trò hệ thống (USER, MODERATOR, ADMIN, SUPER_ADMIN), thay cho danh sách cũ chỉ có USER/ADMIN.
- Các nút Xem chi tiết / Vai trò / Khóa chỉ bấm được khi đã chọn một tài khoản.
- Ảnh đại diện hiện ra ngay khi tải xong. Trước đây dòng vẫn giữ ảnh mặc định cho đến lần lọc sau.

## 6. Điều hướng Client (spec §37)

Sidebar gồm:
- Bảng tin, Tin nhắn, Nhóm học tập, Tài liệu (thư viện + bảng xếp hạng + đóng góp).
- **Nexora AI**:
  - Thẻ "Trò chuyện": hỏi đáp, đính kèm tài liệu, trạng thái xử lý, hủy/thử lại.
  - Thẻ "Học tập": tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý tài liệu, thống kê học tập. Thẻ này chỉ hiện khi Server bật tính năng.
  - Hai thẻ trước đây là hai mục "AI ASIAN" và "Học tập" riêng.
- Hồ sơ.
- Kiểm duyệt (chỉ hiện khi có quyền).

Thông báo và nút Sáng/Tối nằm trên thanh trên cùng. Không thêm mục "Cài đặt" vì Client chưa có màn hình cài đặt nào khác ngoài chế độ giao diện (spec: không tạo menu dẫn tới màn hình chưa triển khai).

## 7. Kiểm tra kích thước cửa sổ và DPI

### Test giao diện

Chạy với `-Dstudyconnect.test.gui=true`:
- `ServerThemeRenderTest`: vẽ 14 trang GUI Server.
- `ClientThemeRenderTest`: vẽ màn hình đăng nhập và các trang Bảng tin, Tin nhắn, Nhóm học tập, Tài liệu, Nexora AI (hai thẻ), Kiểm duyệt.

Ảnh được vẽ theo tỉ lệ màn hình của máy chạy test (ví dụ 125%), giống khi hiện thật. Cả hai vẽ ở 4 biến thể: Sáng/Tối × (1280×720, tỉ lệ 1.0) và (1920×1080, tỉ lệ 1.5 qua `flatlaf.uiScale`). Ảnh lưu ở `server/target/ui-screenshots` và `client/target/ui-screenshots` (không commit). Test báo lỗi khi:
- Độ sáng trung bình không khớp chế độ.
- Có nhãn hoặc nút bị cắt chữ: chữ rộng hơn chính nó hoặc bị khung cha xén. Nội dung trong vùng cuộn không tính.

### Giới hạn đã biết

- Chữ vẽ tay bằng `drawString` (ví dụ nhãn nút sidebar) không đo được bằng test. Cần xem ảnh chụp.
- Windows có thể giới hạn cửa sổ test bằng kích thước màn hình máy chạy test.
- Màn hình đăng nhập chỉ đo độ sáng nửa phải (biểu mẫu), vì nửa trái là ảnh minh họa thương hiệu luôn sáng.
- Tỉ lệ `flatlaf.uiScale` mô phỏng chữ to hơn. Chưa thử trên màn hình thật ở 125%/150% của Windows.

### Lệnh chạy

```powershell
mvn -B -ntp test "-Dstudyconnect.test.gui=true" "-Dtest=ServerThemeRenderTest,ClientThemeRenderTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
