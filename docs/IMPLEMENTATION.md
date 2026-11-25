# GPS-LIO - trạng thái triển khai

## Mã nguồn hiện có

- Android Kotlin/Jetpack Compose, package `com.gps.lio`, minSdk 26.
- Đăng nhập Google bằng Credential Manager; phiên đăng nhập mã hóa bằng Android Keystore.
- MapLibre Native + OpenFreeMap Liberty sáng / Dark tối, có ghi công OpenStreetMap.
- Theo dõi vị trí bằng foreground service; người dùng chủ động bật/dừng.
- Lọc tần suất theo di chuyển/đứng yên; GPS ngoại tuyến được lưu trong SQLite và WorkManager đồng bộ khi có mạng.
- Hàng đợi, mã thiết bị và trạng thái vùng địa lý được tách theo tài khoản/thiết bị.
- Backend Cloudflare Worker/D1 cho tài khoản, thiết bị, vị trí, chia sẻ, lịch sử, nhóm, thông báo và Geofence.
- Chia sẻ vị trí yêu cầu người nhận chấp nhận; cả chủ thiết bị và người nhận có thể dừng chia sẻ. Khi thu hồi, chỉ phiên xem của người nhận bị đóng.
- Lịch sử nhiều thiết bị, phân trang; chủ thiết bị có thể xác nhận xóa toàn bộ lịch sử máy chủ; màn hình nhóm.
- OWNER xem được toàn bộ tài khoản, thiết bị, vị trí hiện tại và lịch sử qua quyền quản trị; các chức năng khóa/xóa tài khoản chưa được triển khai.
- Bản đồ cập nhật thiết bị được phép qua endpoint tổng hợp khoảng 30 giây/lần.
- Geofence 50–2000 m, mặc định 200 m; Worker đánh giá các điểm GPS được đồng bộ, lưu trạng thái và tạo thông báo vào/ra vùng. Android chống hiện lặp cùng sự kiện khi nhận tại chỗ rồi nhận lại từ máy chủ.
- Hướng dẫn cấu hình tiếng Việt: `docs/HUONG_DAN_CAU_HINH_VI.md`.

## Kiểm tra tự động

- Cloudflare TypeScript + Wrangler dry-run: đã thành công trên GitHub Actions.
- Android Kotlin `:app:compileDebugKotlin`: đã thành công trên GitHub Actions tại commit mới nhất có sửa mã nguồn `223dfda3b0ee617568cf769bc8595f4588acaef5`.
- Đây chỉ là kiểm tra biên dịch mã Kotlin; KHÔNG chạy `assembleDebug`, không tạo APK. Kiểm tra xóa lịch sử và mã hóa hàng đợi GPS cũng đã qua.
- Workflow Cloudflare đã kiểm tra TypeScript và Wrangler dry-run thành công tại commit `00e13115da3778f265c4fb6a47f6d7597c3ab344`.
- D1 `gps-lio-db` đã được tạo trong Cloudflare account GPS-LIO (APAC) và cả ba migration đã áp dụng thành công.
- Worker đã deploy: `https://gps-lio-api.gps-lio.workers.dev`; `SESSION_SECRET` đã tồn tại; Google Web Client ID đã cấu hình trên Worker và Android; người dùng xác nhận đã tạo Android OAuth Client.
- Health endpoint đã qua smoke test; Android Kotlin compile-only đã thành công. Chưa kiểm thử đăng nhập thực tế trên điện thoại.

## Còn thiếu trước khi phát hành

1. Google Web OAuth Client ID và Worker SESSION_SECRET. Hai GitHub Secrets Cloudflare đã hoạt động; D1 migrations và Worker đã triển khai.
2. Deploy Worker, thêm `SESSION_SECRET`, điền URL Worker vào Android.
3. Kiểm thử end-to-end: đăng nhập, đăng ký thiết bị, gửi GPS, nhận chia sẻ, thu hồi quyền, lịch sử và Geofence.
4. Android chưa kết nối WebSocket trực tiếp; vị trí thiết bị khác trên bản đồ làm mới khoảng 30 giây, không phải real-time từng giây. Durable Object đã gắn phiên theo user để thu hồi đúng người khi bật WebSocket client.
5. Thông báo không dùng FCM; Android lấy thông báo qua WorkManager mỗi khi công việc đồng bộ chạy và sau khi gửi GPS. WorkManager có thể bị trì hoãn; máy chủ không thể đánh thức ứng dụng sau khi Android force-stop.
6. OWNER có quyền xem toàn bộ tài khoản/thiết bị và dữ liệu vị trí; chưa có API khóa/xóa tài khoản. OWNER không thể bật GPS từ xa hoặc ép thiết bị gửi vị trí.
7. Nhóm chỉ gom thành viên/thiết bị; không tự cấp quyền xem vị trí.
8. Chưa hoàn thành xuất dữ liệu, sao lưu/khôi phục, lưu trữ R2 và cảnh báo hạn mức; lưu lịch sử lâu dài không có nghĩa dung lượng miễn phí vô hạn.
9. Workflow ký APK release đã được chỉnh để đọc bốn GitHub Secrets dùng chung `AILIO_...` và xác minh alias `ailio_shared`; chưa chạy build APK.
10. Chưa test thiết bị Android thực; cần kiểm tra quyền vị trí nền, thông báo và tối ưu pin từng hãng.

## Kiến trúc Cloudflare

- Workers: xác thực Google, API, kiểm tra quyền.
- D1: tài khoản, thiết bị, lịch sử, chia sẻ, nhóm, thông báo và vùng.
- Durable Objects: hỗ trợ WebSocket; ứng dụng Android hiện chưa dùng WebSocket trực tiếp.
- R2: dành cho xuất/backup về sau; chưa cấu hình.

## Quyền riêng tư

- OWNER có quyền quản trị được xác thực để xem mọi thiết bị và dữ liệu vị trí; CUSTOMER chỉ xem thiết bị của mình hoặc thiết bị được chia sẻ riêng sau khi chấp nhận.
- Vào nhóm không tạo quyền xem vị trí; chia sẻ riêng vẫn bắt buộc.
- OWNER không thể bí mật bật theo dõi trên thiết bị khác, cấp quyền Android hay ép thiết bị gửi GPS.
- Người sở hữu phải chủ động bật theo dõi và cấp quyền Android.
- Mỗi lời mời chia sẻ phải được người nhận chấp nhận.
- Phiên máy chủ giới hạn 90 ngày tuyệt đối và 30 ngày không hoạt động.
- Mã thiết bị và hàng đợi GPS cục bộ tách theo tài khoản; tọa độ trong hàng đợi được mã hóa bằng Android Keystore.
- Không lưu OAuth secret, SESSION_SECRET, Cloudflare API Token hoặc keystore trong repository.
