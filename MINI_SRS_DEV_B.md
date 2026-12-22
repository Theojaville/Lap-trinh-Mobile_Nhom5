# MINI SRS & BÁO CÁO TIẾN ĐỘ — DEV B (FRIENDS, SEARCH, PRESENCE & TYPING)

**Dự án:** ProsumerChat (Lập trình Mobile — Nhóm 5)  
**Phân hệ phụ trách:** Dev B (Phú Sỹ) — Mạng lưới Bạn bè, Tìm kiếm người dùng, Realtime Presence & Typing Indicator  
**Tài liệu tham chiếu:** `SRS_AppMobile_v2.4.md` (Phân hệ 2 `FR-02`, một phần Phân hệ 3 `FR-03.05`)  
**Cập nhật:** 13/12/2026 (đồng bộ với code tại commit `b2b22d3`)  
**Nhánh làm việc:** `feat/dev-b/full-code` *(trước đó `feat/dev-b/presence-typing-public-profile`, nền hợp nhất A+B+C+D commit `49abc82`)*

---

## 1. TỔNG QUAN TIẾN ĐỘ

| Mã SRS | Chức năng | Ưu tiên | Trạng thái | Tiến độ | Ghi chú |
| :--- | :--- | :---: | :---: | :---: | :--- |
| **FR-02.01** | Tìm kiếm người dùng theo tiền tố & Fuzzy tiếng Việt | Must-Have | Hoàn thành | 100% | Debounce 300ms, `startAt/endAt` Firestore + Fuzzy Damerau-Levenshtein (gõ `dunh` → Đinh/Định/Dung/Dũng), chặn tài khoản chưa xác minh email; tìm theo SĐT đầy đủ (khớp chính xác `phoneNumber`, tôn trọng `privacy.allowFindByPhone`) |
| **FR-02.02** | Quản lý Danh bạ, Lời mời & Đã chặn | Must-Have | Hoàn thành | 100% | Đủ 3 tab (**Bạn bè**, **Lời mời**, **Đã chặn & Bỏ chặn**), Biệt danh, lọc tiếng Việt không dấu/Fuzzy, Room SSOT; nút *Nhắn tin* đã mở chat 1-1 thật (`FriendViewModel.openDirectChat`); rule `DIRECT` bắt buộc đã kết bạn |
| **FR-02.03** | Xem Hồ sơ người khác (`PublicProfileActivity`) | Must-Have | Hoàn thành | 100% | Mở từ Danh bạ/Tìm kiếm/Lời mời/màn chat; Avatar phóng to, Biệt danh, Nhóm chung, Shared Media, nút kết bạn thích ứng, *Nhắn tin* thật (`PublicProfileViewModel.openDirectChat`), Chặn, Báo cáo `/reports`, lọc quyền riêng tư |
| **FR-02.04** | Trạng thái hiện diện Realtime (RTDB Presence) | Should-Have | Hoàn thành | 100% | `.info/connected`, `onDisconnect()`; hiển thị trên `FriendAdapter`, `PublicProfileActivity`, `ChatListAdapter` và toolbar `ChatDetailFragment`; lọc `privacy.lastSeen` qua `FriendAdapter.setPrivacyState` |
| **FR-03.05** | Trạng thái Đang gõ phím (RTDB Typing Indicator) | Should-Have | Hoàn thành | 100% | Đã gắn hoàn chỉnh `TypingIndicatorManager` vào `ChatDetailViewModel` & `ChatDetailFragment` |
| **FR-04.01/02** | Nhóm chat, RBAC 3 cấp, Announcement Mode, Ghim tin | Must-Have | Hoàn thành | 100% | `CreateGroupActivity`, `GroupInfoActivity`, `GroupRbacPolicy` + `GroupRbacPolicyTest` |
| **Tin nhắn nâng cao** | Reply, Reactions, Forward, Edit, Recall | Should-Have | Đã có code (22/12/2026) | 100% | Reactions (`toggleReaction`, `MessageReactionPolicy`) và Edit 24h (`editTextMessage`, `MessageActionPolicy.canEdit`) xong 22/12, test `MessageReactionEditPolicyTest`; rules mới chờ Publish, chưa thử 2 máy |
| **Infra** | Merge A+B+C+D, SQLCipher/Gradle, Room hợp nhất v8 | Bắt buộc | Hoàn thành | 100% | Thống nhất SQLCipher/Tink; `AppDatabase` duy nhất v8 (`MIGRATION_1_2` → `MIGRATION_7_8`) |

