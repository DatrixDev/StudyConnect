# Dữ liệu mô phỏng StudyConnect

## Chạy nhanh trên local

Dùng Java 17+, Maven, MySQL đã có schema StudyConnect V1–V15 tương thích. Không tự chạy migration. Công cụ đọc **đúng ServerConfig của môi trường chạy**, bao gồm `server-data/config/server.properties` và `STUDYCONNECT_DB_PASSWORD`; không truyền mật khẩu database qua command line. Chạy từ thư mục gốc dự án. Giữ nguyên cấu hình AI, Docker và đường dẫn lưu trữ.

**Dừng Server và Client trước lần seed đầu**, để backup nhất quán với cấu trúc bảng và không có người dùng đang thao tác. Một lệnh PowerShell sau sẽ build/test rồi tạo dữ liệu:

```powershell
.\deploy\demo.ps1 seed
```

Sau đó mở Server như bình thường, mở Client và đăng nhập bằng một tài khoản demo. Tên hiển thị và tên nhóm có `[Demo]`; email thuộc miền dành riêng `example.invalid`. Không tạo Admin. Schema hiện tại không có cột tiểu sử, vì vậy phong cách người dùng được ghi trong bộ nội dung và danh sách tài khoản, không tự thêm cột.

```powershell
.\deploy\demo.ps1 accounts
.\deploy\demo.ps1 stats
.\deploy\demo.ps1 simulate
```

`simulate` chạy foreground trong terminal riêng. Dừng từ terminal khác:

```powershell
.\deploy\demo.ps1 stop
.\deploy\demo.ps1 log
```

Mật khẩu ngẫu nhiên được hash bằng `PasswordUtils` hiện có. Mật khẩu đăng nhập thử chỉ nằm trong **`server-data/demo/accounts.tsv`**, không in ra console hoặc log. Mở tệp này trên máy của bạn để lấy mật khẩu, không gửi lên GitHub. Cột gồm username, mật khẩu, họ tên, phong cách. Trên Windows hãy giới hạn quyền truy cập thư mục demo cho tài khoản chạy Server bằng Properties → Security. Trên POSIX, file tài khoản/backup được đặt quyền `600`.

Các username mặc định:

| | | | |
|---|---|---|---|
| demo_minh_java | demo_linh_ngonngu | demo_huy_robot | demo_an_python |
| demo_thao_hoibai | demo_khoa_socket | demo_ngoc_sach | demo_nam_cpp |
| demo_mai_nhatngu | demo_phuc_iot | demo_trang_notes | demo_bao_linux |
| demo_vy_testing | demo_tuan_sql | demo_ha_graphics | demo_son_ml |
| demo_yen_english | demo_dat_docker | demo_quynh_tuongtac | demo_long_doan |

## Ubuntu/VPS — chỉ chạy khi chủ dự án quyết định

Không tích hợp vào deploy, startup, systemd hoặc cron. Công cụ không tự SSH hay thao tác VPS.

Tại thư mục chứa source và cấu hình runtime đúng của môi trường:

```bash
bash deploy/demo.sh seed
bash deploy/demo.sh accounts
bash deploy/demo.sh stats
# Khởi động Server bằng cách hiện tại trước lệnh dưới:
bash deploy/demo.sh simulate
# Terminal thứ hai:
bash deploy/demo.sh stop
bash deploy/demo.sh log
```

Nếu VPS dùng layout CI/CD hiện tại (`/opt/studyconnect/current/server.jar`, `current/lib`, `shared`), đăng nhập bằng user đang chạy Server và dùng hàm sau. Nó nhờ systemd đọc đúng `server.env` hiện có, không in secret và không dùng `source` để diễn giải lại mật khẩu bằng shell:

```bash
cd /opt/studyconnect
demo() {
  systemd-run --user --wait --pipe --collect --quiet \
    -p WorkingDirectory=/opt/studyconnect \
    -p EnvironmentFile=/opt/studyconnect/shared/server.env \
    /usr/bin/java -Xmx256m -Dfile.encoding=UTF-8 -Djava.awt.headless=true \
    -cp '/opt/studyconnect/shared:/opt/studyconnect/current/server.jar:/opt/studyconnect/current/lib/*' \
    com.studyconnect.server.demo.DemoCli "$@"
}
# Chỉ thực hiện khi chủ dự án quyết định chạy trên VPS:
systemctl --user stop studyconnect-admin.service
demo seed
demo accounts
demo stats
systemctl --user start studyconnect-admin.service
demo simulate
# Terminal thứ hai: định nghĩa lại hàm demo trên rồi:
demo stop
demo log
# Cleanup: dừng Server/Client trước, xem dry-run rồi xác nhận:
demo cleanup
demo cleanup --confirm --server-stopped
```

Release không cần chứa các script CLI để gọi class này; class và bộ nội dung được đóng trong Server JAR. Số lượng mặc định vẫn hoạt động nếu không có `deploy/demo.properties`; muốn tùy chỉnh dùng `--config /opt/studyconnect/server-data/config/demo.properties` theo cùng quy tắc file cấu hình. Không lấy cấu hình local chép đè lên VPS.

Để chạy lâu, giữ terminal hoặc dùng tmux theo nhu cầu; mặc định Simulator tự dừng sau 8 giờ, tối đa 2.000 lần thử trong một bộ dữ liệu. Không tự chạy lại khi deploy/restart.

## Cấu hình

Sửa `deploy/demo.properties`, hoặc dùng file local riêng:

```powershell
.\deploy\demo.ps1 seed --config server-data/config/demo.properties
```

Mặc định: 20 user/avatar, 80 bài, 30 bài có ảnh, 250 bình luận có trả lời, 500 like, 100 follow, 25 tài liệu, 5 nhóm, 200 tin cá nhân, 100 tin nhóm, 30 lịch sử gọi gồm cá nhân/nhóm, khoảng 100 thông báo từ tương tác thật trong bộ demo.

Giới hạn: 4–20 người, tối đa 500 bài seed, 100 tài liệu seed, 5 nhóm. Like/follow không vượt số cặp có thể có. Seed lần nữa không tạo thêm hoặc tự đổi số lượng; muốn tạo lại với cấu hình khác, cleanup an toàn trước. Các ID thật không bị reset. Tên trùng với user hiện tại làm seed rollback, không nhận nhầm tài khoản theo tiền tố.

`assets.online=true` tìm tài nguyên mở. `false` dùng ảnh Java2D và phiếu tự học TXT nguyên bản, thích hợp kiểm thử offline. Không tạo file rỗng hoặc giả PDF. Các lượng nhỏ tùy chỉnh có thể không đủ tương tác để sinh đủ số thông báo đã yêu cầu; công cụ chỉ tạo thông báo có sự kiện nguồn.

`server.host` tùy chọn là địa chỉ TCP/File Server tương ứng với database đang dùng; mặc định `localhost`. Cổng lấy từ ServerConfig. Không có IP VPS hay mật khẩu viết cứng. Nếu TLS đang bật, dùng TLS và truststore Java chuẩn; không bỏ qua xác minh chứng chỉ/hostname.

`interval.min.seconds=30`, `interval.max.seconds=180`; tương tác đơn giản có trọng số cao hơn bài/tài liệu. Có giới hạn theo ngày cho hoạt động, bài, tài liệu, giới hạn tổng lượt thử, tổng bài/tài liệu, thời lượng chạy. Hạn mức ngày được lưu trong DB, restart không làm mất. Simulator dùng tối đa một TCP và một upload socket, không tạo online giả.

## Kiến trúc và dữ liệu

Package `server/demo` là công cụ quản trị local cùng project, không chạy trong ServerApplication. `DemoCli` gọi Seeder/Simulator/Cleanup. `DemoConfig` đọc số lượng và giới hạn; cấu hình database/storage vẫn do ServerConfig quản lý.

Seeder dùng JDBC transaction để tạo lịch sử lùi ngày; thứ tự khóa ngoại, quyền USER, metadata file, đường dẫn UUID, SHA-256 tuân theo schema/DAO hiện tại. DAO hiện tại tự mở connection riêng, nên seeder không ghép các DAO ấy thành một transaction giả. Lịch sử cuộc gọi chỉ là bản ghi, không mở microphone/camera hoặc gọi thật. Thư viện đếm tài liệu theo uploader bằng truy vấn hiện có, không chỉnh điểm đóng góp giả. Không tạo bản ghi đã lập chỉ mục AI.

