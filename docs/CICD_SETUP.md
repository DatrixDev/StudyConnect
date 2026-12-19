# CI/CD StudyConnect — GitHub Actions → VPS XFCE

Đích: `studyadmin@161.248.4.200:8686`, Ubuntu 24.04, `/opt/studyconnect`, Java 17.
Các lệnh dưới đây dành cho chủ dự án chạy thủ công. Việc thêm các file CI/CD không tự thiết lập VPS.

## 1. Cách hoạt động

- Push `main` đổi `server/**`, `common/**`, root POM hoặc file triển khai sẽ build/test và deploy. Chỉ đổi Client/tài liệu không deploy Server.
- Pull Request chạy build/test nhưng không dùng SSH secrets và không deploy. Có thể chạy thủ công workflow trên `main`.
- Java 17 build Common/Server với profile `deploy-dist`. Chạy unit/socket test và GUI smoke bằng Xvfb **trên runner**, không tạo desktop giả trên VPS. Các test MySQL/E2E ghi dữ liệu không bật và được báo skipped; không có migration runner.
- Release gồm `server.jar`, `lib/*.jar` (có Common) và launcher. `database.properties` được loại khỏi JAR; classpath ưu tiên bản cấu hình giữ riêng trên VPS.
- SSH/SCP dùng đủ năm GitHub Secrets đã tạo, `StrictHostKeyChecking yes`, không dùng mật khẩu hoặc tắt host verification. Archive được kiểm SHA-256 trước giải nén.
- Kiểm tra phiên XFCE, quyền X11, service cũ, listener và DB trước khi stop. Không đạt → workflow lỗi, Server cũ không bị dừng.
- Stop service → đổi symlink `current` nguyên tử → start Admin Swing trong đúng phiên XFCE → `--auto-start` gọi chính luồng Khởi động trên Dashboard.
- Health check: đúng release/PID, PID sở hữu TCP **2006/2007**, UDP **50000/50001**, TCP PING/PONG và JDBC kết nối chỉ đọc. Nếu AI HTTP 8081 của bản cũ đang hoạt động, bản mới cũng phải có listener đó. Không gọi n8n/RAG hoặc gửi yêu cầu AI để kiểm tra.
- Nếu lỗi sau stop, phục hồi symlink release trước, start lại và kiểm tra lại. Workflow vẫn báo failed dù rollback thành công. Nếu rollback cũng lỗi, báo rõ và cần xem journal.
- Không checkout source trên VPS mỗi lần deploy; không đổi MySQL, volumes, upload, config hoặc schema. Release cũ được giữ để rollback, không tự xóa dữ liệu.

## 2. Bố trí thư mục trên VPS

```text
/opt/studyconnect/
  current -> releases/<release-id>
  releases/<release-id>/{server.jar,lib/,deploy/runtime.py,RELEASE}
  incoming/                       # archive/controller nhận từ Actions
  shared/database.properties      # giữ cấu hình DB của VPS, không ở artifact
  shared/server.env               # tùy chọn: secret và biến AI của VPS
  shared/gui-session.json         # do chính phiên XFCE ghi, chmod 600
  shared/deploy.lock
  server-data/                    # đường dẫn cũ, giữ nguyên toàn bộ
```

Working directory luôn là `/opt/studyconnect`, nên `server-data/config/server.properties`, logs và uploads tiếp tục dùng đường dẫn cũ. Không chuyển uploads sang releases. `shared/database.properties` là defaults; cấu hình đã lưu trong `server-data/config/server.properties` và biến `STUDYCONNECT_DB_PASSWORD` vẫn có thứ tự ưu tiên như mã hiện tại.

## 3. Chuẩn bị gói bootstrap trên máy có source mới

Thực hiện trước khi bật deploy tự động lần đầu. Có thể làm mà chưa push workflow. Tại thư mục repo:

```powershell
mvn -B -ntp '-Pisolated-build,deploy-dist' -pl 'common,server' -am verify
python deploy/bundle.py --target .verification-build/server --output .verification-build/studyconnect-bootstrap.tar.gz --revision bootstrap

# Đây là lệnh BẠN chạy, không phải CI tự thiết lập máy:
ssh -p 8686 studyadmin@161.248.4.200 'mkdir -p ~/studyconnect-bootstrap'
scp -P 8686 deploy/runtime.py deploy/studyconnect-admin.service .verification-build/studyconnect-bootstrap.tar.gz studyadmin@161.248.4.200:studyconnect-bootstrap/
```

Chấp nhận host key chỉ sau khi đối chiếu fingerprint với VPS qua nguồn tin cậy. Không thêm `StrictHostKeyChecking=no` vào các lệnh.

## 4. Thiết lập VPS một lần

Đăng nhập SSH bằng `studyadmin` hoặc mở terminal trong XRDP. Các lệnh dưới là Bash trên VPS:

```bash
sudo apt-get update
sudo apt-get install -y python3 x11-utils dbus-user-session
java -version
mvn -version
# /usr/bin/java phải là Java 17. Nếu khác: sudo update-alternatives --config java

# Chỉ cấp quyền cho thư mục triển khai; không chown -R dữ liệu/volumes.
sudo install -d -o studyadmin -g studyadmin /opt/studyconnect
sudo install -d -m 700 -o studyadmin -g studyadmin \
  /opt/studyconnect/shared /opt/studyconnect/incoming /opt/studyconnect/releases

# Chỉ tạo bản config DB ngoài artifact nếu chưa có; KHÔNG ghi đè bản đang dùng.
# Đường dẫn nguồn dưới dành cho VPS đang có source tại /opt/studyconnect.
# Nếu source ở nơi khác, thay bằng file database.properties thực tế của VPS.
if [ ! -e /opt/studyconnect/shared/database.properties ]; then
  test -f /opt/studyconnect/server/src/main/resources/database.properties || {
    echo 'Hãy xác định file database.properties VPS đang sử dụng trước'; exit 1;
  }
  install -m 600 /opt/studyconnect/server/src/main/resources/database.properties \
    /opt/studyconnect/shared/database.properties
fi

# Giữ nguyên server-data/config/server.properties nếu đã tồn tại.
# Kiểm tra trong giao diện Settings của Server trước khi chuyển sang service:
# bind 0.0.0.0 (hoặc 127.0.0.1), TCP 2006, File 2007,
# UDP audio 50000, video 50001, MySQL localhost:3308.
# Nếu cấu hình dùng cổng khác, sửa thủ công có chủ đích; deploy không tự sửa config.

# File này chỉ được tạo rỗng nếu chưa có. Nếu bản cũ có biến môi trường,
# chuyển nguyên các biến đó vào đây trước khi dừng bản cũ.
if [ ! -e /opt/studyconnect/shared/server.env ]; then
  install -m 600 /dev/null /opt/studyconnect/shared/server.env
fi
nano /opt/studyconnect/shared/server.env
```

Định dạng `server.env` là EnvironmentFile của systemd, **không dùng `export`**:

```dotenv
# Điền giá trị thật đang dùng trên VPS; không copy giá trị minh họa vào sản phẩm.
# STUDYCONNECT_DB_PASSWORD=...
# STUDYCONNECT_AI_INTERNAL_SECRET=...
# NEXORA_RAG_URL=...
# NEXORA_RAG_AUTH_VALUE=...
```

Không đưa file này vào GitHub. Nếu trước đây AI đã chạy bằng secret/URL/auth trong môi trường IDE/terminal, phải chuyển đủ sang file này. CI không cấp hay thay AI secret.

Tiếp tục trên VPS:

```bash
mkdir -p ~/.config/systemd/user ~/.config/autostart
install -m 644 ~/studyconnect-bootstrap/studyconnect-admin.service \
  ~/.config/systemd/user/studyconnect-admin.service

release_id="bootstrap-$(date +%Y%m%d-%H%M%S)"
python3 ~/studyconnect-bootstrap/runtime.py unpack \
  --archive /home/studyadmin/studyconnect-bootstrap/studyconnect-bootstrap.tar.gz \
  --release "$release_id"

# Lần đầu phải CHƯA có current. Không dùng ln -sfn đè bản đang quản lý.
test ! -e /opt/studyconnect/current && test ! -L /opt/studyconnect/current && \
  ln -s "/opt/studyconnect/releases/$release_id" /opt/studyconnect/current

cat > ~/.config/autostart/studyconnect-admin.desktop <<'EOF'
[Desktop Entry]
Type=Application
Name=StudyConnect Admin
Exec=/usr/bin/python3 /opt/studyconnect/current/deploy/runtime.py session
OnlyShowIn=XFCE;
Terminal=false
EOF
```

**Bước chuyển tiếp bắt buộc trong đúng desktop:** đăng nhập XRDP với user `studyadmin`, mở **XFCE Terminal**. Giữ lại config/env cũ, dùng nút Dừng rồi đóng Admin cũ đang chạy thủ công; không tắt MySQL, không `pkill java`. Sau đó chạy:

```bash
systemctl --user daemon-reload
python3 /opt/studyconnect/current/deploy/runtime.py session
sleep 5
python3 /opt/studyconnect/current/deploy/runtime.py preflight
python3 /opt/studyconnect/current/deploy/runtime.py health
systemctl --user status studyconnect-admin.service --no-pager
```

`session` xác minh process `xfce4-session` cùng user/DISPLAY và thử X authorization, lưu đúng thông tin rồi start service. Không điền DISPLAY cứng `:0`/`:10` qua SSH và không dùng `xhost +`. Nếu service không healthy, xem journal và sửa cấu hình trước khi bật Actions; bootstrap lần đầu là thao tác thủ công, không có release trước để tự rollback.

Không `systemctl --user enable` service vào default.target: service chỉ start khi đã có XFCE. Autostart sẽ khởi động ở lần đăng nhập XFCE tiếp theo. Có thể đóng cửa sổ kết nối RDP nhưng giữ desktop đang đăng nhập; **đừng Sign out XFCE** khi cần Server hoạt động. Sau reboot VPS cần đăng nhập XFCE/XRDP lại. CI không tự tạo phiên đồ họa.

Unit systemd chỉ cài một lần. Nếu sau này đổi `deploy/studyconnect-admin.service`, chủ dự án cài lại file unit và chạy `systemctl --user daemon-reload`; pipeline chỉ cập nhật release, không tự sửa cấu hình hệ điều hành.

Nếu UFW đang dùng, cho phép đúng cổng mà không reset firewall; bảo đảm cổng SSH có rule trước:

```bash
sudo ufw allow 8686/tcp
sudo ufw allow 2006/tcp
sudo ufw allow 2007/tcp
sudo ufw allow 50000/udp
sudo ufw allow 50001/udp
sudo ufw status
```

Không mở MySQL 3308 ra Internet. Nếu nhà cung cấp VPS có firewall riêng, cho phép cùng các cổng ứng dụng ở đó. Health check trên VPS xác nhận listener/giao thức cục bộ; khả năng truy cập từ Internet còn phụ thuộc firewall/NAT của nhà cung cấp.

## 5. GitHub Secrets và lần deploy đầu

Repo → Settings → Secrets and variables → Actions đã có:

| Secret | Giá trị |
| --- | --- |
| VPS_HOST | `161.248.4.200` |
| VPS_PORT | `8686` |
| VPS_USER | `studyadmin` |
| VPS_SSH_KEY | Private key riêng cho deploy, đủ BEGIN/END và newline |
| VPS_KNOWN_HOSTS | Dòng known_hosts của `[161.248.4.200]:8686` |

Kiểm tra host key bằng console tin cậy trên VPS: `sudo ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub`. Nếu cần lấy dòng bằng `ssh-keyscan -p 8686 161.248.4.200`, đối chiếu fingerprint đó trước khi lưu secret; workflow không tự tin khóa vừa scan.