**Ước tính tổng tiến độ phần việc Dev B:** **~90%** (các điểm nối với Dev C / Dev A đã xong; còn nhóm thao tác tin nhắn Reply/Reaction/Forward/Edit/Recall và deploy Security Rules).

---

## 2. ĐẶC TẢ CHI TIẾT CÁC CHỨC NĂNG ĐÃ THỰC HIỆN

### 2.1. `FR-02.01` — Tìm kiếm người dùng theo tiền tố & Gợi ý gần đúng (Fuzzy Search)
- **Mục tiêu:** Cho phép người dùng đã xác minh Email tìm bạn mới nhanh chóng, chịu lỗi gõ tiếng Việt và không tốn chi phí server ngoài.
- **Luồng xử lý đã cài đặt:**
  1. Kiểm tra `FirebaseUser.isEmailVerified()` tại `FriendRepository`, `SearchViewModel` và `SearchActivity`: nếu chưa xác minh, khóa ô tìm kiếm, chặn gọi truy vấn/gửi lời mời và hiển thị nút **"Xác minh ngay"** chuyển sang `VerifyEmailActivity`.
  2. Người dùng nhập từ khóa tại `SearchActivity` (`etSearchUsers`), tự động **debounce 300ms**.
  3. Chuẩn hóa từ khóa qua `FriendshipMapper`: bỏ ký tự `@` đầu chuỗi, trim khoảng trắng, tách nhánh nếu là email.
  4. Truy vấn song song Firestore theo tiền tố (`orderBy(...).startAt(prefix).endAt(prefix + "\uf8ff").limit(20)`) trên các trường `username`, `email`, `displayName`, `displayNameLower`, sau đó gộp kết quả loại trùng.
  5. Khi kết quả tiền tố ít (`< 8`), tự động kích hoạt **Fuzzy Search tiếng Việt không dấu** (`damerauLevenshteinDistance`, `stripVietnameseDiacritics`, ngưỡng sai số 1 cho từ 3–5 ký tự và 2 cho từ ≥ 6 ký tự, cache ứng viên 30 giây trên RAM) và xếp hạng kết quả theo độ tương đồng giảm dần (`Khớp chính xác → Tiền tố → Khớp từ → Chứa chuỗi → Fuzzy`).
  6. Hiển thị nút hành động theo trạng thái quan hệ (*Kết bạn* / *Hủy lời mời* / *Chấp nhận* / *Bạn bè* / *Đã chặn*) và bấm vào dòng user mở trực tiếp `PublicProfileActivity`.
- **Thành phần mã nguồn:**
  - `ui/search/SearchActivity.java`, `ui/search/UserSearchAdapter.java`
  - `viewmodel/SearchViewModel.java`, `viewmodel/UiMessage.java`
  - `data/remote/firebase/FriendDataSource.java`, `UserSearchModel.java`, `FriendshipMapper.java`
  - `res/layout/activity_search.xml`, `res/layout/item_user_search.xml`

### 2.2. `FR-02.02` — Quản lý Danh bạ, Lời mời & Đã chặn (Offline-First)
- **Mục tiêu:** Quản lý đầy đủ vòng đời quan hệ bạn bè đồng bộ thời gian thực qua Firestore và lưu cache cục bộ trên Room DB (SSOT).
- **Luồng xử lý đã cài đặt:**
  1. `FriendsActivity` dùng `TabLayout` Material 3 gồm 3 tab: **Bạn bè** (`FriendListFragment`), **Lời mời** (`FriendRequestsFragment`, kèm `BadgeDrawable` đếm số lời mời đến) và **Đã chặn** (`BlockedUsersFragment`).
  2. **Tab Bạn bè:** đọc trực tiếp từ `FriendDao` (Room DB mã hóa SQLCipher), tự động ưu tiên hiển thị **Biệt danh (Nickname)** đồng bộ từ `PublicProfileRepository`, hỗ trợ **lọc offline tiếng Việt không dấu & Fuzzy** theo cả biệt danh, tên gốc lẫn email (xếp hạng theo độ giống), hỗ trợ *Hủy kết bạn* và *Chặn người dùng*.
  3. **Tab Lời mời:** tách rõ lời mời *Đã nhận* (Chấp nhận / Từ chối) và *Đã gửi* (Hủy lời mời); bấm vào card lời mời mở `PublicProfileActivity`.
  4. **Tab Đã chặn & Bỏ chặn:** `FriendshipMapper` phân biệt `STATUS_BLOCKED` (chính mình chặn — hiển thị và cho phép Bỏ chặn qua transaction `FriendDataSource.unblockUser`) với `STATUS_BLOCKED_BY_OTHER` (bị đối phương chặn).
  5. Đồng bộ realtime từ `/friendships/{pairId}` (`minUid_maxUid`) qua `FriendRepository.startRealtimeSync(uid)` ngay khi vào `MainActivity`.
