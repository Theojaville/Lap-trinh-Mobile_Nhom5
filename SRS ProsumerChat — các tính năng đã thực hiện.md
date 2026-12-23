# SRS ProsumerChat — các tính năng đã thực hiện

22 thg 12, 2026 · @mthuW\_W

## 1. Bảng tổng hợp chức năng và tiến độ

Nhóm đã làm xong 16/26 yêu cầu của giai đoạn 1. 10 yêu cầu còn lại đã dùng được nhưng thiếu một vài mục. Tính theo mục con, tiến độ là 103/117 (88%). Nhóm làm thêm 8 chức năng ngoài SRS v2.4.

Tiến độ dưới đây tính theo code; các chức năng chưa được ghi nhận thử trên 2 máy thật.

| Mã | Chức năng | Phụ trách | Ưu tiên | Tiến độ | Trạng thái | Còn thiếu |
| --- | --- | --- | --- | --- | --- | --- |
| FR-01.01 | Đăng ký tài khoản | nminh | Bắt buộc | 5/5 (100%) | Xong |  |
| FR-01.02 | Đăng nhập và phiên bảo mật | nminh | Bắt buộc | 5/5 (100%) | Xong |  |
| FR-01.03 | Hồ sơ cá nhân | nminh | Bắt buộc | 3/5 (60%) | Còn thiếu | Sửa ngày sinh, chụp ảnh đại diện bằng camera |
| FR-01.04 | Kho lưu trữ cá nhân | nminh | Nên có | 3/4 (75%) | Còn thiếu | Giữ khung hội thoại khi xoá lịch sử |
| FR-01.05 | Quản lý thiết bị, đăng xuất từ xa | nminh | Nên có | 4/4 (100%) | Xong |  |
| FR-01.06 | Đổi và quên mật khẩu | nminh | Nên có | 3/3 (100%) | Xong |  |
| FR-02.01 | Tìm kiếm người dùng | Phú Sỹ | Bắt buộc | 4/4 (100%) | Xong |  |
| FR-02.02 | Lời mời kết bạn, chặn | Phú Sỹ | Bắt buộc | 5/5 (100%) | Xong |  |
| FR-02.03 | Hồ sơ người khác | Phú Sỹ | Bắt buộc | 4/4 (100%) | Xong |  |
| FR-02.04 | Trạng thái hoạt động | Phú Sỹ | Nên có | 3/3 (100%) | Xong |  |
| FR-03.01 | Danh sách hội thoại | Thiên Nhi | Bắt buộc | 5/5 (100%) | Xong |  |
| FR-03.02 | Nhắn tin thời gian thực, phân trang | Thiên Nhi | Bắt buộc | 4/4 (100%) | Xong |  |
| FR-03.03 | Hàng đợi ngoại tuyến, trạng thái tin | Thiên Nhi | Bắt buộc | 6/7 (86%) | Còn thiếu | Xem ai đã đọc trong nhóm |
| FR-03.04 | Tương tác tin nhắn | Phú Sỹ | Nên có | 7/9 (78%) | Còn thiếu | Vuốt để trả lời, tìm toàn ứng dụng |
| FR-03.05 | Trạng thái đang nhập | Phú Sỹ | Nên có | 2/3 (67%) | Còn thiếu | Hiệu ứng 3 chấm động |
| FR-04.01 | Tạo nhóm, phân quyền 3 cấp | Phú Sỹ | Bắt buộc | 5/5 (100%) | Xong |  |
| FR-04.02 | Ghim tin, kênh thông báo | Phú Sỹ | Nên có | 3/3 (100%) | Xong |  |
| FR-05.01 | Gửi và nén ảnh | Cẩm Thúy | Bắt buộc | 4/6 (67%) | Còn thiếu | Nút gửi ảnh gốc HD, % tải lên trong khung chat |
| FR-05.02 | Gửi tệp, chống trùng lặp | Cẩm Thúy | Bắt buộc | 4/4 (100%) | Xong |  |
| FR-05.03 | Tin nhắn thoại | Cẩm Thúy | Nên có | 4/5 (80%) | Còn thiếu | Đổi tốc độ phát trong khung chat |
| FR-05.04 | Kho chung, bộ nhớ đệm | Cẩm Thúy | Nên có | 5/5 (100%) | Xong |  |
| FR-06.01 | Giao diện đa màn hình | nminh | Bắt buộc | 3/4 (75%) | Còn thiếu | Xác nhận giữ tin đang soạn khi xoay máy |
| FR-06.02 | Thông báo | nminh | Bắt buộc | 5/5 (100%) | Xong |  |
| FR-07.01 | Mã hoá dữ liệu trên máy | nminh | Bắt buộc | 3/3 (100%) | Xong |  |
| FR-07.02 | Mã hoá đầu cuối | Chưa phân công | Giai đoạn 2 | 0% | Chưa làm | Toàn bộ |
| FR-07.03 | Khoá sinh trắc học, bảo vệ màn hình | nminh, Cẩm Thúy | Bắt buộc | 3/4 (75%) | Còn thiếu | Chặn chụp màn hình trong chat 1-1 |
| FR-07.04 | Cài đặt quyền riêng tư | nminh | Nên có | 1/3 (33%) | Còn thiếu | Quyền xem ảnh đại diện, trạng thái đã xem |
| FR-07.05 | Tin nhắn tự huỷ | Chưa phân công | Giai đoạn 2 | 0% | Chưa làm | Toàn bộ |
| MR-01 | Gọi thoại và video 1-1 | Phú Sỹ | Mở rộng | 5/5 (100%) | Xong |  |
| MR-02 | Giao việc trong chat | Cẩm Thúy | Mở rộng | 6/6 (100%) | Xong |  |
| MR-03 | Nhật ký quản trị nhóm | Cẩm Thuuys | Mở rộng | 2/2 (100%) | Xong |  |
| MR-04 | Tìm, lọc và ghim tài liệu | nminh | Mở rộng | 3/3 (100%) | Xong |  |
| MR-05 | Nhóm bảo mật, chặn chuyển tiếp | nminh | Mở rộng | 3/3 (100%) | Xong |  |
| MR-06 | Kết bạn bằng mã QR | Phú Sỹ | Mở rộng | 2/2 (100%) | Xong |  |
| MR-07 | Gửi video, album ảnh | Thiên Nhi, Phú Sỹ | Mở rộng | 2/2 (100%) | Xong |  |
| MR-08 | Nhãn hội thoại, chọn nhiều chat, tắt thông báo theo giờ | Thiên Nhi | Mở rộng | 3/3 (100%) | Xong |  |

