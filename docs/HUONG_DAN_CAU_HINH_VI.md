# Hướng dẫn cấu hình GPS-LIO

Tài liệu này dùng cho người thao tác bằng điện thoại. Không gửi mật khẩu, API Token, khóa ký APK hoặc SESSION_SECRET trong cuộc trò chuyện. Không commit bí mật vào GitHub.

## 1. Tạo tài khoản Cloudflare riêng

1. Mở https://dash.cloudflare.com/sign-up và tạo tài khoản riêng GPS-LIO.
2. Xác minh email, đăng nhập.
3. Không cần mua domain để thử Worker; có thể dùng địa chỉ workers.dev.
4. Không cần thêm thẻ để tạo tài khoản, nhưng dịch vụ miễn phí vẫn có hạn mức.

## 2. Cơ sở dữ liệu D1 đã tạo

D1 `gps-lio-db` đã được tạo trong đúng Cloudflare account GPS-LIO, khu vực APAC.

- Database ID: `0d431d34-4356-4500-a76c-d2ddf51b5c05`
- ID đã được ghi vào `cloudflare/wrangler.jsonc`.
- Không tạo thêm database khác và không cần nhập SQL thủ công. Workflow triển khai sẽ áp dụng các tệp migration.

## 3. Tạo Google OAuth

1. Mở https://console.cloud.google.com/ và tạo project GPS-LIO.
2. Mở Google Auth Platform hoặc APIs & Services > OAuth consent screen.
3. Đặt tên GPS-LIO, email hỗ trợ. Nếu chọn External / Testing, thêm tài khoản Gmail thử nghiệm vào Test users.
4. Vào Clients hoặc Credentials > Create credentials > OAuth client ID.
5. Tạo loại Web application, tên GPS-LIO Web Login.
6. Sao chép Client ID dạng ....apps.googleusercontent.com. Đây không phải Client Secret.

Không đưa Google Client Secret vào Android hoặc GitHub. Đăng nhập Google không cần Google Maps và không cần bật thanh toán Google Maps.

Sau khi lấy được SHA-1 chứng thư ký Android, tạo thêm OAuth client loại Android với:
- Package name: com.gps.lio
- SHA-1: lấy từ chứng thư debug hoặc release tương ứng.

Bản debug và release có thể dùng SHA-1 khác nhau. Khi đổi khóa ký APK, cần cập nhật SHA-1 Android OAuth tương ứng.

## 4. Sửa hai tệp cấu hình GitHub

Mở https://github.com/HUY-HOA/GPS-LIO.

### cloudflare/wrangler.jsonc
Nhấn biểu tượng bút chì và thay:
- Database ID đã được cấu hình sẵn.
- REPLACE_WITH_GOOGLE_WEB_CLIENT_ID bằng Google Web Client ID thật.

Giữ nguyên tên database gps-lio-db, Worker gps-lio-api và binding LIVE_ROOMS.

### app/src/main/res/values/strings.xml
API URL đã được cấu hình sẵn: `https://gps-lio-api.gps-lio.workers.dev`.

Chỉ còn thay `THAY_BANG_GOOGLE_WEB_CLIENT_ID` bằng cùng Google Web Client ID thật.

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

Sau khi hoàn thành bước 3, 4, 5, 6:

1. GitHub > GPS-LIO > Actions.
2. Chọn GPS-LIO Cloudflare deploy.
3. Nhấn Run workflow, chọn main, rồi Run workflow.
4. Chờ Apply D1 migrations và Deploy Worker đều thành công.
5. Cloudflare Dashboard > Workers & Pages > `gps-lio-api` > Settings > Variables and Secrets.
6. Thêm Secret tên SESSION_SECRET, dùng chuỗi ngẫu nhiên tối thiểu 32 byte (khuyến nghị 64 ký tự hex trở lên). Không gửi giá trị này vào chat.
7. Deploy Worker lại nếu Dashboard yêu cầu để phiên bản mới nhận Secret.
8. API URL đã được ghi vào `strings.xml`; không cần sửa lại URL.

