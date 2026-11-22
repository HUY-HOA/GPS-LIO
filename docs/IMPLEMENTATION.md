# GPS-LIO - trạng thái triển khai

## Đã tạo trong bộ khung đầu tiên

- Dự án Android Kotlin/Jetpack Compose, package com.huyhoa.gpslio, minSdk 26.
- Tích hợp MapLibre Native.
- Bản đồ nền sáng dùng OpenFreeMap Liberty; chế độ tối dùng OpenFreeMap Dark. Cả hai đều lấy dữ liệu OpenStreetMap và hiển thị ghi công.
- Màn hình nền tảng có nút bật/tắt theo dõi.
- Location foreground service với thông báo thường trực; người dùng chủ động bật và dừng.
- Bộ lọc vị trí sơ bộ: nhận nhanh hơn khi di chuyển và giảm tần suất lưu khi đứng yên.
- Workflow build thử chỉ chạy khi được kích hoạt thủ công; chưa có build nào được chạy theo workflow.

## Chưa hoàn thành - không được coi là đã hoạt động

1. Google OAuth và tạo phiên đăng nhập máy chủ.
2. Cloudflare Worker API, D1 schema triển khai và Durable Objects/WebSocket.
3. Đồng bộ vị trí lên máy chủ, hàng đợi ngoại tuyến bền vững, chống trùng và retry.
4. Quản lý tài khoản, thiết bị, nhóm và lời mời.
5. Luồng xin phép chia sẻ, thu hồi chia sẻ và phân quyền xem lịch sử.
6. Geofence với thông báo vào/ra vùng; hiện mới được chốt trong đặc tả.
7. Xuất/xóa lịch sử và cơ chế sao lưu.
8. Chế độ sáng/tối toàn ứng dụng, xử lý vị trí hiện tại và marker thiết bị.
9. Ký release APK bằng keystore riêng của GPS-LIO.
10. Kiểm thử trên Android thật, đặc biệt Android 8-16 và các hãng có giới hạn nền.
11. Thông báo không dùng FCM: chưa có cơ chế push đánh thức ứng dụng đã bị hệ điều hành force-stop; cần hiển thị sự kiện khi kết nối còn hoạt động và đồng bộ lại khi mở ứng dụng.

## Cấu hình Cloudflare dự kiến

Tài nguyên sẽ được tạo trong tài khoản Cloudflare riêng của GPS-LIO: Worker, D1, Durable Objects và R2. Không dùng Firebase Auth, Firebase Database hoặc Firebase Cloud Messaging.

Không lưu bí mật vào repository. Google OAuth client ID, Worker secrets và thông tin ký APK phải được cấu hình qua môi trường hoặc GitHub Secrets sau khi tài khoản và dịch vụ được tạo.
