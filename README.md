# GPS-LIO

Ứng dụng Android theo dõi và chia sẻ vị trí có sự đồng ý của chủ thiết bị.

## Cấu hình đã chốt

- Quản trị ban đầu: `phunghuyhoahkb@gmail.com`
- Package: `com.gps.lio`
- Android tối thiểu: Android 8.0 (API 26)
- Đăng nhập: Google OAuth; tài khoản Google có thể tự đăng ký
- Backend: Cloudflare Workers/D1 riêng cho GPS-LIO; không yêu cầu Firebase SDK, Firebase Cloud Messaging (FCM), Firebase Auth, Firestore hoặc Analytics.
- Worker đã triển khai: `https://gps-lio-api.gps-lio.workers.dev`
- Website miễn phí riêng: `https://gps-lio.gps-lio.workers.dev`
- Chính sách quyền riêng tư: `https://gps-lio.gps-lio.workers.dev/privacy`
- Điều khoản sử dụng: `https://gps-lio.gps-lio.workers.dev/terms`
- Bản đồ: MapLibre Native, style Liberty từ OpenFreeMap; dữ liệu OpenStreetMap và ghi công OSM
- Giao diện bản đồ: sáng/tối
- Theo dõi: do người dùng chủ động bật; có thể chạy nền đến khi người dùng tắt, trong giới hạn Android
- Tần suất: điều chỉnh theo chuyển động và trạng thái đứng yên
- Chia sẻ: vị trí trực tiếp và toàn bộ lịch sử được lưu; bắt buộc chủ thiết bị đồng ý và có thể thu hồi
- Lịch sử: lưu đến khi người dùng xóa; áp dụng hạn mức, sao lưu và cảnh báo dung lượng
- Ngôn ngữ: tiếng Việt
- Thông báo: Android Local Notification hiển thị sự kiện vị trí, geofence và trạng thái thiết bị; WorkManager đồng bộ/kiểm tra API Cloudflare khi có mạng. Chu kỳ định kỳ tối thiểu 15 phút và có thể bị Android/OEM trì hoãn; đây không phải push tức thời. Máy chủ không thể đánh thức ứng dụng đã bị Android force-stop.
- Geofence: bật, bán kính mặc định 200 m và cho phép chỉnh sửa
- Ký APK: dùng chung keystore AILIO với AUTU-LIO và COC-LIO; bốn giá trị bí mật lưu trong GitHub Secrets của từng repository

Giao diện, hướng dẫn quyền, lỗi, trạng thái theo dõi và thông báo do GPS-LIO tạo ra luôn dùng tiếng Việt, không phụ thuộc ngôn ngữ hệ thống. Xem [quy tắc ngôn ngữ mặc định](docs/NGON_NGU_MAC_DINH_VI.md).

## Kiến trúc dự kiến

- Android: Kotlin, Jetpack Compose, MapLibre, SQLite mã hóa hàng đợi GPS bằng Android Keystore, foreground location service.
- API: Cloudflare Workers. Phiên bản cập nhật được lưu trên Cloudflare; ứng dụng tự kiểm tra khi khởi động hoặc khi người dùng yêu cầu. Không cần Service Account hay Firebase Secret.
- Dữ liệu chính: Cloudflare D1.
- Cập nhật vị trí thiết bị được phép: API tổng hợp, làm mới khoảng 30 giây; Durable Objects/WebSocket đã có ở backend nhưng ứng dụng Android chưa nối WebSocket trực tiếp. Sự kiện được lấy qua WorkManager/API và hiển thị bằng Android Local Notification. Không sử dụng FCM hoặc dịch vụ push bên ngoài trong kiến trúc hiện tại; thông báo có thể đến trễ do giới hạn chạy nền của Android.
- Lưu trữ tệp/xuất lịch sử: R2 khi cần.
- CI: GitHub Actions. Không build APK cho đến khi có lệnh chính xác `BUILD APK`.

## Bảo vệ quyền riêng tư

- Không cho quản trị viên bí mật bật theo dõi trên thiết bị khác.
- Mỗi thiết bị phải tự cấp quyền hệ điều hành và chủ sở hữu phải chủ động bật chia sẻ.
- Thu hồi chia sẻ phải ngăn truy cập mới ngay khi máy chủ nhận yêu cầu.
- Không lưu access token, refresh token, khóa ký hoặc API secret trong mã nguồn.

## Trạng thái

Đã có mã nguồn nền Android, API Cloudflare, migration D1 và các màn hình chính. Hàng đợi GPS cục bộ được mã hóa bằng Android Keystore; chủ thiết bị có thể xóa toàn bộ lịch sử từ màn hình Lịch sử; cảnh báo Geofence được chống hiển thị trùng giữa xử lý cục bộ và đồng bộ máy chủ. Cloudflare CI đã kiểm tra TypeScript và Wrangler dry-run thành công; Android Kotlin đã qua compile-only trên GitHub Actions tại các commit trước. Bản sửa xóa lịch sử đã qua compile-only CI tại commit `223dfda3b0ee617568cf769bc8595f4588acaef5`. Worker, SESSION_SECRET và 3 D1 migrations đã triển khai; Google Web Client ID đã cấu hình ở Worker và Android; Android OAuth Client đã được người dùng tạo. Health endpoint đã qua smoke test và Kotlin compile-only thành công. Chưa kiểm thử đăng nhập thực tế trên điện thoại và chưa phát hành APK. Dịch vụ bản đồ công cộng không có cam kết SLA hoặc dung lượng vô hạn.

Hướng dẫn cấu hình bằng tiếng Việt: [docs/HUONG_DAN_CAU_HINH_VI.md](docs/HUONG_DAN_CAU_HINH_VI.md).

## Yêu cầu chủ dự án

Các yêu cầu đã thống nhất, nguyên tắc phát triển và tiêu chí nghiệm thu được theo dõi tại [docs/USER-REQUIREMENTS.md](docs/USER-REQUIREMENTS.md). Đọc tài liệu này trước khi sửa mã nguồn hoặc phát hành.


## Quy chuẩn tài sản hình ảnh dùng chung

GPS-LIO và mọi dự án AILIO phải tuân thủ [Quy chuẩn nguồn tài sản hình ảnh và thương hiệu](https://github.com/HUY-HOA/COC-LIO/blob/main/docs/QUY_CHUAN_NGUON_TAI_SAN_HINH_ANH.md). Chỉ dùng tài sản bên thứ ba từ nguồn chính thức và trong phạm vi quyền sử dụng được cấp; với bản đồ/dữ liệu địa lý phải tuân thủ giấy phép và yêu cầu ghi công của nhà cung cấp.