Simulator dùng `CLIENT_HELLO`, `LOGIN`, action TCP thật và giao thức upload thật. Nó đi qua RequestRouter → Service → DAO → Server Event hiện có; không tự INSERT hoạt động realtime. Ledger chỉ ghi nhận ID/file phát sinh sau response, bao gồm notification. Chỉ chọn tài khoản/đối tượng đã được ledger nhận diện; nhóm có thành viên thật được loại khỏi danh sách gửi. Phiên Simulator khai báo tên ứng dụng riêng; lúc phát tin nhóm Server lọc lại người nhận theo ledger để chặn gửi tới tài khoản thật kể cả khi membership vừa đổi. Client thường không đi qua bộ lọc này. Luồng tài liệu demo được lọc tại điểm phát event để không kích hoạt indexing AI, còn event cập nhật tài liệu vẫn phát cho Client. Không thay đổi workflow/model/prompt hoặc xử lý tài liệu thật.

CLI tạo riêng 4 bảng khi người quản trị chạy seed: `demo_state`, `demo_records`, `demo_files`, `demo_daily`. Không có migration tự chạy khi mở Server. `demo_records` lưu khóa chính đơn/ghép chính xác và fingerprint nội dung; không nhận quyền sở hữu chỉ bằng username hoặc tác giả. File nguồn, tác giả, giấy phép, checksum, dung lượng nằm trong `demo_files`; thông tin nguồn cũng có trong mô tả tài liệu/nội dung bài đính kèm. Dữ liệu runtime, cache, tài khoản, backup đều Git ignore.

## Nguồn mở, tải file và giới hạn