## 2. Phân công nhiệm vụ

Bốn thành viên chia theo phân hệ, mỗi người làm trong 4 tuần. Các chức năng mở rộng (MR) làm sau giai đoạn này.

### Dev A — nminh: Tài khoản, bảo mật, thông báo, giao diện đa màn hình

| Tuần | Nhiệm vụ | Kết quả |
| --- | --- | --- |
| 1 | Dựng khung dự án cho cả nhóm: Firebase project, google-services.json, Firebase BoM, Version Catalog (libs.versions.toml), theme Material 3, Tink + Keystore, SQLCipher base. Sau đó làm đăng ký (/users, /usernames qua WriteBatch), gửi email xác minh | Xong |
| 2 | Đăng nhập Email/@username; phiên thiết bị (/users/{uid}/sessions); đăng xuất từ xa ≤ 2 giây (SnapshotListener trên isRevoked); quên/đổi mật khẩu; My Profile + đổi avatar (cần Cloudinary preset từ Dev D) | Xong; chưa đo mốc 2 giây |
| 3 | Màn Cài đặt: thiết bị đang hoạt động, quyền riêng tư (privacy map); biometric lock (androidx.biometric); Saved Messages (FR-01.04) | Quyền riêng tư mới chỉnh được trạng thái hoạt động |
| 4 | FCM (FirebaseMessagingService) + NotificationHelper + deep link + ẩn preview khi isSecureMode; Crashlytics; tinh chỉnh Tablet/Foldable: giữ nháp khi xoay màn (ViewModel + SavedStateHandle), test đa cấu hình, viết test cho phần này; firestore.rules cho /users, /usernames; polish | Chưa dùng SavedStateHandle; chưa ghi nhận test đa cấu hình |

