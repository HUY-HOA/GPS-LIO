# Sổ yêu cầu người dùng — GPS-LIO

**Ngày rà soát:** 26/11/2026  
**Repository:** HUY-HOA/GPS-LIO  
**Mục đích:** Ghi lại yêu cầu sản phẩm, nguyên tắc riêng tư và điều kiện nghiệm thu. Chi tiết kiến trúc/triển khai tiếp tục được duy trì trong README và docs/IMPLEMENTATION.md.

## 1. Quy tắc bắt buộc khi phát triển

1. Đọc sổ này, README.md và docs/IMPLEMENTATION.md trước khi sửa ứng dụng hoặc backend.
2. Quyền riêng tư và quyền chủ thiết bị là yêu cầu cốt lõi; không làm giảm quyền kiểm soát vị trí để tăng tiện lợi quản trị.
3. Không tự ý thêm thu thập vị trí, theo dõi nền, nhóm chia sẻ, quyền quản trị hoặc đồng bộ dữ liệu mà người dùng chưa được thông báo/chấp thuận.
4. Không được coi compile CI là nghiệm thu thiết bị thật.
5. Chỉ build APK khi nhận đúng lệnh viết hoa chính xác: BUILD APK.
6. Không yêu cầu người dùng gửi mật khẩu, token, session secret, keystore hoặc API secret trong chat.

## 2. Sản phẩm và kiến trúc

- GPS-LIO là ứng dụng Android theo dõi/chia sẻ vị trí có sự đồng ý của chủ thiết bị.
- Package: com.gps.lio; minSdk 26.
- Android Kotlin/Jetpack Compose; MapLibre Native; nền bản đồ OpenFreeMap/Liberty; dữ liệu OpenStreetMap phải được ghi công đúng cách.
- Backend riêng dùng Cloudflare Workers/D1; không dùng Firebase Auth, Firestore hoặc Analytics. Dùng Google OAuth để đăng nhập.
- Website thông tin/chính sách/điều khoản và API chạy trên workers.dev theo cấu hình hiện tại.
- Phiên đăng nhập và hàng đợi vị trí cục bộ được bảo vệ bằng Android Keystore; không ghi access/refresh token, SESSION_SECRET, Cloudflare API token hoặc khóa ký vào mã nguồn.
- Bản đồ có giao diện sáng/tối; giao diện do GPS-LIO tạo ra dùng tiếng Việt theo quy tắc hiện tại.

## 3. Quyền vị trí và đồng ý của chủ thiết bị

- Theo dõi vị trí chỉ bắt đầu khi chính người dùng trên thiết bị chủ động bật và cấp quyền Android cần thiết.
- Không có cơ chế để quản trị viên bí mật bật theo dõi, ép thiết bị khác gửi GPS hoặc vượt qua lựa chọn của chủ thiết bị.
- Người dùng phải được giải thích rõ mục đích, trạng thái, quyền vị trí nền và trạng thái chia sẻ; chỉ chạy foreground service khi người dùng đã bật chức năng.
- Người dùng phải có cách dừng theo dõi/thu hồi chia sẻ dễ tìm và có hiệu lực.
- Thu hồi chia sẻ phải ngăn các lần truy cập mới ngay khi máy chủ nhận lệnh. Phiên xem đang mở của người nhận phải bị đóng theo thiết kế hiện hành.
- CUSTOMER chỉ được xem vị trí/lịch sử thiết bị của người khác khi chủ thiết bị đã mời và người nhận đã chấp nhận; việc tham gia nhóm không tự động cấp quyền xem vị trí.
- OWNER là ngoại lệ quản trị được xác thực: có thể xem danh sách, vị trí hiện tại và lịch sử của mọi thiết bị, đồng thời dùng khu vực/API quản trị. Quyền OWNER không cho phép bật GPS, cấp quyền Android, khởi động foreground service hoặc ép thiết bị khác gửi vị trí từ xa.
- Chủ thiết bị và người nhận đều có thể dừng chia sẻ theo quyền được thiết kế.
- Không thu thập hoặc hiển thị dữ liệu ngoài mục đích chức năng; không được mô tả theo dõi chạy nền là không giới hạn khi Android/OEM có thể dừng.

## 4. Bản đồ, thiết bị và đồng bộ vị trí