- **Thành phần mã nguồn:**
  - `ui/friends/FriendsActivity.java`, `FriendListFragment.java`, `FriendRequestsFragment.java`, `BlockedUsersFragment.java`
  - `ui/friends/FriendAdapter.java`, `FriendRequestAdapter.java`, `BlockedUserAdapter.java`
  - `viewmodel/FriendViewModel.java`, `data/repository/FriendRepository.java`
  - `data/local/room/FriendEntity.java`, `FriendDao.java`, `AppDatabase.java` (`MIGRATION_3_4`)
  - `res/layout/activity_friends.xml`, `fragment_friend_list.xml`, `fragment_friend_requests.xml`, `fragment_blocked_users.xml`, `item_friend.xml`, `item_friend_request.xml`, `item_blocked_user.xml`

### 2.3. `FR-02.03` — Xem Hồ sơ người khác (`PublicProfileActivity`)
- **Mục tiêu:** Hiển thị đầy đủ thông tin công khai của người dùng khác kèm điểm chung và thao tác nhanh thích ứng.
- **Luồng xử lý đã cài đặt:**
  1. Bấm vào người dùng từ `FriendListFragment`, `FriendRequestsFragment` hoặc `SearchActivity` mở `PublicProfileActivity` (qua `createIntent(...)`).
  2. Hiển thị Avatar 96dp (bấm phóng to qua `ImageViewerActivity`), Tên hiển thị / Biệt danh, `@username`, Bio, trạng thái Online/Last seen realtime từ `PresenceRepository` (lọc quyền riêng tư `FR-07.04` qua `PublicProfilePolicy.canViewByPrivacy`).
  3. **Điểm chung:** Truy vấn **Nhóm chat chung** (`MutualGroupAdapter`) từ `/chats` (`type = GROUP`, `memberIds` chứa cả 2 UID) và lối tắt mở **Shared Media** (`SharedMediaActivity` với `EXTRA_CHAT_ID`).
  4. **Thao tác nhanh thích ứng theo quan hệ:** *Nhắn tin* (`ACCEPTED`), *Kết bạn* (`NONE`), *Chấp nhận* (`PENDING_IN`), *Hủy lời mời* (`PENDING_OUT`), Đặt/Xóa **Biệt danh** (lưu cục bộ `SharedPreferences` + đồng bộ `/users/{myUid}/contacts/{targetUid}` và tự cập nhật ngược về `FriendListFragment`), **Chặn** (`FriendRepository.blockUser`), **Báo cáo người dùng** (ghi vào `/reports`).
- **Thành phần mã nguồn:**
  - `ui/friends/PublicProfileActivity.java`, `ui/friends/MutualGroupAdapter.java`
  - `viewmodel/PublicProfileViewModel.java`, `data/repository/PublicProfileRepository.java`
  - `data/remote/firebase/PublicProfileDataSource.java`, `PublicProfileModel.java`, `MutualGroupItem.java`, `PublicProfilePolicy.java`
  - `res/layout/activity_public_profile.xml`, `res/layout/item_mutual_group.xml`

### 2.4. `FR-02.04` — Trạng thái hiện diện thời gian thực (RTDB Presence)
- **Mục tiêu:** Hiển thị trạng thái Online / Hoạt động gần đây chính xác kể cả khi người dùng tắt app hoặc mất mạng đột ngột.
- **Luồng xử lý đã cài đặt:**
  1. Khởi tạo 1 lần trong `ChatApplication.onCreate()` qua `PresenceRepository.getInstance().initialize()`.
  2. Gắn `ProcessLifecycleOwner` + `FirebaseAuth.AuthStateListener`: khi Foreground, lắng nghe `/.info/connected`, ghi `/presence/{uid}` (`online = true`, `state = "online"`, `lastSeen = ServerValue.TIMESTAMP`) và đăng ký `onDisconnect().setValue(...)`.
  3. Hiển thị chấm xanh (`bg_online_indicator.xml`) & *"Hoạt động … trước"* trên `FriendAdapter` và `PublicProfileActivity`.