Tra cứu Wikimedia Commons bằng MediaWiki API `generator=search`, `imageinfo`, `extmetadata`. Chỉ nhận CC BY, CC BY-SA, CC0, Public domain có MIME phù hợp; không coi danh sách sách miễn phí là bằng chứng được phân phối lại. [Tài liệu API metadata của Wikimedia](https://commons.wikimedia.org/wiki/Commons:Machine-readable_data) mô tả các trường giấy phép/tác giả.

Chỉ HTTPS và host cố định trong allowlist, bao gồm host thumbnail `thumb.wikimedia.org` mà Commons API hiện trả về; từ chối userinfo/port lạ, IP nội bộ, loopback, link-local/metadata, private IPv6 và redirect ra ngoài allowlist. Kết nối TLS được ghim vào IP đã kiểm tra, vẫn kiểm tra chứng chỉ với hostname gốc, tránh DNS rebinding. Thử tối đa hai địa chỉ đã kiểm tra khi kết nối lỗi; redirect tối đa 3; timeout kết nối/đọc và giới hạn tổng body. Kết quả tìm kiếm còn phải qua bộ từ khóa chủ đề trên metadata; kết quả không liên quan không được chọn chỉ vì có trong search. Không thực thi file. Không tải executable hoặc office macro.

Ảnh kiểm tra MIME và decoder ImageIO cùng giới hạn pixel; PDF kiểm tra header/EOF; TXT kiểm tra nội dung UTF-8. Mỗi ảnh tối đa min(5MB, giới hạn Server), mỗi tài liệu min(20MB, giới hạn Server). File được copy vào chính storage cấu hình hiện tại và có record attachment/document đầy đủ. Tài nguyên nguồn được cache theo SHA-256 để không tải lại. Nguồn tạm lỗi hoặc giấy phép chưa rõ thì dùng ảnh sơ đồ Java2D/phiếu học tập nguyên bản, ghi rõ nguồn thay thế. Không dùng AI.

Quota mặc định tối đa 250MB gồm cache và file demo đã đăng, không bao gồm backup (backup có thể chứa toàn database hiện tại). Chạy tải tuần tự, tối đa một tác vụ download. Hết quota thì dừng/từ chối thao tác, không tự xóa tài nguyên để nhường chỗ. Có thể kiểm tra provenance trong DB và các JSON cache; các bản backup không tự xóa.

## Cleanup và phục hồi

Trước hết `stop`, đợi Simulator dừng, rồi **dừng Server và các Client**. Xem trước:

```powershell
.\deploy\demo.ps1 cleanup
```

Nếu không có xung đột:

```powershell
.\deploy\demo.ps1 cleanup --confirm --server-stopped
```

Ubuntu tương ứng:

```bash
bash deploy/demo.sh cleanup
bash deploy/demo.sh cleanup --confirm --server-stopped
```

Cleanup backup trước, khóa các record, kiểm tra fingerprint, khóa ngoại và báo cáo/kiểm duyệt dùng tham chiếu đa hình. Có bình luận/like/follow/membership/tin nhắn/tài liệu/báo cáo ngoài ledger tham chiếu demo thì **từ chối toàn bộ**, không cascade xóa dữ liệu thật. File đổi checksum hoặc được record ngoài demo dùng lại cũng chặn xóa. Không có `--force`. Các log audit/security được giữ; FK nullable có thể chuyển thành NULL theo schema sẵn có. Không tự xử lý xung đột bằng cách xóa tương tác của người thật.

Xóa record theo thứ tự ngược trong transaction, không `DROP`, `TRUNCATE`, reset ID, tắt foreign key trên database đang chạy, thay mật khẩu thật hoặc sửa Admin. Sau commit mới dọn đúng file sở hữu đã kiểm checksum. Cache/backup giữ nguyên để tái sử dụng/kiểm tra; chúng vẫn tính vào quota cache. Muốn chuyển môi trường phải giữ ledger DB và storage tương ứng.

Seed/cleanup có journal file, Simulator có journal action. Nếu mất điện/mất kết nối tại commit, không đoán thành công/thất bại rồi xóa file. Kiểm tra trạng thái, dừng mọi hoạt động, dùng:

```powershell
.\deploy\demo.ps1 recover-activity
.\deploy\demo.ps1 recover-files
```

`recover-activity` chỉ nhận các record mới có actor thuộc tài khoản demo và không liên quan người thật; trường hợp nhập nhằng được giữ lại để kiểm tra. Không gửi lại action nên không tạo tin nhắn trùng. `recover-files` chỉ xóa file trong journal, đúng UUID/đường dẫn/hash và không còn được database tham chiếu; file đã commit vẫn được giữ. Nếu seed rollback để lại file tài khoản do commit chưa rõ kết quả, xác minh ledger/backup trước khi tự dọn file tài khoản đó.

Backup SQL lưu ở `server-data/demo/backups`, kèm SHA-256 và số record từng bảng, giữ cả hai trigger bảo vệ audit log hiện có. Snapshot không chứa lệnh DROP hoặc USE database gốc; **chỉ phục hồi vào database rỗng mới** bằng tài khoản quản trị có quyền tạo schema/trigger, không import đè database đang dùng. Nếu database có view/routine/event hoặc trigger tùy chỉnh ngoài schema dự án, công cụ dừng để yêu cầu một quy trình backup đầy đủ phù hợp. MySQL DDL có implicit commit: tạo bảng ledger có thể còn lại khi seed thất bại; dữ liệu nghiệp vụ được transaction bảo vệ. Không tự phục hồi đè database.

## Kiểm thử

`DemoUnitTest`: 80 bài khác nhau, 25 phiếu có nội dung, 20 avatar khác nhau/mở được, cấu hình quota, URL/IP SSRF, MIME sai và fingerprint nội dung.

`DemoMySqlTest` opt-in bắt buộc cổng MySQL thử nghiệm riêng (không 3306/3308), tạo database UUID mới. Kiểm tra toàn bộ lượng mặc định, thời gian/khóa ngoại, seed idempotent, hash file, đăng nhập/TCP, tải ảnh/tài liệu, bảng xếp hạng, nhóm/tin nhắn, từng action Simulator, event thật, bật/tắt, restore backup vào DB mới, cleanup bị chặn bởi dữ liệu thật và cleanup không làm mất user/hash thật. Không khởi động AI services.

Không dùng test này với cổng/database chính. Xem `docs/DEMO_DATA_VERIFICATION.md` để biết kết quả và các phần đã/ chưa kiểm tra thực tế.
