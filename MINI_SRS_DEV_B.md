# MINI SRS & BÁO CÁO TIẾN ĐỘ — DEV B (FRIENDS, SEARCH, PRESENCE & TYPING)

**Dự án:** ProsumerChat (Lập trình Mobile — Nhóm 5)  
**Phân hệ phụ trách:** Dev B (Phú Sỹ) — Mạng lưới Bạn bè, Tìm kiếm người dùng, Realtime Presence & Typing Indicator  
**Tài liệu tham chiếu:** `SRS_AppMobile_v2.4.md` (Phân hệ 2 `FR-02`, một phần Phân hệ 3 `FR-03.05`)  
**Cập nhật:** 07/12/2026  
**Nhánh làm việc:** `feat/dev-b/presence-typing-public-profile` *(dựa trên nền hợp nhất A+B+C+D commit `49abc82`)*

---

## 1. TỔNG QUAN TIẾN ĐỘ

| Mã SRS | Chức năng | Ưu tiên | Trạng thái | Tiến độ | Ghi chú |
| :--- | :--- | :---: | :---: | :---: | :--- |
| **FR-02.01** | Tìm kiếm người dùng theo tiền tố & Fuzzy tiếng Việt | Must-Have | Hoàn thành | 100% | Debounce 300ms, `startAt/endAt` Firestore + Fuzzy Damerau-Levenshtein (gõ `dunh` → Đinh/Định/Dung/Dũng), chặn tài khoản chưa xác minh email |
| **FR-02.02** | Quản lý Danh bạ, Lời mời & Đã chặn | Must-Have | Hoàn thành | 95% | Đủ 3 tab (**Bạn bè**, **Lời mời**, **Đã chặn & Bỏ chặn**), hiển thị Biệt danh, lọc tiếng Việt không dấu/Fuzzy, Room SSOT; còn nối nút *Nhắn tin* sang Dev C |
| **FR-02.03** | Xem Hồ sơ người khác (`PublicProfileActivity`) | Must-Have | Hoàn thành | 95% | Mở từ Danh bạ/Tìm kiếm/Lời mời; Avatar phóng to, Biệt danh, Nhóm chung, Shared Media, nút kết bạn thích ứng, Chặn, Báo cáo `/reports`, lọc quyền riêng tư; còn nối nút *Nhắn tin* & click từ toolbar chat Dev C |
| **FR-02.04** | Trạng thái hiện diện Realtime (RTDB Presence) | Should-Have | Hoàn thành | 90% | Đã xong `.info/connected`, `onDisconnect()`, hiển thị trên `FriendAdapter` & `PublicProfileActivity`; chờ gắn `ChatListAdapter` (Dev C) & lọc `privacy` trên `FriendAdapter` (Dev A) |
| **FR-03.05** | Trạng thái Đang gõ phím (RTDB Typing Indicator) | Should-Have | Hoàn thành | 100% | Đã gắn hoàn chỉnh `TypingIndicatorManager` vào `ChatDetailViewModel` & `ChatDetailFragment` |
| **Infra** | Tích hợp Merge A+B+C+D & sửa SQLCipher/Gradle | Bắt buộc | Hoàn thành | 100% | Thống nhất khởi tạo SQLCipher/Tink ở `ChatRepository`/`Outbox`, bỏ `org.gradle.java.home` cứng |

**Ước tính tổng tiến độ phần việc Dev B:** **~96%** (đã hoàn tất **100% toàn bộ hạng mục độc lập** của Dev B; phần còn lại là các điểm nối sang Dev C / Dev A và deploy Security Rules).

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

### 3.2. Firebase Realtime Database (`database.rules.json`)
- `/presence/$uid`: `auth != null` được đọc; chỉ chính chủ (`auth.uid === $uid`) được ghi đúng kiểu `online`, `state`, `lastSeen`.
- `/typing/$chatId/$uid`: `auth != null` được đọc; chỉ chính chủ (`auth.uid === $uid`) được ghi/xóa đúng kiểu `isTyping`, `updatedAt`.

### 3.3. Room Database cục bộ (`AppDatabase` v4)
- Bảng `friends` (`FriendEntity` + `FriendDao`, `MIGRATION_3_4`): không cần tăng version DB khi bổ sung `STATUS_BLOCKED_BY_OTHER` và `getBlockedUsers()`.

---

## 4. KIỂM THỬ & XÁC MINH

- **Unit Tests (JVM — JUnit 4):**
  - `app/src/test/java/com/prosumerchat/app/data/remote/firebase/FriendshipMapperTest.java` — kiểm thử chuẩn hóa tiền tố, ánh xạ 2 chiều `/friendships`, phân biệt chiều chặn (`STATUS_BLOCKED` vs `STATUS_BLOCKED_BY_OTHER`), bỏ dấu tiếng Việt (`stripVietnameseDiacritics`), lọc theo biệt danh và **Fuzzy Search (`dunh` → Đinh/Định/Dung/Dũng)**.
  - `app/src/test/java/com/prosumerchat/app/data/remote/firebase/PresenceTypingPolicyTest.java` — kiểm thử throttle 2s, parse Online/Offline, lọc user đang gõ và stale window 10s.
  - `app/src/test/java/com/prosumerchat/app/data/remote/firebase/PublicProfilePolicyTest.java` — kiểm thử chuẩn hóa/ưu tiên biệt danh, lọc quyền riêng tư `EVERYONE`/`FRIENDS`/`NOBODY`, validation lý do báo cáo và `buildDirectChatId`.

---

## 5. HẠNG MỤC CÒN LẠI (TÍCH HỢP LIÊN PHÂN HỆ)

1. **Nối nút "Nhắn tin" thật sang Dev C:** thay `openChatPlaceholder()` trong `FriendListFragment` và `PublicProfileActivity` bằng tạo/mở phòng chat 1-1 thật trên `MainActivity` / `ChatDetailFragment`.
2. **Hiển thị Online & mở `PublicProfileActivity` trong màn Chat (Dev C):** gắn chấm xanh Online lên `ChatListAdapter`, hiển thị Online/Last seen và click mở hồ sơ trên toolbar `ChatDetailFragment`.
3. **Rule kết bạn khi tạo chat 1-1 (`FR-02.02`):** bổ sung điều kiện kiểm tra `/friendships/{chatId}` có `status == 'ACCEPTED'` khi tạo chat `DIRECT` trong `firestore.rules`.
4. **Quyền riêng tư trên `FriendAdapter` (`FR-07.04`):** đồng bộ đọc cờ `privacy.lastSeen` cùng màn Settings của Dev A.
5. **Deploy Security Rules:** publish `firestore.rules` và `database.rules.json` lên Firebase Console trước khi test 2 máy thật.