- **Thành phần mã nguồn:**
  - `data/remote/firebase/PresenceDataSource.java`, `PresenceModel.java`, `PresenceTypingPolicy.java`
  - `data/repository/PresenceRepository.java`, `ChatApplication.java`
  - `res/drawable/bg_online_indicator.xml`, `res/layout/item_friend.xml`

### 2.5. `FR-03.05` — Trạng thái Đang gõ phím (RTDB Typing Indicator)
- **Mục tiêu:** Hiển thị trạng thái *"… đang nhập"* trong khung chat với chi phí ghi thấp và tự dọn khi dừng gõ/mất mạng.
- **Luồng xử lý đã cài đặt:**
  1. Ghi nút `/typing/{chatId}/{uid}` trên RTDB với **throttle 2 giây**, **auto-clear 4.5 giây**, `onDisconnect().removeValue()`, và bỏ qua bản ghi quá hạn (`> 10 giây`).
  2. Đã tích hợp hoàn chỉnh vào `ChatDetailViewModel` (`observeTypingStatus`, `onLocalUserTyping`, `onLocalUserStoppedTyping`) và `ChatDetailFragment` (`TextWatcher` + `tvTypingIndicator`).
- **Thành phần mã nguồn:**
  - `data/remote/firebase/TypingDataSource.java`, `PresenceTypingPolicy.java`
  - `data/repository/TypingIndicatorManager.java`
  - `ui/chatdetail/ChatDetailViewModel.java`, `ui/chatdetail/ChatDetailFragment.java`

---

## 3. HỢP ĐỒNG DỮ LIỆU & SECURITY RULES

### 3.1. Cloud Firestore (`firestore.rules`)
- `/friendships/{pairId}`: chỉ 2 thành viên trong `users` được đọc; tạo mới bắt buộc `requesterId == request.auth.uid`; cập nhật chấp nhận chỉ `receiverId`, chặn bắt buộc `blockedBy == request.auth.uid`; xóa khi đang `BLOCKED` chỉ cho phép `blockedBy == request.auth.uid`.
- `/users/{uid}/contacts/{targetUid}`: chỉ chính chủ (`isOwner(uid)`) được đọc/ghi biệt danh.
- `/reports/{reportId}`: người dùng đã đăng nhập chỉ được `create` báo cáo người khác (`reportedUid != request.auth.uid`, `reason.size() > 0`), cấm `read/update/delete`.
- `/chats/{chatId}` (`type == 'DIRECT'`): đúng 2 thành viên khác nhau, `chatId == minUid_maxUid`, người tạo nằm trong cặp và `/friendships/{chatId}` ở trạng thái đã kết bạn.

### 3.2. Firebase Realtime Database (`database.rules.json`)
- `/presence/$uid`: `auth != null` được đọc; chỉ chính chủ (`auth.uid === $uid`) được ghi đúng kiểu `online`, `state`, `lastSeen`.
- `/typing/$chatId/$uid`: `auth != null` được đọc; chỉ chính chủ (`auth.uid === $uid`) được ghi/xóa đúng kiểu `isTyping`, `updatedAt`.


### 3.3. Room Database cục bộ (`AppDatabase` v8 — hợp nhất duy nhất tại `data/local/room`)
- Bảng `friends` (`FriendEntity` + `FriendDao`, `MIGRATION_3_4`): không cần tăng version DB khi bổ sung `STATUS_BLOCKED_BY_OTHER` và `getBlockedUsers()`.
- `MIGRATION_4_5`: `chat_members`, `pinned_messages` (Phân hệ 4).
- `MIGRATION_5_6`: cột media trên `messages` (`type`, `mediaId`, `mediaUrl`, `thumbnailBase64`…) + `MediaCacheEntity`.
- `MIGRATION_6_7`: `chat_tags` + `ChatTagCrossRef` (gắn nhãn hội thoại); `MIGRATION_7_8`: `chats.mutedUntil` (tắt thông báo).