### Dev B — Phú Sỹ: Bạn bè, Presence, nhóm, tương tác tin nhắn, Typing

| Tuần | Nhiệm vụ | Kết quả |
| --- | --- | --- |
| 1 | Tìm user theo tiền tố (startAt/endAt, debounce 300 ms); /friendships; layout Lời mời kết bạn | Xong |
| 2 | Gửi/chấp nhận/huỷ/chặn bạn bè realtime; Public Profile (nickname, báo cáo, Mutual Groups); Presence RTDB .info/connected + onDisconnect(); gắn luôn Typing Indicator cùng công nghệ RTDB (/typing/{chatId}/{uid}, throttle 2 giây) — cần Dev C expose hook hiển thị 3 chấm trong ChatDetailFragment | Xong; hiện dòng chữ “Đang soạn tin…” thay cho 3 chấm |
| 3 | Tạo nhóm, RBAC 3 cấp, Announcement Mode, ghim tối đa 5 tin; firestore.rules cho /friendships, /chats (phần group) | Xong |
| 4 | Tạo nhóm, RBAC 3 cấp, Announcement Mode, ghim tối đa 5 tin; firestore.rules cho /friendships, /chats (phần group) | Xong |

### Dev C — Thiên Nhi: Chat Core

| Tuần | Nhiệm vụ | Kết quả |
| --- | --- | --- |
| 1 | Tạo nhóm, RBAC 3 cấp, Announcement Mode, ghim tối đa 5 tin; firestore.rules cho /friendships, /chats (phần group) | Xong |
| 2 | ChatDetailFragment: bong bóng, thanh nhập, Paging 3 (paging-guava) + SnapshotListener → Room; gửi tin text lên Firestore với clientTempId làm Document ID; expose hook cho Dev B gắn Typing Indicator | Xong |
| 3 | Outbox Pattern 2 giai đoạn (WorkManager + NetworkCallback, retry, localSeq); tick PENDING→SENT→DELIVERED→SEEN; chốt nhanh MessageEntity + Repository interface cho Dev B/D dùng chung | Xong |
| 4 | Tối ưu cuộn Paging (≥ 55 FPS); unit test Outbox/Repository (tự viết, vì hiểu rõ race-condition localSeq/clientTempId); firestore.rules cho /chats/messages; hỗ trợ Dev A nếu Adaptive UI đụng vào Fragment nội dung | Có unit test và rules; chưa đo 55 FPS |

### Dev D — Cẩm Thúy: Đa phương tiện và lưu trữ cloud

| Tuần | Nhiệm vụ | Kết quả |
| --- | --- | --- |
| 1 | Cloudinary Unsigned Preset (giới hạn định dạng, 10 MB); service upload kèm progress; ImageCompressor WebP (WEBP\_LOSSY/WEBP theo API) | Xong |
| 2 | UI chọn tối đa 10 ảnh, micro-thumbnail, bong bóng ảnh (Glide); upload avatar cho Dev A | Xong |
| 3 | File PDF/DOCX/ZIP, chặn file thực thi; SHA-256 + /media\_objects refCount; ghép giai đoạn UPLOAD vào Outbox của Dev C | Xong |
| 4 | Voice Notes (ghi âm, waveform, Media3 tốc độ 1.0/1.5/2.0x); Shared Media 4 tab; LRU cache + trang Quản lý dung lượng; FLAG\_SECURE; cung cấp sớm cờ isSecureMode cho Dev A dùng ở ẩn preview thông báo; test | Nút đổi tốc độ mới có ở màn demo |

## 3. Giới thiệu

ProsumerChat (OTTER) là ứng dụng nhắn tin Android cho cả người dùng phổ thông và nhóm làm việc. Tài liệu này mô tả các tính năng đã có trong code đến ngày 22/12/2026, dùng mã yêu cầu của SRS v2.4.

### Phạm vi

