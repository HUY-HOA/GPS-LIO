# Cấu hình Firebase Cloud Messaging (FCM) cho GPS-LIO

GPS-LIO dùng Firebase **chỉ cho thông báo đẩy về bản cập nhật ứng dụng**. Đăng nhập Google, tài khoản, vị trí, lịch sử và API vẫn do Cloudflare xử lý. Thông báo sự kiện vị trí/geofence tiếp tục đồng bộ qua API và xử lý trong ứng dụng.

## 1. Firebase Project dùng chung

Dùng cùng Firebase project với COC-LIO và AUTU-LIO. Trong project đó đăng ký đủ ba Android App:

| Ứng dụng | Android package name | Topic thông báo cập nhật |
|---|---|---|
| COC-LIO | `com.coc.lio` | `coc-lio-update-notices` |
| AUTU-LIO | `com.autu.lio` | `autu-lio-update-notices` |
| GPS-LIO | `com.gps.lio` | `gps-lio-update-notices` |

Trong Firebase Console: Project Overview → Add app → Android. Đăng ký đúng package name rồi tải `google-services.json` riêng cho từng app. Không cần thêm SHA-1/SHA-256 vào Firebase App chỉ để dùng FCM; SHA-1 của Google OAuth là cấu hình riêng.

## 2. Lấy 4 giá trị cấu hình GPS-LIO

Trong file `google-services.json` của app `com.gps.lio`, lấy:

| GitHub Actions Variable | Trường JSON |
|---|---|
| `FIREBASE_API_KEY` | `client[0].api_key[0].current_key` |
| `FIREBASE_PROJECT_ID` | `project_info.project_id` |
| `FIREBASE_SENDER_ID` | `project_info.project_number` |
| `FIREBASE_APP_ID` | `client[0].client_info.mobilesdk_app_id` |

Kiểm tra `client[0].client_info.android_client_info.package_name` là `com.gps.lio`. Cùng project thì API Key, Project ID và Sender ID dùng chung; App ID riêng theo từng app.

GPS-LIO khởi tạo `FirebaseOptions` trực tiếp từ BuildConfig. Không cần Google Services Gradle plugin và không commit `google-services.json` lên GitHub.

## 3. Thêm GitHub Actions Variables

Mở [GPS-LIO → Settings → Secrets and variables → Actions → Variables](https://github.com/HUY-HOA/GPS-LIO/settings/variables/actions). Tạo bốn **Variables** (không phải Secrets), tên chính xác:

- `FIREBASE_API_KEY`
- `FIREBASE_PROJECT_ID`
- `FIREBASE_SENDER_ID`
- `FIREBASE_APP_ID`

Nhập bốn giá trị lấy từ file JSON của Android App `com.gps.lio`. Workflow phát hành GPS-LIO đã được nối với bốn Variables này.

## 4. Cấp quyền gửi FCM cho Cloudflare Worker

Cloudflare Worker GPS-LIO đã có phần gửi FCM HTTP v1 khi chủ sở hữu công bố bản cập nhật. Để gửi được, cần Service Account JSON:

1. Firebase Console → Project settings → Service accounts → Generate new private key.
2. Giữ file JSON riêng tư. Không commit lên GitHub, không đưa vào APK và không gửi qua chat.
3. Trong Google Cloud Console, bật Firebase Cloud Messaging API và cấp cho Service Account quyền **Firebase Cloud Messaging API Admin** trên đúng Firebase project.
4. Mở Cloudflare Dashboard, chọn Cloudflare account GPS-LIO → Workers & Pages → Worker `gps-lio-api` → Settings → Variables and Secrets.
5. Add → Secret. Tên: `FCM_SERVICE_ACCOUNT_JSON`. Giá trị: toàn bộ JSON Service Account vừa tải. Lưu lại.

Có thể dùng cùng một Service Account JSON cho cả ba Worker nếu cả ba app ở cùng Firebase project. Cần thêm Secret cùng tên trên từng Worker API: `coc-lio-auth-api`, `autu-lio-auth-api` và `gps-lio-api`. Không đặt Secret lên Worker cập nhật tĩnh.

## 5. Kiểm tra

- Android 13 trở lên cần người dùng cấp quyền thông báo.
- Thiết bị cần Google Play services và kết nối Internet.
- GPS-LIO đăng ký topic `gps-lio-update-notices`; chỉ nhận thông báo cập nhật dành cho GPS-LIO.
- Nếu chưa điền 4 GitHub Variables, Android sẽ bỏ qua khởi tạo FCM.
- Nếu Worker chưa có Secret `FCM_SERVICE_ACCOUNT_JSON`, GPS-LIO vẫn có thể công bố phiên bản lên máy chủ nhưng không gửi được push.
- Không cần tạo Firebase Authentication, Firestore, Realtime Database, Storage hoặc Hosting cho chức năng này.

## 6. Google OAuth và ký APK là phần riêng

Việc đăng ký Firebase App không thay thế Google OAuth Android Client. Nếu package ID đã đổi, kiểm tra Android OAuth Client trong Google Cloud Console phải khớp package `com.gps.lio` và SHA-1 của keystore dùng ký APK. Không thay keystore hoặc bốn GitHub Secrets ký APK chỉ vì thêm FCM.

Sau khi bạn hoàn tất Firebase Variables và Cloudflare Secret, có thể kiểm tra tích hợp. Chỉ build APK sau khi nhận đúng lệnh `BUILD APK`.