---

## 4. KIỂM THỬ & XÁC MINH

- **Unit Tests (JVM — JUnit 4):**
  - `app/src/test/java/com/prosumerchat/app/data/remote/firebase/FriendshipMapperTest.java` — kiểm thử chuẩn hóa tiền tố, ánh xạ 2 chiều `/friendships`, phân biệt chiều chặn (`STATUS_BLOCKED` vs `STATUS_BLOCKED_BY_OTHER`), bỏ dấu tiếng Việt (`stripVietnameseDiacritics`), lọc theo biệt danh và **Fuzzy Search (`dunh` → Đinh/Định/Dung/Dũng)**.
  - `app/src/test/java/com/prosumerchat/app/data/remote/firebase/PresenceTypingPolicyTest.java` — kiểm thử throttle 2s, parse Online/Offline, lọc user đang gõ và stale window 10s.
  - `app/src/test/java/com/prosumerchat/app/data/remote/firebase/PublicProfilePolicyTest.java` — kiểm thử chuẩn hóa/ưu tiên biệt danh, lọc quyền riêng tư `EVERYONE`/`FRIENDS`/`NOBODY`, validation lý do báo cáo và `buildDirectChatId`.
  - `GroupRbacPolicyTest.java` — kiểm thử phân quyền 3 cấp, Announcement Mode và giới hạn ghim tin.
- **Toàn dự án:** 13 test suite (theo `NewFeature.md`: 52 test case pass). **Cần chạy lại `.\gradlew.bat testDebugUnitTest` sau commit `b2b22d3`** (Room v8) để xác nhận.

---

## 5. HẠNG MỤC CÒN LẠI (TÍCH HỢP LIÊN PHÂN HỆ)

> **Đã xong (xác nhận trong code tại commit `b2b22d3`):** nút "Nhắn tin" thật, presence trên `ChatListAdapter` & toolbar `ChatDetailFragment`, rule `DIRECT` bắt buộc kết bạn, lọc `privacy.lastSeen` trên `FriendAdapter`.

1. ~~**Tìm & kết bạn bằng số điện thoại (Rubric):**~~ Đã xong 15/12/2026 — `FriendshipMapper.toPhoneSearchKey` + truy vấn khớp chính xác trong `FriendDataSource.searchUsersByPrefix()`; test `FriendshipMapperTest.toPhoneSearchKey_normalizesPhonesAndRejectsOtherQueries`.
2. ~~**Thao tác tin nhắn:**~~ đã có code đủ Reply, Reactions, Forward, Edit, Recall (22/12/2026); còn Publish rules và thử 2 máy.
3. **Deploy Security Rules:** publish `firestore.rules` và `database.rules.json` lên Firebase Console trước khi test 2 máy thật.
4. **Chạy lại toàn bộ Unit Test** sau khi hợp nhất Room v8.

---

## 6. ĐỀ XUẤT NÂNG CAO (CÔNG NGHỆ & HIỆU NĂNG / BẢO MẬT & RIÊNG TƯ)

### 6.1. Nâng cao về Công nghệ & Hiệu năng
1. **Tích hợp End-to-End (Dev B ↔ Dev C):**
   - Nối nút **"Nhắn tin"** từ `FriendListFragment` & `PublicProfileActivity` sang tạo/mở trực tiếp `ChatDetailFragment` (1-1).
   - Gắn chấm xanh Online (`PresenceRepository`) lên `ChatListAdapter` và hiển thị Online/Last seen + click mở `PublicProfileActivity` ngay trên toolbar `ChatDetailFragment`.
2. **Adaptive Foldable / Tablet nâng cao (`androidx.window:window-java`):**
   - Nhận diện góc gập bản lề (**Table-top / Book posture**) trên thiết bị gập để tự động căn chỉnh `SlidingPaneLayout` và khung xem trước media.
3. **Tìm kiếm tin nhắn toàn cục với SQLite FTS4 trên Room:**
   - Bổ sung bảng ảo `@Fts4` ánh xạ `MessageEntity` trong Room (nằm trong DB mã hóa SQLCipher) để tìm kiếm tức thì hàng chục nghìn tin nhắn đã đồng bộ thay vì `LIKE` tuần tự.