- **Nền tảng:** Android 7.1 (API 25) trở lên, điện thoại và máy tính bảng.
- **Chi phí:** dùng gói miễn phí của Firebase, Cloudinary, Agora và Vercel.
- **Ngoài phạm vi giai đoạn 1:** mã hoá đầu cuối (FR-07.02) và tin nhắn tự huỷ (FR-07.05).

### Người dùng

| Vai trò | Nhu cầu chính |
| --- | --- |
| Người dùng cơ bản | Nhắn tin, gửi ảnh, gọi điện, không mất tin khi rớt mạng |
| Người dùng công việc | Gửi tài liệu, giao việc, bảo mật nội dung |
| Quản trị nhóm | Phân quyền, ghim tin, xem nhật ký quản trị |

### Cách tính tiến độ

Mỗi yêu cầu được tách thành các mục con ở phần 4 và 5. Tiến độ bằng số mục đã có trong code chia cho tổng số mục. Mục ghi “Chưa có” là phần còn thiếu.

## 4. Đặc tả yêu cầu chức năng

### 4.1. Tài khoản và thiết bị (FR-01)

#### FR-01.01 Đăng ký tài khoản

1. Nhập tên, username, email và mật khẩu. Username dài 4–30 ký tự; mật khẩu từ 8 ký tự, có chữ hoa, chữ thường, số và ký tự đặc biệt.
2. Kiểm tra username đã có người dùng hay chưa.
3. Tạo tài khoản, hồ sơ, username và kho lưu trữ cá nhân trong một lần ghi. Nếu ghi lỗi thì xoá tài khoản vừa tạo.
4. Gửi email xác minh.
5. Tài khoản chưa xác minh không tìm kiếm và kết bạn được.

#### FR-01.02 Đăng nhập và phiên bảo mật

1. Đăng nhập bằng email hoặc username.
2. Báo lỗi chung khi sai, không lộ email hay username có tồn tại.
3. Lưu phiên của từng thiết bị: tên máy, phiên bản Android, lần hoạt động cuối.
4. Mã hoá mã phiên khi lưu trên máy.
5. Tự đăng xuất khi phiên bị thu hồi từ máy khác.

#### FR-01.03 Hồ sơ cá nhân

1. Xem ảnh, tên, username, tiểu sử và email.
2. Sửa tên, tiểu sử và số điện thoại.
3. Đổi ảnh đại diện từ thư viện, cắt vuông và xoay ảnh.
4. **Chưa có:** sửa ngày sinh.
5. **Chưa có:** chụp ảnh đại diện bằng camera.

#### FR-01.04 Kho lưu trữ cá nhân

1. Tự tạo khi đăng ký, chỉ chủ tài khoản xem được.
2. Ghim ở đầu danh sách chat.
3. Lưu ghi chú, ảnh và tệp như một cuộc trò chuyện.
4. **Chưa có:** giữ lại khung hội thoại khi người dùng xoá lịch sử.

#### FR-01.05 Quản lý thiết bị và đăng xuất từ xa

1. Liệt kê các thiết bị đang đăng nhập, máy hiện tại ở đầu.
2. Đăng xuất từng máy.
3. Đăng xuất tất cả máy khác.
4. Rules chặn phiên đã thu hồi tự mở lại.

#### FR-01.06 Đổi và quên mật khẩu

1. Đổi mật khẩu sau khi nhập đúng mật khẩu hiện tại.
2. Đăng xuất các thiết bị khác sau khi đổi.
3. Gửi email đặt lại khi quên mật khẩu.

### 4.2. Bạn bè (FR-02)

#### FR-02.01 Tìm kiếm người dùng

1. Tìm theo phần đầu của tên hoặc username, chờ 300 ms sau khi gõ.
2. Tìm gần đúng cho tiếng Việt không dấu và gõ sai.
3. Tìm bằng email đầy đủ hoặc số điện thoại.
4. Nút thao tác đổi theo quan hệ: kết bạn, huỷ lời mời, chấp nhận, nhắn tin.

#### FR-02.02 Lời mời kết bạn và chặn