Sau khi bootstrap và preflight đạt, chủ dự án tự commit/push/merge thay đổi vào `main`. Push này mới kích hoạt workflow. Có thể vào Actions → **Server CI and VPS deployment** → Run workflow → branch `main`.

Nếu workflow bị chạy trước khi VPS được bootstrap, nó sẽ lỗi preflight và không dừng Server thủ công. Thiết lập xong thì Run workflow lại. Nếu không có XFCE hợp lệ, giữ phiên hiện có và thực hiện `session` từ XFCE Terminal; không đổi DISPLAY bằng cách đoán.

## 6. Vận hành và rollback thủ công

Các lệnh này do bạn chạy trên VPS, không thực hiện tự động trong phiên soạn CI/CD:

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DBUS_SESSION_BUS_ADDRESS="unix:path=$XDG_RUNTIME_DIR/bus"
systemctl --user status studyconnect-admin.service --no-pager
journalctl --user -u studyconnect-admin.service -n 100 --no-pager
readlink -f /opt/studyconnect/current
python3 /opt/studyconnect/current/deploy/runtime.py preflight
```

Rollback tự động chỉ đổi code, không khôi phục/ghi đè DB/config/upload. Sau mỗi deploy gọi hiện tại bị ngắt, Client có thể cần kết nối lại; không triển khai giữa cuộc gọi cần giữ liên tục. Thư mục releases/incoming được giữ để chẩn đoán; theo dõi `df -h /opt/studyconnect` và dọn bản cũ thủ công sau khi xác định rõ current/rollback, không xóa `server-data` hoặc Docker volumes.

Nếu rollback cũng lỗi, dùng journal để xử lý phiên XFCE/config, rồi chọn một release còn tốt:

```bash
# Thay RELEASE_CU bằng một tên thật đã xem trong /opt/studyconnect/releases.
# Chỉ thực hiện khi có XFCE hợp lệ và không có deployment đang chạy.
python3 /opt/studyconnect/current/deploy/runtime.py preflight
test -f /opt/studyconnect/releases/RELEASE_CU/server.jar
systemctl --user stop studyconnect-admin.service
ln -s /opt/studyconnect/releases/RELEASE_CU /opt/studyconnect/.manual-current
mv -Tf /opt/studyconnect/.manual-current /opt/studyconnect/current
systemctl --user reset-failed studyconnect-admin.service
systemctl --user start studyconnect-admin.service
python3 /opt/studyconnect/current/deploy/runtime.py health
```

Nếu preflight lỗi vì service đã hỏng, xác nhận phiên bằng `session` trong XFCE Terminal và xem journal trước khi thay release thủ công. Không bỏ qua lỗi GUI để kill Server đang chạy ở nơi khác.

## 7. Giới hạn và kiểm chứng

Không tự chạy migration. Các thay đổi schema tương lai phải được chủ dự án xác nhận và thực hiện riêng trước khi deploy code phụ thuộc schema; health kết nối JDBC không thay thế kiểm thử nghiệp vụ hoặc schema.

Đã thiết kế unit test cho preflight/rollback/packaging. Chưa thể kết luận workflow/SSH/systemd/XRDP trên VPS hoạt động cho tới lần chạy thật do chủ dự án thực hiện. Không có lệnh SSH, deploy, commit hoặc push nào được thực hiện khi tạo các file này.

Kiểm chứng cục bộ: **12 test Python đạt**, `bash -n deploy/ci-deploy.sh` đạt; Common/Server verify với profile runtime và GUI smoke thành công (**54 test phát hiện, 47 đạt, 7 test MySQL/E2E opt-in bỏ qua**). Đã tạo archive từ JAR/dependency thật và kiểm tra loại config DB khỏi JAR. Chưa chạy workflow trên GitHub hoặc service trên Ubuntu VPS.

Tham khảo: [setup-java](https://github.com/actions/setup-java), [Maven runtime dependencies](https://maven.apache.org/plugins/maven-dependency-plugin/copy-dependencies-mojo.html), [systemd user units](https://www.freedesktop.org/software/systemd/man/255/systemd.special.html).