4. **Thông báo đẩy khi đóng app hoàn toàn (FCM + Deep Link):**
   - Hoàn thiện `FirebaseMessagingService` lưu `fcmToken` vào `/users/{uid}/sessions/{sessionId}`, kèm `PendingIntent` mở thẳng đúng `chatId` (ẩn nội dung preview khi `isSecureMode = true`).
5. **Giám sát hiệu năng & rò rỉ bộ nhớ:**
   - Gắn `LeakCanary` (debug build) để phát hiện memory leak ở `SnapshotListener` / `Adapter`, kết hợp `Firebase Crashlytics` duy trì tỷ lệ Crash-free > 99.5%.

### 6.2. Nâng cao về Bảo mật & Quyền riêng tư
1. **Hội thoại Mật — Mã hóa Đầu cuối E2EE (`FR-07.02`, Google Tink Java):**
   - Sinh cặp khóa **X25519** (khóa riêng bọc bởi Android Keystore qua `Google Tink`, khóa công khai đăng lên `/users/{uid}/device_keys/{deviceId}`).
   - Dẫn xuất khóa phiên `HKDF-SHA256(ECDH(sk_A, pk_B), salt = chatId)` và mã hóa nội dung + tệp bằng **AES-256-GCM** (IV 12-byte ngẫu nhiên); bổ sung màn hình **Safety Number / QR Fingerprint** đối chiếu khóa công khai.
2. **Cưỡng chế quan hệ Bạn bè & Chặn trong `firestore.rules`:**
   - Bổ sung rule cho `/chats/{chatId}` (`type == 'DIRECT'`): chỉ cho phép tạo hoặc gửi tin khi `/friendships/{chatId}` có `status == 'ACCEPTED'` (không bị `BLOCKED`).
3. **Tin nhắn Tự hủy (`FR-07.05`, Disappearing Messages):**
   - Cho phép đặt thời gian tự hủy theo từng hội thoại (`10 giây`, `1 giờ`, `24 giờ`, `7 ngày`), đếm từ lúc `SEEN`, dùng `WorkManager` định kỳ dọn tin hết hạn trên cả Room DB và Firestore.
4. **Quyền riêng tư đối xứng & App Check (`FR-07.04`):**
   - Đồng bộ cờ `privacy.lastSeen` lên `FriendAdapter` và `ChatListAdapter`; áp dụng nguyên tắc đối xứng cho trạng thái *Đã xem (Seen)*.
   - Bật **Firebase App Check (Play Integrity)** chống gọi API trái phép ngoài app chính thức.
5. **Khóa Sinh trắc học theo thời gian chờ (`FR-07.03`, `BiometricPrompt`):**
   - Mở rộng khóa vân tay/khuôn mặt theo timeout (*Ngay lập tức / 1 phút / 5 phút* khi đưa app xuống nền) và bật `FLAG_SECURE` che màn hình trong Recent Apps khi app đang khóa.
6. **Cập nhật hiện diện Offline tức thì & Bảo vệ tìm kiếm người dùng (21/12/2026):**
   - **Presence Offline (`FR-02.04`):** `PresenceDataSource.setOffline(uid, onComplete)` ghi `offline` trước khi huỷ `onDisconnect()` (kèm generation counter chống ghi đè) và chạy trước `signOut()` ở cả 4 luồng đăng xuất/thu hồi phiên.
   - **Chống wildcard LIKE:** Chuẩn hoá từ khoá tìm kiếm bạn bè nội bộ qua `SqlSanitizer.sanitizeLikeQuery(...)` kèm `ESCAPE '\'` trong `FriendDao`.
   - **Tìm kiếm người lạ an toàn (`FR-02.01`):** Ẩn hoàn toàn Email trên `UserSearchAdapter`, chỉ cho tìm Email khi nhập đủ địa chỉ chính xác (`whereEqualTo`), và giới hạn gợi ý Fuzzy (`>= 3` ký tự, trùng chữ đầu, tối đa 5 gợi ý).
   - **Sửa 5 lỗi trọng tâm (Ghi âm/Phát thoại, Thu hồi tin nhắn `<= 24h`, Avatar 1-1 theo `/users/{peerUid}`, Cuộc gọi Agora, Presence RTDB self-heal & Cài đặt quyền riêng tư `lastSeen`):** Đã hoàn tất và xác minh qua `97/97` unit tests (`24` suites) cùng `assembleDebug` & `assembleRelease`.