1. Gửi và huỷ lời mời.
2. Chấp nhận hoặc từ chối.
3. Danh bạ cập nhật ngay và xem được khi mất mạng.
4. Chặn và gỡ chặn; người bị chặn không nhắn tin và gọi được.
5. Rules chỉ cho tạo chat 1-1 khi hai người đã là bạn.

#### FR-02.03 Hồ sơ người khác

1. Xem ảnh phóng to, tên, tiểu sử và trạng thái hoạt động.
2. Xem nhóm chung và mở kho tệp chung.
3. Đặt biệt danh.
4. Nhắn tin, chặn hoặc báo cáo ngay từ hồ sơ.

#### FR-02.04 Trạng thái hoạt động

1. Tự chuyển sang ngoại tuyến khi tắt app hoặc mất mạng.
2. Hiện chấm xanh hoặc lần hoạt động cuối.
3. Ẩn theo cài đặt quyền riêng tư của từng người.

### 4.3. Nhắn tin (FR-03)

#### FR-03.01 Danh sách hội thoại

1. Đọc từ cơ sở dữ liệu trên máy, chat ghim nằm trên đầu.
2. Hiện tin cuối, thời gian và số tin chưa đọc.
3. Lọc theo tất cả, chưa đọc hoặc nhóm.
4. Nhấn giữ để ghim, tắt thông báo, lưu trữ hoặc xoá.
5. Ẩn nội dung xem trước của chat bảo mật.

#### FR-03.02 Nhắn tin thời gian thực và phân trang

1. Hiện tin có sẵn trên máy ngay khi mở chat.
2. Nhận tin mới tức thì từ Firestore.
3. Tải thêm tin cũ khi cuộn lên.
4. Giữ đúng thứ tự; tin đang chờ gửi nằm cuối danh sách.

#### FR-03.03 Hàng đợi ngoại tuyến và trạng thái tin

1. Tin hiện ngay khi bấm gửi, kể cả khi mất mạng.
2. Tự gửi theo đúng thứ tự khi có mạng lại.
3. Gửi lại không tạo tin trùng.
4. Tệp đã tải lên thì không tải lại khi gửi lại tin.
5. Thử tối đa 5 lần, sau đó báo lỗi và cho bấm gửi lại.
6. Hiện trạng thái đang gửi, đã gửi, đã nhận, đã xem.
7. **Chưa có:** xem danh sách thành viên đã đọc tin trong nhóm.

#### FR-03.04 Tương tác tin nhắn

1. Trả lời kèm trích dẫn, chạm trích dẫn để về tin gốc.
2. Thả 6 loại cảm xúc, mỗi người một cảm xúc cho mỗi tin.
3. Sửa tin văn bản trong 24 giờ, có nhãn “đã sửa”.
4. Thu hồi với mọi người trong 24 giờ.
5. Gỡ tin ở phía tôi, có nút hoàn tác.
6. Chuyển tiếp tin sang chat khác.
7. Tìm trong một cuộc trò chuyện.
8. **Chưa có:** vuốt tin sang phải để trả lời.
9. **Chưa có:** tìm tin trên toàn ứng dụng.

#### FR-03.05 Trạng thái đang nhập

1. Gửi tín hiệu tối đa 2 giây một lần.
2. Hiện dòng “Đang soạn tin…” và tự ẩn khi ngừng gõ.
3. **Chưa có:** hiệu ứng 3 chấm động.

### 4.4. Nhóm (FR-04)

#### FR-04.01 Tạo nhóm và phân quyền

1. Tạo nhóm với ít nhất 2 bạn, đặt tên và ảnh nhóm.
2. Ba vai trò: trưởng nhóm, phó nhóm, thành viên.
3. Thêm, xoá thành viên; bổ nhiệm và bãi nhiệm phó nhóm.
4. Trưởng nhóm chuyển quyền trước khi rời, hoặc giải tán nhóm.
5. Quyền được kiểm tra cả trong app và trong `firestore.rules`.

#### FR-04.02 Ghim tin và kênh thông báo

1. Trưởng nhóm và phó nhóm ghim tối đa 5 tin.
2. Bấm thanh ghim để cuộn tới tin gốc.
3. Kênh thông báo: chỉ trưởng nhóm và phó nhóm gửi được tin.

