# GPS-LIO Cloudflare backend

Backend dự kiến chạy trong tài khoản Cloudflare riêng của GPS-LIO. Không sử dụng Firebase.

## Giới hạn thông báo khi không dùng FCM

Không có Firebase Cloud Messaging hoặc dịch vụ push tương đương. WebSocket chỉ gửi sự kiện đến những phiên đang kết nối; khi Android force-stop hoặc dừng tiến trình ứng dụng, máy chủ không thể tự đánh thức ứng dụng để hiện thông báo. Ứng dụng phải đồng bộ các sự kiện bị lỡ khi kết nối trở lại. Phần Android nhận và hiển thị sự kiện này chưa được tích hợp.

## Thành phần

- Workers: REST API, xác thực Google ID token, phân quyền và kiểm tra quyền chia sẻ.
- D1: tài khoản, thiết bị, quyền chia sẻ, vị trí, vùng địa lý.
- Durable Objects: WebSocket phát vị trí mới tới các người đang có quyền xem.
- R2: chưa bật ở giai đoạn đầu; sẽ dùng cho tệp xuất/backup khi cấu hình bucket.

## Trạng thái

Mã nguồn API nền tảng đã được thêm, nhưng chưa deploy và chưa được kiểm thử tích hợp. Chưa có tài khoản Cloudflare riêng, D1 database ID hoặc Google OAuth client ID thực tế.

## Cài đặt sau khi tạo tài khoản Cloudflare

1. Cài Node.js LTS và chạy npm install trong thư mục cloudflare.
2. Tạo D1 database tên gps-lio-db, lấy database ID và thay giá trị mẫu trong wrangler.jsonc.
3. Tạo Google OAuth Web Client ID và thay biến GOOGLE_CLIENT_ID.
4. Tạo secret phiên đăng nhập bằng lệnh: wrangler secret put SESSION_SECRET.
5. Chạy wrangler d1 migrations apply gps-lio-db --remote.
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