- Bản đồ hiển thị các thiết bị mà tài khoản hiện tại được quyền xem; tách dữ liệu theo tài khoản và thiết bị.
- Người dùng có thể thấy thiết bị, trạng thái theo dõi và thông tin cập nhật phù hợp; không tự suy ra trạng thái online chính xác nếu dữ liệu đã cũ.
- Tần suất GPS thích ứng theo chuyển động/đứng yên; GPS ngoại tuyến được lưu trong hàng đợi SQLite mã hóa và đồng bộ khi có mạng.
- Backend có endpoint tổng hợp làm mới vị trí các thiết bị được phép khoảng 30 giây/lần theo tài liệu hiện tại; không quảng cáo là real-time từng giây.
- Durable Objects/WebSocket có ở backend nhưng Android hiện chưa kết nối WebSocket trực tiếp; không tuyên bố tính năng WebSocket live đã hoạt động trên app.
- Android có thể trì hoãn WorkManager, GPS nền và thông báo do tiết kiệm pin, quyền bị thu hồi, force-stop hoặc chính sách OEM. Phải nêu rõ các giới hạn này.
- Đồng bộ vị trí khi offline phải giữ hàng đợi an toàn, tránh trùng lặp và không gửi dữ liệu của tài khoản/thiết bị khác.

## 5. Lịch sử vị trí, dữ liệu và xóa

- Có lịch sử nhiều thiết bị, phân trang và chỉ người có quyền mới xem được.
- Lịch sử được lưu theo chính sách đã công bố và có thể bị chủ thiết bị xóa; thao tác xóa toàn bộ lịch sử máy chủ cần xác nhận rõ ràng.
- Hàng đợi GPS cục bộ được mã hóa bằng Android Keystore.
- Khi xóa lịch sử, phải xóa đúng dữ liệu theo yêu cầu đã xác nhận và cập nhật UI/đồng bộ để không hiển thị dữ liệu cũ.
- Không hứa lưu trữ vô hạn hoặc miễn phí vô hạn; D1, R2 và dịch vụ bản đồ có hạn mức/điều kiện riêng.
- Cần bổ sung/hoàn thiện xuất dữ liệu, backup/restore và lưu trữ R2 theo lộ trình; chưa được giới thiệu là đã hoàn thành khi chưa có mã nguồn và kiểm thử.

## 6. Geofence và thông báo

- Geofence bật theo cấu hình người dùng; bán kính mặc định 200 m, có thể chỉnh trong phạm vi 50–2000 m.
- Worker đánh giá GPS đã đồng bộ, lưu trạng thái và phát hiện sự kiện vào/ra vùng.
- Chống thông báo trùng khi một sự kiện được nhận tại thiết bị rồi đồng bộ lại từ máy chủ.
- Thông báo vị trí/geofence phải nêu đúng sự kiện và không tự bịa vị trí/trạng thái.
- WorkManager có thể bị trì hoãn; server không thể đánh thức app sau khi Android force-stop.
- **Quyết định đã chốt ngày 26/11/2026:** dùng Cloudflare Workers/D1 + WorkManager + Android Local Notification; không yêu cầu Firebase hoặc FCM. README hoặc tài liệu cũ còn nhắc FCM phải được đối chiếu và chỉnh cho khớp quyết định cùng mã nguồn thực tế. Không tuyên bố đã gỡ FCM nếu chưa kiểm tra dependency, manifest, service và backend.

## 7. Nhóm, chia sẻ và quản trị

- Nhóm chỉ dùng để tổ chức thành viên/thiết bị; vào nhóm không tự động cấp quyền xem vị trí.
- Quyền chia sẻ vị trí vẫn phải được chủ thiết bị cấp riêng; người nhận phải chấp nhận.
- OWNER có thể xem toàn bộ tài khoản và thiết bị qua các API quản trị; các thao tác quản trị hiện có phải tiếp tục kiểm tra role OWNER ở Worker.
- Không tự thêm API xóa/khóa tài khoản hoặc xóa thiết bị/định vị nếu chưa có quy tắc dữ liệu, xác nhận và kiểm thử riêng. OWNER có thể xem dữ liệu vị trí nhưng không được kích hoạt theo dõi từ xa.
- Danh sách thiết bị/tài khoản phải phân biệt trạng thái cấp quyền với tín hiệu hiện diện; trạng thái AUTU/ứng dụng cũ không được coi là thiết bị đang online.
- Chỉ hiển thị thông tin thiết bị và hoạt động cần thiết; không thu thập IMEI, số sê-ri, MAC, GPS từ một thiết bị khác ngoài việc chủ thiết bị đã bật chức năng GPS-LIO trên chính thiết bị đó.