### 4.5. Đa phương tiện và lưu trữ (FR-05)

#### FR-05.01 Gửi và nén ảnh

1. Chọn tối đa 10 ảnh một lần hoặc chụp ảnh mới.
2. Nén WebP, cạnh dài tối đa 1600 px, chất lượng 80%.
3. Kèm ảnh thu nhỏ dưới 2 KB để hiện ngay khi đang tải.
4. Tải lên Cloudinary qua hàng đợi ngoại tuyến.
5. **Chưa có:** nút gửi ảnh gốc HD trong khung chat (mới có ở màn demo).
6. **Chưa có:** hiện phần trăm tải lên trong khung chat.

#### FR-05.02 Gửi tệp và chống trùng lặp

1. Gửi PDF, DOCX, XLSX, PPTX, ZIP, tối đa 10 MB mỗi tệp.
2. Chặn tệp thực thi bằng đuôi tệp, loại MIME và nội dung đầu tệp.
3. Nhận ra tệp trùng bằng mã SHA-256 và dùng lại bản đã tải lên.
4. Đếm số tin đang dùng tệp, thu hồi một tin không làm mất tệp ở tin khác.

#### FR-05.03 Tin nhắn thoại

1. Chạm micro để ghi, gửi hoặc huỷ.
2. Hiện sóng âm và thời lượng.
3. Phát, tạm dừng, chạm hoặc kéo sóng âm để tua.
4. Tải sẵn về máy để phát nhanh và nghe lại khi mất mạng.
5. **Chưa có:** đổi tốc độ 1.0/1.5/2.0x trong khung chat (mới có ở màn demo).

#### FR-05.04 Kho chung và bộ nhớ đệm

1. Bốn tab: ảnh, tài liệu, âm thanh, liên kết.
2. Lưu tệp để xem khi không có mạng.
3. Đặt giới hạn bộ nhớ đệm 500 MB, 1 GB hoặc 2 GB.
4. Xem dung lượng đang dùng và dọn bộ nhớ đệm.
5. Tự tải lại từ Cloudinary khi mở tệp đã bị dọn.

### 4.6. Đa màn hình và thông báo (FR-06)

#### FR-06.01 Giao diện đa màn hình

1. Điện thoại hiện một cột.
2. Máy tính bảng hiện hai cột: danh sách và khung chat.
3. Có bố cục riêng cho màn hình ngang.
4. **Chưa xác nhận:** giữ tin đang soạn khi xoay máy; code chưa dùng SavedStateHandle.

#### FR-06.02 Thông báo

1. Xin quyền thông báo trên Android 13 trở lên và lưu mã FCM theo từng phiên.
2. Nhận thông báo tin nhắn khi app đã tắt, qua API trên Vercel.
3. Bấm thông báo mở đúng cuộc trò chuyện.
4. Ẩn tên và nội dung với chat bảo mật.
5. Tắt riêng thông báo tin nhắn, cuộc gọi hoặc từng chat.

### 4.7. Bảo mật và quyền riêng tư (FR-07)

#### FR-07.01 Mã hoá dữ liệu trên máy

1. Chỉ cho phép kết nối HTTPS.
2. Mã hoá toàn bộ cơ sở dữ liệu trên máy bằng SQLCipher.
3. Khoá được bọc bằng Google Tink và Android Keystore.

#### FR-07.03 Khoá sinh trắc học và bảo vệ màn hình

1. Khoá app bằng vân tay, khuôn mặt hoặc mã khoá máy; chọn khoá ngay, sau 1, 5 hoặc 15 phút.
2. Chặn chụp và quay màn hình trong nhóm đã bật bảo vệ, gỡ khi thoát nhóm.
3. Màn khoá app không lộ nội dung trong danh sách ứng dụng gần đây.
4. **Chưa có:** bật bảo vệ cho chat 1-1. Công tắc “Chế độ bảo mật màn hình” mới áp dụng ở Hồ sơ và Cài đặt, chưa áp dụng cho khung chat.

