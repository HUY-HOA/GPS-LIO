# GPS-LIO - trạng thái triển khai

## Đã có mã nguồn trong repository

- Ứng dụng Android Kotlin/Jetpack Compose, package `com.huyhoa.gpslio`, minSdk 26.
- Đăng nhập Google bằng Credential Manager; phiên đăng nhập lưu mã hóa qua Android Keystore.
- MapLibre Native với OpenFreeMap Liberty (sáng) và Dark (tối), có ghi công OpenStreetMap.
- Foreground location service, nút bật/dừng rõ ràng, lọc vị trí theo di chuyển/đứng yên.
- Hàng đợi GPS ngoại tuyến bằng SQLite, tách riêng theo tài khoản, WorkManager gửi lại khi có mạng.
- API Cloudflare Worker và D1 migrations cho tài khoản, thiết bị, điểm GPS, chia sẻ, lịch sử, nhóm, thông báo và Geofence.
- Màn hình thiết bị, chia sẻ có yêu cầu chấp nhận, lịch sử có phân trang, quản lý nhóm, Geofence, danh sách quản trị.
- Cập nhật vị trí được phép trên bản đồ thông qua endpoint tổng hợp, làm mới khoảng 30 giây.
- Cảnh báo vào/ra Geofence trên thiết bị đang theo dõi.
- Workflows GitHub Actions để kiểm tra Cloudflare, biên dịch Kotlin không tạo APK và deploy Cloudflare thủ công.

## Đã kiểm tra

- Cloudflare TypeScript check và Wrangler dry-run đã từng chạy thành công trên GitHub Actions.
- Android compile-only workflow đã được tạo; đang sửa cấu hình Gradle/SDK và xác minh biên dịch Kotlin.
- Chưa chạy bất kỳ workflow nào tạo APK.
- Chưa deploy Worker/D1.

## Chưa hoàn thành hoặc chưa kiểm thử đầu-cuối

1. Cấu hình Google OAuth thật và đăng nhập trên điện thoại.
2. Tạo tài khoản Cloudflare riêng, D1 database, secrets và deploy Worker.
3. Kiểm thử gửi GPS thật lên Cloudflare, đồng bộ khi mất mạng và xác minh phân quyền bằng nhiều tài khoản.
4. Android chưa dùng WebSocket trực tiếp; bản đồ tải vị trí tổng hợp khoảng 30 giây/lần, không phải luồng real-time từng giây.
5. Notification event hiện dùng đồng bộ định kỳ, không có FCM; Android force-stop sẽ ngăn máy chủ đánh thức app.
6. Màn hình quản trị đang đọc danh sách tài khoản/thiết bị; chưa có khóa/mở khóa tài khoản, xóa tài khoản hoặc thay đổi quyền.
7. Nhóm chỉ gom thành viên và thiết bị; không tự động cấp quyền xem vị trí. Chủ thiết bị phải chia sẻ riêng và người nhận chấp nhận.
8. Chưa có xuất dữ liệu, sao lưu/khôi phục hoàn chỉnh, phân vùng lưu trữ cũ hoặc chính sách dọn dữ liệu. Không thể cam kết lưu miễn phí vô hạn.
9. Chưa tạo R2 archive, chưa có giám sát hạn mức/chi phí và rate limiting đầy đủ.
10. Chưa tạo keystore riêng, cấu hình ký release và kiểm thử APK trên thiết bị thật.
11. Cần kiểm thử quyền vị trí nền trên Android 8-16 và các hãng máy có chế độ tiết kiệm pin riêng.

## Kiến trúc Cloudflare

- Workers: xác thực Google, API và phân quyền.
- D1: tài khoản, thiết bị, chia sẻ, lịch sử GPS, nhóm, thông báo và Geofence.
- Durable Objects: WebSocket cho vị trí trực tiếp; cần nối client Android và kiểm thử thêm.
- R2: dự kiến cho tệp xuất/backup; chưa bật.

## Bảo vệ quyền riêng tư

- Không cho quản trị viên bí mật bật theo dõi trên thiết bị khác.
- Mỗi thiết bị phải tự cấp quyền Android và chủ sở hữu phải chủ động bật theo dõi.
- Mỗi lời mời chia sẻ phải được người nhận chấp nhận; chủ thiết bị hoặc người nhận có thể dừng chia sẻ.
- Mã thiết bị và hàng đợi vị trí cục bộ được tách theo tài khoản đăng nhập.
- Không lưu Google token, Worker session secret, API token hoặc khóa ký trong repository.