## 8. Ngôn ngữ và giao diện

- Theo tài liệu hiện tại, tiếng Việt là ngôn ngữ mặc định của giao diện GPS-LIO, không phụ thuộc ngôn ngữ hệ thống.
- Tất cả màn hình app, đăng nhập, bản đồ, thiết bị, chia sẻ, lịch sử, vùng cảnh báo, nhóm, quản trị, cài đặt, trạng thái nền, thông báo và lỗi do app tạo ra phải dùng tiếng Việt.
- Không đưa lỗi tiếng Anh nguyên văn từ Worker, Android hoặc MapLibre vào UI; ánh xạ sang tiếng Việt.
- Các hộp thoại hệ thống Android/Google có thể vẫn theo ngôn ngữ hệ thống.
- Bản đồ hỗ trợ sáng/tối; ưu tiên rõ ràng, gọn và hiển thị trạng thái/quyền chính xác.

## 9. Bảo mật, phát hành và cập nhật

- Google OAuth, Worker và D1 xử lý xác thực/quyền; kiểm tra session và quyền ở server.
- Phiên có giới hạn tuyệt đối 90 ngày và hết hiệu lực sau 30 ngày không hoạt động; Worker kiểm tra hai điều kiện cho mỗi request đã xác thực.
- Không lưu token, SESSION_SECRET, Cloudflare API token, private key hoặc signing secret trong repository hay APK.
- Dùng chung keystore ký AILIO với AUTU-LIO và COC-LIO; không tạo khóa riêng mới hoặc đổi khóa giữa các bản cập nhật.
- Bốn GitHub secrets ký APK phải được cấu hình riêng trong repository: AILIO_KEYSTORE_BASE64, AILIO_KEYSTORE_PASSWORD, AILIO_KEY_ALIAS, AILIO_KEY_PASSWORD.
- Release APK phải được ký bằng cùng chứng thư, kiểm tra chữ ký, tăng versionCode và chỉ phát hành khi build thành công.
- Ứng dụng tự kiểm tra bản cập nhật khi khởi động hoặc khi người dùng chủ động yêu cầu theo cấu hình hiện tại.
- Không phân phối Debug APK như bản cập nhật chính thức; không tuyên bố đã có APK mới nếu chưa có artifact và chữ ký hợp lệ.

## 10. Nghiệm thu thực tế còn phải theo dõi

Theo docs/IMPLEMENTATION.md, các hạng mục còn phải kiểm tra/hoàn thiện gồm:
- Đăng nhập thực tế trên điện thoại, đăng ký thiết bị và kiểm tra session.
- Quy trình bật/dừng theo dõi, cấp/thu hồi quyền vị trí nền và hành vi trên các hãng Android.
- Gửi GPS, hàng đợi offline, đồng bộ, chia sẻ, người nhận chấp nhận và thu hồi.
- Xóa lịch sử toàn bộ và xác nhận không còn dữ liệu hiển thị/được truy cập trái phép.
- Geofence và chống thông báo trùng.
- Rà lại lựa chọn FCM so với WorkManager theo ghi chú mâu thuẫn ở mục 6.
- WebSocket trực tiếp chưa có trên Android; xuất dữ liệu, backup/restore, R2 và hạn mức còn phải hoàn thiện.
- Kiểm tra thiết bị thật về quyền nền, thông báo, pin, force-stop và tối ưu hóa OEM.

## 11. Tài liệu tham chiếu phải đọc

- README.md
- docs/IMPLEMENTATION.md
- docs/HUONG_DAN_CAU_HINH_VI.md
- docs/NGON_NGU_MAC_DINH_VI.md
- docs/AUTOMATION-TOOLKIT.md

**Quy tắc cập nhật sổ:** Mọi yêu cầu mới phải được ghi ở đây cùng tài liệu kỹ thuật liên quan. Trạng thái triển khai phải dựa trên mã nguồn, CI và kiểm thử thiết bị; không đánh dấu hoàn thành chỉ từ việc có màn hình hoặc compile thành công.

## 12. Quyết định kiến trúc thông báo — dùng chung chuẩn không Firebase/FCM

Quyết định ngày 26/11/2026: GPS-LIO dùng Cloudflare Workers + D1 + WorkManager + Android Local Notification làm phương án thông báo mặc định. Không yêu cầu Firebase hoặc FCM.