#### FR-07.04 Cài đặt quyền riêng tư

1. Chọn ai xem được trạng thái hoạt động: mọi người, bạn bè hoặc không ai.
2. **Chưa có:** chọn ai xem được ảnh đại diện.
3. **Chưa có:** tắt trạng thái “đã xem”.

#### FR-07.02 và FR-07.05

Mã hoá đầu cuối và tin nhắn tự huỷ thuộc giai đoạn 2, chưa làm.

## 5. Chức năng mở rộng

Tám chức năng dưới đây không có trong giai đoạn 1 của SRS v2.4.

### MR-01 Gọi thoại và video 1-1

1. Gọi thoại hoặc video giữa hai người đã kết bạn.
2. Đổ chuông 30 giây, nhận được khi app đã tắt và trên màn khoá.
3. Tắt mic, đổi loa, bật tắt và đổi camera.
4. Mất mạng thì giữ cuộc gọi và đếm ngược 20 giây để kết nối lại.
5. Lưu kết quả và thời lượng trong khung chat.

### MR-02 Giao việc trong chat

1. Giao việc từ nút + hoặc từ một tin nhắn có sẵn.
2. Giao cho tối đa 10 người một lần, mỗi người một thẻ riêng.
3. Các bước: đã giao, đã nhận, đang làm, chờ duyệt, hoàn thành; có từ chối, yêu cầu sửa, huỷ và giao lại.
4. Hạn chót hiện theo múi giờ của từng máy.
5. Nhắc trước hạn 1 giờ và khi đến hạn.
6. Xem lịch sử ai đổi trạng thái và lúc nào.

### MR-03 Nhật ký quản trị nhóm

1. Ghi lại các thao tác quản trị: đổi tên, thêm hoặc xoá thành viên, đổi vai trò, ghim, xoá tin.
2. Chỉ trưởng nhóm và phó nhóm xem được.

### MR-04 Tìm, lọc và ghim tài liệu

1. Tìm tên tệp không cần dấu.
2. Lọc theo loại tệp và người gửi, có sắp xếp.
3. Ghim tối đa 10 tài liệu trong nhóm.

### MR-05 Nhóm bảo mật

1. Bật bảo vệ cho nhóm: chặn chụp màn hình và ẩn xem trước.
2. Yêu cầu mở khoá trước khi vào nhóm bảo mật.
3. Chặn thành viên thường sao chép và chuyển tiếp tin.

### MR-06 Kết bạn bằng mã QR

1. Hiện mã QR cá nhân.
2. Quét mã để mở hồ sơ.

### MR-07 Gửi video và album ảnh

1. Gửi video trong khung chat.
2. Gộp nhiều ảnh gửi cùng lúc thành một album.

### MR-08 Sắp xếp hội thoại

1. Gắn nhãn cho hội thoại.
2. Chọn nhiều chat để thao tác một lần.
3. Tắt thông báo 1 giờ, 8 giờ hoặc đến khi bật lại.

## 6. Yêu cầu phi chức năng

Các biện pháp kỹ thuật đã có trong code, nhưng chỉ tiêu hiệu năng chưa được đo trên máy thật.

| Mã | Chỉ tiêu | Cách đáp ứng | Kết quả |
| --- | --- | --- | --- |
| NFR-01 Hiệu năng | Mở app dưới 1,5 giây; cuộn từ 55 FPS | Paging 3; đọc cơ sở dữ liệu ở luồng nền | Chưa đo |
| NFR-02 Độ trễ | Đồng bộ dưới 300 ms; tin chờ hiện trong 100 ms | Ghi vào máy trước, gửi lên Firestore sau | Chưa đo |
| NFR-03 Bảo mật | Mã hoá đường truyền và dữ liệu trên máy; chống SQL Injection | HTTPS, SQLCipher, Tink; truy vấn có tham số | Đã có trong code |
| NFR-04 Dung lượng và pin | Bộ nhớ đệm mặc định 500 MB; không giữ kết nối ngầm | WorkManager; dịch vụ nền chỉ chạy khi đang gọi | Đã có trong code |
| NFR-05 Ổn định | Tỷ lệ không lỗi trên 99,5%; không rò rỉ bộ nhớ | Crashlytics bật ở bản phát hành; 195 unit test | Chưa đo tỷ lệ lỗi; chưa có LeakCanary |

