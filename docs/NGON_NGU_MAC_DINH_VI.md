# Quy tắc ngôn ngữ mặc định của GPS-LIO

## Quy định bắt buộc

- Tiếng Việt là ngôn ngữ mặc định của toàn bộ giao diện GPS-LIO, không phụ thuộc ngôn ngữ hệ thống của điện thoại.
- Mọi nội dung do ứng dụng tự hiển thị phải dùng tiếng Việt: đăng nhập, bản đồ, danh sách thiết bị, chia sẻ vị trí, lịch sử, vùng cảnh báo, nhóm, quản trị, cài đặt, trạng thái theo dõi, thông báo nền, hộp thoại, xác nhận, lỗi và hướng dẫn.
- Không hiển thị song ngữ Việt–Anh trong giao diện thông thường.
- Không đưa nguyên văn lỗi tiếng Anh từ Cloudflare Worker, Android, MapLibre hoặc thư viện vào giao diện. Ánh xạ sang thông báo tiếng Việt hoặc dùng thông báo dự phòng tiếng Việt.
- Khi bổ sung tính năng mới, viết mọi chuỗi do ứng dụng sở hữu bằng tiếng Việt ngay từ đầu.

## Nội dung được giữ nguyên

Giữ nguyên GPS-LIO, Google, Android, Cloudflare, MapLibre, OpenStreetMap, tên API, mã lỗi/trạng thái, tọa độ, đơn vị, JSON, tên trường dữ liệu và các khóa giao thức. Có thể thêm giải thích tiếng Việt bên cạnh thuật ngữ kỹ thuật.

## Giới hạn của nền tảng

Màn hình cấp quyền vị trí, thông báo hệ thống, bộ chọn tài khoản Google và bộ chọn hệ thống do Android/Google sở hữu theo ngôn ngữ hệ thống. GPS-LIO không thể ép ngôn ngữ những màn hình đó; phần hướng dẫn, giải thích quyền, trạng thái và thông báo do GPS-LIO tạo ra phải là tiếng Việt.

## Kiểm tra khi thay đổi

Rà bản đồ, thiết bị, chia sẻ, lịch sử, vùng cảnh báo, nhóm, quản trị, đăng nhập, dịch vụ theo dõi nền, thông báo và lỗi API. Chạy biên dịch và kiểm thử nguồn. Chỉ build APK khi người dùng gửi đúng lệnh `BUILD APK`.