- Workers cung cấp API sự kiện/thông báo; D1 lưu sự kiện, trạng thái nhận/đã đọc và quyền truy cập tương ứng.
- WorkManager kiểm tra API khi có mạng; Android NotificationManager/NotificationCompat hiển thị thông báo cục bộ. Dùng notification channel phù hợp, quyền POST_NOTIFICATIONS và chống trùng theo event/notification ID.
- Công việc định kỳ WorkManager có chu kỳ tối thiểu 15 phút; Android Doze, tiết kiệm pin và chính sách OEM có thể trì hoãn thêm. Không bảo đảm thông báo máy chủ tức thời hoặc đúng phút.
- Sự kiện geofence có thể được phát hiện cục bộ khi thiết bị có vùng đã lưu và được đồng bộ từ máy chủ khi có mạng. Phải chống thông báo trùng giữa hai đường xử lý.
- Nhắc bật lại theo dõi chỉ hiển thị thông báo yêu cầu người dùng mở ứng dụng và tự bật lại. Không tự khởi động GPS hoặc foreground service nếu người dùng chưa chủ động bật.
- Quyền xem vị trí phải được Worker/API kiểm tra; thông báo không thay thế kiểm tra quyền. Không đưa tọa độ chính xác vào nội dung trên màn hình khóa khi không cần thiết.
- Không thêm Firebase/FCM, OneSignal, Pushy, ntfy hoặc dịch vụ push bên ngoài cho kiến trúc mặc định. Chỉ xem xét nhà cung cấp push khác nếu chủ dự án yêu cầu riêng.
- Mọi mô tả FCM trong README/tài liệu cũ phải được cập nhật để khớp quyết định này sau khi đối chiếu mã nguồn; không được tuyên bố FCM đã bị gỡ nếu chưa kiểm tra dependency, manifest, service và backend thực tế.

## 13. Baseline bảo mật cho repository Public

Quyết định bảo mật ngày 26/11/2026:

- GitHub là nguồn mã chính; Cloudflare là môi trường chạy Worker và lưu dữ liệu/bí mật. Không sửa nóng Production làm lệch repository.
- Workflow Pull Request chỉ được dùng quyền tối thiểu contents: read; không nhận Cloudflare API Token, OWNER secret hoặc signing secrets AILIO. Không dùng secret trong job build mã từ nhánh PR.
- Workflow PR không được giải mã keystore, ký Release APK hoặc tạo artifact Release đã ký. Chỉ workflow Release trên main sau khi chủ dự án chấp thuận và phát lệnh BUILD APK được dùng signing secrets.
- Cloudflare API Token GPS-LIO phải tách riêng, giới hạn đúng account GPS-LIO và đúng quyền Workers/D1 cần thiết. Không dùng token quản trị toàn tài khoản hoặc chia sẻ với hai ứng dụng khác.
- Worker Secrets lưu OWNER_GOOGLE_SUB và bí mật vận hành; vars chỉ chứa cấu hình công khai. D1 chỉ truy cập qua binding Worker có kiểm tra session/quyền; không cấp D1 admin credential cho ứng dụng Android.
- GitHub token ở Worker cập nhật APK chỉ được dùng fine-grained quyền đọc Contents/Metadata của repository GPS-LIO; không cấp write, administration, workflow hay quyền repository khác nếu không cần.
- Bảo vệ main bằng branch protection/ruleset: giới hạn người có quyền ghi, bắt buộc PR review/status checks, chặn force-push và xóa nhánh. Phải kiểm tra trực tiếp trong GitHub Settings vì kết nối hiện tại không có quyền đọc/chỉnh branch protection.
- Bật Secret scanning, Push protection, Dependabot alerts/security updates nếu tính năng được cung cấp. Nếu bí mật từng được commit, phải thu hồi/rotate trước, rồi mới xử lý lịch sử.
- Worker phải xác minh session, chủ thiết bị, quyền chia sẻ và quyền xem trước khi trả vị trí/lịch sử. Không để thông tin tọa độ hay dữ liệu riêng tư lọt vào log hoặc thông báo màn hình khóa không cần thiết.
- Không đưa vị trí, session token, secret, private key hoặc dữ liệu cá nhân vào log/commit/issue. Không tạo endpoint debug để trả secret hoặc dump environment.
- Không tự xoay/xóa secret đang vận hành khi chưa đánh giá tác động và chuẩn bị rollback.