## 7. Công nghệ và dữ liệu

Ứng dụng viết bằng Java 11 và XML (Material 3), theo mô hình MVVM và Repository. Giao diện đọc dữ liệu từ máy; Firestore đồng bộ giữa các máy.

### Công nghệ

| Phần | Công nghệ |
| --- | --- |
| Dữ liệu trên máy | Room (phiên bản dữ liệu 14), SQLCipher, Google Tink |
| Dữ liệu trực tuyến | Firebase Auth, Firestore, Realtime Database |
| Tệp đa phương tiện | Cloudinary, Glide, Media3 ExoPlayer |
| Gọi thoại và video | Agora RTC |
| Thông báo | Firebase Cloud Messaging, 3 API trên Vercel |
| Chạy nền | WorkManager |

### Dữ liệu trên Firebase

| Đường dẫn | Nội dung |
| --- | --- |
| `/users/{uid}` | Hồ sơ; kèm phiên đăng nhập, biệt danh, nhãn và cài đặt chat |
| `/usernames/{username}` | Giữ username không trùng |
| `/friendships/{pairId}` | Quan hệ bạn bè, lời mời, chặn |
| `/chats/{chatId}` | Hội thoại; kèm tin nhắn, tin ghim, thẻ việc, nhật ký quản trị |
| `/calls/{callId}` | Báo hiệu và kết quả cuộc gọi |
| `/media_objects/{sha256}` | Tệp đã tải lên và số tin đang dùng |
| `/reports/{reportId}` | Báo cáo người dùng |
| `/push_receipts/{receiptId}` | Chống gửi trùng thông báo |
| Realtime Database `/presence`, `/typing` | Trạng thái hoạt động và đang nhập |

### Bảng trên máy (Room)

Có 13 bảng: hội thoại, tin nhắn, hàng đợi gửi, biên nhận, người dùng, bạn bè, thành viên nhóm, tin ghim, bộ nhớ đệm tệp, nhãn, liên kết nhãn với chat, tin đã gỡ ở phía tôi và thẻ việc.

## 8. Kiểm thử và nghiệm thu

Kiểm tra tự động ngày 22/12/2026 đều đạt: build thành công, 195/195 unit test (45 bộ test), lint 0 lỗi. Phần nghiệm thu dưới đây cần 2 máy thật; đổi kết quả ngay trong bảng sau khi thử.

| Tiêu chí | Cách thử | Kết quả |
| --- | --- | --- |
| Tài khoản và phiên | Đăng nhập bằng email và username; đăng xuất máy B từ máy A, máy B thoát trong 2 giây | Chưa thử |
| Nhắn tin ngoại tuyến | Tắt mạng, gửi 5 tin gồm chữ và ảnh, bật lại mạng; tin đến đúng thứ tự, không trùng | Chưa thử |
| Bạn bè và trạng thái | Kết bạn, chặn và gỡ chặn; tắt app thì máy kia thấy ngoại tuyến | Chưa thử |
| Nhóm và phân quyền | Bật kênh thông báo, thành viên không gửi được tin; ghim đủ 5 tin | Chưa thử |
| Tệp | Gửi cùng một PDF hai lần, thu hồi một tin; tin còn lại vẫn mở được | Chưa thử |
| Đa màn hình | Mở trên máy tính bảng; xoay máy khi đang soạn tin | Chưa thử |
| Bảo mật | Mở khoá bằng vân tay; chụp màn hình trong nhóm bảo mật; nhập `' OR '1'='1` vào ô tìm kiếm | Chưa thử |
| Cuộc gọi và thông báo | Gọi và gửi tin khi máy nhận đã vuốt tắt app; tắt mạng giữa cuộc gọi | Chưa thử |
| Giao việc | Giao, nhận, gửi duyệt, yêu cầu sửa, duyệt xong; giao cho đủ 10 người | Chưa thử |
