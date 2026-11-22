# Hướng dẫn cấu hình GPS-LIO

Tài liệu này dùng cho người thao tác bằng điện thoại. Không gửi mật khẩu, API Token, khóa ký APK hoặc SESSION_SECRET trong cuộc trò chuyện. Không commit bí mật vào GitHub.

## 1. Tạo tài khoản Cloudflare riêng

1. Mở https://dash.cloudflare.com/sign-up và tạo tài khoản riêng GPS-LIO.
2. Xác minh email, đăng nhập.
3. Không cần mua domain để thử Worker; có thể dùng địa chỉ workers.dev.
4. Không cần thêm thẻ để tạo tài khoản, nhưng dịch vụ miễn phí vẫn có hạn mức.

## 2. Tạo cơ sở dữ liệu D1

1. Cloudflare Dashboard > Workers & Pages > D1 SQL Database (có thể nằm trong Storage & databases > D1).
2. Nhấn Create database.
3. Đặt tên chính xác gps-lio-db.
4. Mở cơ sở dữ liệu vừa tạo, sao chép Database ID.

Không cần tự chạy SQL. Workflow triển khai sẽ áp dụng các tệp migration.

## 3. Tạo Google OAuth

1. Mở https://console.cloud.google.com/ và tạo project GPS-LIO.
2. Mở Google Auth Platform hoặc APIs & Services > OAuth consent screen.
3. Đặt tên GPS-LIO, email hỗ trợ. Nếu chọn External / Testing, thêm tài khoản Gmail thử nghiệm vào Test users.
4. Vào Clients hoặc Credentials > Create credentials > OAuth client ID.
5. Tạo loại Web application, tên GPS-LIO Web Login.
6. Sao chép Client ID dạng ....apps.googleusercontent.com. Đây không phải Client Secret.

Không đưa Google Client Secret vào Android hoặc GitHub. Đăng nhập Google không cần Google Maps và không cần bật thanh toán Google Maps.

Sau khi lấy được SHA-1 chứng thư ký Android, tạo thêm OAuth client loại Android với:
- Package name: com.huyhoa.gpslio
- SHA-1: lấy từ chứng thư debug hoặc release tương ứng.

Bản debug và release có thể dùng SHA-1 khác nhau. Khi đổi khóa ký APK, cần cập nhật SHA-1 Android OAuth tương ứng.

## 4. Sửa hai tệp cấu hình GitHub

Mở https://github.com/HUY-HOA/GPS-LIO.

### cloudflare/wrangler.jsonc
Nhấn biểu tượng bút chì và thay:
- REPLACE_WITH_D1_DATABASE_ID bằng Database ID D1.
- REPLACE_WITH_GOOGLE_WEB_CLIENT_ID bằng Web Client ID.

Giữ nguyên tên database gps-lio-db, Worker gps-lio-api và binding LIVE_ROOMS.

### app/src/main/res/values/strings.xml
Thay:
- THAY_BANG_GOOGLE_WEB_CLIENT_ID bằng cùng Web Client ID.
- THAY_SUBDOMAIN bằng subdomain Worker sau khi deploy, không xóa phần .workers.dev.

Ví dụ URL Worker là https://gps-lio-api.abc123.workers.dev thì api_base_url phải có đúng URL đó.

Cách sửa trên điện thoại: mở tệp trên GitHub > biểu tượng bút chì > sửa > Commit changes.

## 5. Tạo Cloudflare API Token

1. Cloudflare Dashboard > ảnh tài khoản > My Profile > API Tokens.
2. Chọn Create Token > Custom token.
3. Đặt tên GPS-LIO GitHub Deploy.
4. Cấp quyền:
   - Account / Workers Scripts / Edit
   - Account / D1 / Edit
5. Giới hạn token trong tài khoản Cloudflare GPS-LIO.
6. Tạo và sao chép token ngay lúc Cloudflare hiển thị. Không gửi token này cho tôi.

Nếu workflow báo thiếu quyền, chỉ cấp bổ sung quyền cụ thể được báo thiếu.

## 6. Thêm GitHub Secrets

Repository > Settings > Secrets and variables > Actions > New repository secret. Tạo hai secret:

| Tên | Giá trị |
|---|---|
| CLOUDFLARE_API_TOKEN | API Token vừa tạo |
| CLOUDFLARE_ACCOUNT_ID | Account ID trong Cloudflare Dashboard |

Không tạo secret GOOGLE_CLIENT_ID. Đây là Client ID công khai và được đặt trong wrangler.jsonc. Không đặt SESSION_SECRET ở GitHub.

## 7. Deploy Worker và đặt SESSION_SECRET

Sau khi hoàn thành bước 2, 4, 5, 6:

1. GitHub > GPS-LIO > Actions.
2. Chọn GPS-LIO Cloudflare deploy.
3. Nhấn Run workflow, chọn main, rồi Run workflow.
4. Chờ Apply D1 migrations và Deploy Worker đều thành công.
5. Cloudflare Dashboard > Workers & Pages > gps-lio-api > Settings > Variables and Secrets.
6. Thêm Secret tên SESSION_SECRET, dùng chuỗi ngẫu nhiên tối thiểu 32 byte (khuyến nghị 64 ký tự hex trở lên). Không gửi giá trị này vào chat.
7. Deploy Worker lại nếu Dashboard yêu cầu để phiên bản mới nhận Secret.
8. Sao chép URL .workers.dev và điền vào api_base_url trong strings.xml.

## 8. Ký APK (làm sau)

GPS-LIO dùng keystore riêng. Khi chuẩn bị phát hành, tạo khóa mới và lưu an toàn, sau đó cấu hình bốn GitHub Secrets:
- GPS_LIO_KEYSTORE_BASE64
- GPS_LIO_KEYSTORE_PASSWORD
- GPS_LIO_KEY_ALIAS
- GPS_LIO_KEY_PASSWORD

Không tải keystore lên repository hoặc gửi khóa/mật khẩu trong chat. Workflow ký release sẽ được hoàn thiện trước khi phát hành APK.

## Giới hạn

- Không dùng Firebase/FCM. Thông báo được kiểm tra theo lịch đồng bộ; khi Android force-stop ứng dụng, ứng dụng không thể được máy chủ đánh thức và sẽ đồng bộ sự kiện khi mở lại.
- Bản đồ OpenFreeMap công khai không cần API key nhưng không cam kết SLA hoặc vô hạn dung lượng.
- Lịch sử lưu đến khi người dùng xóa theo cấu hình, nhưng D1/Cloudflare có hạn mức và có thể phát sinh chi phí nếu vượt miễn phí.
- Android có thể trì hoãn GPS và tác vụ nền do tiết kiệm pin hoặc tùy biến của nhà sản xuất.
- Nhóm chỉ gom thành viên/thiết bị; vào nhóm không tự động cấp quyền xem vị trí. Chủ thiết bị vẫn phải chia sẻ và người nhận phải chấp nhận.

Thứ tự thực hiện: hoàn thành Bước 1-6 trước. Sau đó chạy workflow deploy lần đầu theo Bước 8; khi Worker đã xuất hiện, làm Bước 7 để thêm SESSION_SECRET. Tiếp theo lấy URL Worker cập nhật vào strings.xml và deploy lại nếu cần. Bạn không cần gửi API Token, Account ID, SESSION_SECRET hay khóa ký trong cuộc trò chuyện.

Chưa build APK cho đến khi bạn gửi đúng lệnh BUILD APK.
