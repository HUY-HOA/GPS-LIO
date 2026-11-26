# GPS-LIO Cloudflare backend

Backend chạy trong Cloudflare account riêng của GPS-LIO. Không sử dụng Firebase. D1 `gps-lio-db` đã được tạo ở khu vực APAC; ID được lưu trong `wrangler.jsonc`.

## Đồng bộ thông báo nền không dùng FCM

Cloudflare Worker lưu sự kiện trong D1 theo đúng người nhận; GET /notifications chỉ trả về thông báo của phiên hiện tại và POST /notifications/:id/read chỉ đánh dấu đã đọc của chính tài khoản đó. OWNER có thể gửi thông báo CUSTOMER qua POST /admin/notifications; công bố bản cập nhật qua POST /admin/app-update-policy cũng tự tạo thông báo.\n\nAndroid dùng WorkManager khi có mạng, kiểm tra một lần sau khi đăng nhập và định kỳ tối thiểu 15 phút; NotificationCompat/Android NotificationManager hiển thị thông báo cục bộ. Trên Android 13+, người dùng cần cấp quyền POST_NOTIFICATIONS. Khi quyền chưa có, thông báo vẫn nằm trên D1 để đồng bộ sau. Đây là polling, không phải push tức thời: Android Doze, tối ưu pin, chính sách OEM, mất mạng hoặc force-stop có thể trì hoãn hay ngừng kiểm tra; máy chủ không thể tự đánh thức ứng dụng đã bị force-stop. Không sử dụng Firebase/FCM hay dịch vụ push ngoài.

## Phân quyền chủ sở hữu theo Google ID

- Chuẩn chung của cả ba ứng dụng là secret `OWNER_GOOGLE_SUB`, đối chiếu chính xác Google ID (`sub`); email không được dùng để cấp quyền OWNER.
- Worker chỉ đọc secret `OWNER_GOOGLE_SUB`; không còn hỗ trợ bí danh hoặc secret `ADMIN_GOOGLE_SUB`.
- Cả ba ứng dụng thống nhất vai trò tài khoản trong D1/API là `OWNER` và `CUSTOMER`.
- Migration `0005_owner_customer_roles.sql` chuyển `admin` thành `OWNER`, `user` thành `CUSTOMER`, giữ nguyên ID và toàn bộ tài khoản/dữ liệu liên quan, đồng thời khóa hệ thống chỉ có một `OWNER`.
- Các đường dẫn API và màn hình có chữ `admin` vẫn giữ nguyên vì đó là tên khu vực quản trị, không phải giá trị vai trò. Không xóa tài khoản, thiết bị, nhóm, lượt chia sẻ hay lịch sử vị trí.
- Phiên đăng nhập dùng bearer token ngẫu nhiên; Worker chỉ lưu SHA-256 hash trong D1 `sessions`. Phiên mới có thời hạn tuyệt đối 90 ngày và Worker từ chối phiên không hoạt động quá 30 ngày. Migration `0014_session_timeouts.sql` đặt mốc mới cho các phiên hiện có để tránh đăng xuất đồng loạt khi triển khai. Không cần `SESSION_SECRET` hoặc JWT ký bằng secret riêng.

## Thành phần

- Workers: REST API, xác thực Google ID token, phân quyền và kiểm tra quyền chia sẻ.
- D1: tài khoản (Gmail, tên hiển thị, ảnh hồ sơ Google), thiết bị, quyền chia sẻ, vị trí, vùng địa lý.
- Durable Objects: WebSocket phát vị trí mới tới các người đang có quyền xem.
- R2: chưa bật ở giai đoạn đầu; sẽ dùng cho tệp xuất/backup khi cấu hình bucket.

## Trạng thái

Mã nguồn API nền tảng đã được thêm; Cloudflare TypeScript và Wrangler dry-run đã qua CI trên các commit gần nhất có thay đổi backend. D1 `gps-lio-db` đã được tạo trong đúng account GPS-LIO (APAC). Worker `https://gps-lio-api.gps-lio.workers.dev` đã được deploy thành công; migrations `0001`–`0007` đã áp dụng. Migration `0006_sessions.sql` tạo bảng phiên; `0007_persistent_sessions.sql` chuyển các phiên chưa bị thu hồi sang trạng thái không tự hết hạn. Google OAuth Web Client ID và các GitHub Secrets triển khai Cloudflare đã được cấu hình.

## Cài đặt sau khi tạo tài khoản Cloudflare

1. Cài Node.js LTS và chạy npm install trong thư mục cloudflare.
2. D1 database `gps-lio-db` đã được tạo. Không tạo thêm database khác.
3. Tạo Google OAuth Web Client ID và thay biến `GOOGLE_CLIENT_ID` trong `wrangler.jsonc` तथा `default_web_client_id` trong `strings.xml`.
4. Không tạo `SESSION_SECRET`; phiên đăng nhập dùng token ngẫu nhiên và hash lưu trong D1.
5. Chạy wrangler d1 migrations apply gps-lio-db --remote để áp dụng các migration còn thiếu.
6. Chạy npm run typecheck, sau đó npm run deploy.

Không commit file .dev.vars, API token, session secret, Google client secret hoặc private key.

## API sơ bộ

- POST /auth/google
- GET /me
- GET, POST /devices
- POST /devices/:id/locations
- GET /devices/:id/live
- GET, DELETE /devices/:id/history
- GET, POST /shares
- POST /shares/:id/accept
- DELETE /shares/:id
- GET, POST /geofences
- DELETE /geofences/:id
- GET /live/:deviceId (WebSocket)

Các tuyến đường này vẫn cần kiểm thử bảo mật, giới hạn tốc độ, test phân quyền và tích hợp client Android trước khi dùng dữ liệu thật.