## 8. Dùng khóa ký APK chung AILIO

GPS-LIO dùng chung keystore AILIO với AUTU-LIO và COC-LIO theo lựa chọn đã thống nhất. Không tạo thêm keystore riêng cho GPS-LIO.

- Alias đã thống nhất: `ailio_shared`.
- File keystore: `ailio-shared-release.jks` (giữ bản sao lưu an toàn).
- Cùng một keystore và cùng ba mật khẩu phải được dùng cho cả ba repository.
- Không đưa file JKS hoặc mật khẩu vào repository, không gửi chúng trong cuộc trò chuyện.

Trong GitHub > GPS-LIO > Settings > Secrets and variables > Actions, workflow GPS-LIO đã được chỉnh để đọc đúng bốn Secrets chung:

| Tên Secret | Giá trị |
|---|---|
| `AILIO_KEYSTORE_BASE64` | Chuỗi Base64 của file `ailio-shared-release.jks` |
| `AILIO_KEYSTORE_PASSWORD` | Mật khẩu kho khóa |
| `AILIO_KEY_ALIAS` | `ailio_shared` |
| `AILIO_KEY_PASSWORD` | Mật khẩu của khóa |

Bốn Secrets này phải tồn tại trong repository GPS-LIO. GitHub Secrets không tự chia sẻ giữa các repository.

Workflow `GPS-LIO Release APK` chỉ chạy thủ công. Nó giải mã keystore trong runner tạm, xác minh alias, ký APK release rồi tải APK lên Artifact. Không chạy workflow này cho đến khi có lệnh chính xác `BUILD APK`.

Lưu ý: thay khóa ký so với bản APK đã phát hành trước đó có thể khiến Android không cho cập nhật đè. SHA-1 của khóa chung AILIO phải được đăng ký trong Android OAuth Client của GPS-LIO.
## 9. Cấu hình Firebase FCM

GPS-LIO dùng FCM để nhận thông báo đẩy khi có bản cập nhật. Đăng ký Android App `com.gps.lio` trong Firebase Project dùng chung, thêm bốn GitHub Actions Variables và Secret `FCM_SERVICE_ACCOUNT_JSON` cho Worker `gps-lio-api` theo [hướng dẫn FCM chi tiết](FIREBASE-SETUP.md). Không gửi Service Account JSON hoặc API Token qua chat.

## Giới hạn

- Firebase chỉ dùng FCM để đẩy thông báo cập nhật ứng dụng; các thông báo sự kiện vị trí/geofence vẫn đồng bộ qua API/WorkManager. Xem [hướng dẫn cấu hình FCM](FIREBASE-SETUP.md).
- Bản đồ OpenFreeMap công khai không cần API key nhưng không cam kết SLA hoặc vô hạn dung lượng.
- Lịch sử lưu đến khi người dùng xóa theo cấu hình, nhưng D1/Cloudflare có hạn mức và có thể phát sinh chi phí nếu vượt miễn phí.
- Android có thể trì hoãn GPS và tác vụ nền do tiết kiệm pin hoặc tùy biến của nhà sản xuất.
- Nhóm chỉ gom thành viên/thiết bị; vào nhóm không tự động cấp quyền xem vị trí. Chủ thiết bị vẫn phải chia sẻ và người nhận phải chấp nhận.

Thứ tự thực hiện: hoàn thành Bước 3-6 trước. Sau đó chạy workflow deploy theo Bước 7. Worker đã triển khai, URL đã ghi vào `strings.xml`. Thêm SESSION_SECRET ở Bước 7 và cấu hình Google Web Client ID trước khi kiểm thử đăng nhập. Bạn không cần gửi API Token, Account ID, SESSION_SECRET hay khóa ký trong cuộc trò chuyện.

Chưa build APK cho đến khi bạn gửi đúng lệnh BUILD APK.
