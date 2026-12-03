# 🔄 PROSUMERCHAT — AI & DEVELOPER WORKFLOW

> **Hướng dẫn sử dụng:**
> Mỗi khi bắt đầu phiên làm việc mới, tiếp tục phát triển tính năng hoặc sửa lỗi, chỉ cần yêu cầu AI:
> *"Hãy đọc `WORKFLOW.md` và thực hiện [yêu cầu của bạn]"* (Hoặc hệ thống sẽ tự động nạp qua `AGENTS.md`).
>
> **Quy tắc bắt buộc cho AI Agent:**
> 1. Đọc kỹ kiến trúc, phân công package, danh sách file dễ conflict và checklist trạng thái bên dưới trước khi viết hoặc sửa code.
> 2. Tuân thủ nghiêm ngặt quy trình **5 bước thực thi** ở Mục 5.
> 3. **Sau khi hoàn thành mỗi task**, phải cập nhật lại **Mục 6 (Trạng thái hiện tại & Checklist tiến độ)** trong chính file `WORKFLOW.md` này để phiên làm việc sau luôn có ngữ cảnh mới nhất.

---

## 1. Tổng quan Dự án (Project Overview)

- **Tên dự án:** **ProsumerChat** (Ứng dụng nhắn tin di động Prosumer — Môn Lập trình di động, Nhóm 5)
- **Application ID / Namespace:** `com.prosumerchat.app`
- **Ngôn ngữ & Cấu hình Build:**
  - **Java 11 thuần** (Tuyệt đối **KHÔNG** viết code Kotlin cho source app; Room và Glide dùng `annotationProcessor`).
  - `minSdk = 25` (Android 7.1), `targetSdk = 37`, `compileSdk = 37`, Android Gradle Plugin `9.5.1`.
  - Bật sẵn `viewBinding = true` và `buildConfig = true`.
- **Kiến trúc phần mềm:** **MVVM + Clean Repository Pattern (Offline-First)**
  ```text
  UI Layer (Activity / Fragment + ViewBinding)
        │  quan sát (LiveData) / gửi sự kiện
        ▼
  ViewModel Layer (ViewModel / AndroidViewModel)
        │  chỉ gọi Repository (KHÔNG gọi trực tiếp Room/Firebase/Cloudinary)
        ▼
  Repository Layer (Single Source of Truth & Đồng bộ dữ liệu)
       ╱ ╲
      ▼   ▼
  Local Data Source                    Remote Data Source
  (Room DB + SQLCipher + Tink)         (Firebase Auth / Firestore / RTDB / FCM + Cloudinary)
  ```

---

## 2. Tech Stack & Thư viện đã cấu hình

Tất cả thư viện đã được khai báo trong `gradle/libs.versions.toml` và `app/build.gradle.kts`:

| Nhóm chức năng | Công nghệ / Thư viện | Phiên bản | Vai trò trong dự án |
| :--- | :--- | :--- | :--- |
| **UI & Adaptive Layout** | `appcompat`, `activity`, `constraintlayout`, `material`, `slidingpanelayout` | Material `1.14.0`, SlidingPane `1.2.0` | Giao diện Material 3 (Light/Dark theme), khung 2-pane `SlidingPaneLayout` (FR-06.01) |
| **Lifecycle** | `lifecycle-viewmodel`, `lifecycle-livedata`, `lifecycle-runtime` | `2.11.1` | Quản lý state giao diện theo kiến trúc MVVM |
| **Local Database** | `room-runtime`, `room-compiler`, `room-paging` | `2.8.5` | Lưu trữ đệm ngoại tuyến (Offline cache) & Paging |
| **Mã hóa & Bảo mật** | `sqlcipher-android`, `sqlite-android`, `tink-android`, `biometric` | SQLCipher `4.20.0`, Tink `1.24.0`, Biometric `1.1.0` | Mã hóa toàn bộ file DB `prosumerchat.db` bằng SQLCipher; khóa lấy từ Google Tink + Android Keystore; khóa vân tay/sinh trắc học |
| **Backend (Firebase)** | `firebase-bom` (`auth`, `firestore`, `database`, `messaging`, `crashlytics`) | BoM `35.2.0` | Auth (Đăng nhập), Firestore (Users/Friends/Conversations), Realtime DB (Messages), FCM (Push Notification), Crashlytics |
| **Media & Cloud** | `cloudinary-android`, `glide`, `media3-exoplayer`, `media3-ui` | Cloudinary `3.1.3`, Glide `5.0.10`, Media3 `1.11.1` | Nén & upload ảnh/video lên Cloudinary, hiển thị ảnh bằng Glide, phát video/audio bằng ExoPlayer |
| **Phân trang** | `paging-runtime`, `paging-guava` | `3.5.3` | Phân trang danh sách tin nhắn và cuộc trò chuyện |

---

## 3. Cấu trúc Package & Phân công Nhiệm vụ (Ownership Map)

Gốc mã nguồn Java: `app/src/main/java/com/prosumerchat/app/`

### Bảng phân công theo thành viên (Từ `CONTRIBUTING.md`)
| Vai trò | Package phụ trách chính | Thời gian | Phạm vi công việc chính |
| :--- | :--- | :--- | :--- |
| **Dev A** | `ui/auth`, `ui/profile`, `ui/settings`, `security/`, `ChatApplication.java` | Tuần 1–2 | Firebase Auth, Google Tink + Android Keystore, khởi tạo SQLCipher DB, User Profile, Settings, Biometric |
| **Dev B** | `ui/friends`, `ui/search` | Tuần 2–3 | Quản lý danh bạ bạn bè, lời mời kết bạn, tìm kiếm người dùng |
| **Dev C** | `ui/main`, `ui/chatlist`, `ui/chatdetail` | Tuần 1–3 | Khung `SlidingPaneLayout` 2-pane, danh sách hội thoại (Firestore + Room), nhắn tin thời gian thực (RTDB + Room + Paging) |
| **Dev D** | `media/`, `data/remote/cloudinary/` | Tuần 3–4 | Nén ảnh, chọn ảnh/video/camera, upload Cloudinary, FCM Push Notification, lưu cache media |

### Chi tiết các lớp (Classes) quy hoạch theo từng tầng

1. **Application & Security:**
   - `ChatApplication.java`: Khởi tạo `FirebaseApp`, `TinkKeysetManager`, `FirebaseCrashlytics`, `AppDatabase`.
   - `security/TinkKeysetManager.java`: Quản lý AES-GCM keyset trong Android Keystore, sinh `byte[] passphrase` cho SQLCipher và mã hóa SharedPreferences nhạy cảm.
2. **Local Layer (`data/local/room/`):**
   - `AppDatabase.java`: Room Database singleton tích hợp `SupportOpenHelperFactory` (SQLCipher) với tên file `"prosumerchat.db"`.
   - **Entities & DAOs theo từng Dev:**
     - **Dev A:** `UserEntity.java`, `UserDao.java`
     - **Dev B:** `FriendEntity.java`, `FriendDao.java`
     - **Dev C:** `ConversationEntity.java`, `ConversationDao.java`, `MessageEntity.java`, `MessageDao.java` *(dễ conflict nhất)*
     - **Dev D:** `MediaCacheEntity.java`, `MediaCacheDao.java`
3. **Remote Layer (`data/remote/`):**
   - `data/remote/firebase/`:
     - **Dev A:** `AuthDataSource.java`
     - **Dev B:** `FriendDataSource.java`
     - **Dev C:** `MessageDataSource.java` (Firebase RTDB), `ConversationDataSource.java` (Firestore)
     - **Dev D:** `FCMTokenDataSource.java`
   - `data/remote/cloudinary/`:
     - **Dev D:** `CloudinaryDataSource.java`
4. **Repository Layer (`data/repository/`):**
   - **Dev A:** `AuthRepository.java`, `UserRepository.java`
   - **Dev B:** `FriendRepository.java`
   - **Dev C:** `ConversationRepository.java`, `MessageRepository.java`
   - **Dev D:** `MediaRepository.java`
5. **ViewModel Layer (`viewmodel/`):**
   - **Dev A:** `AuthViewModel.java`, `ProfileViewModel.java`
   - **Dev B:** `FriendViewModel.java`, `SearchViewModel.java`
   - **Dev C:** `ChatListViewModel.java`, `ChatDetailViewModel.java`
   - **Dev D:** `MediaViewModel.java`
6. **UI Layer (`ui/`) & Media (`media/`) & Utilities (`util/`):**
   - `ui/main/`: `MainActivity.java` (`activity_main.xml` dùng `SlidingPaneLayout` gồm `#pane_chat_list` và `#pane_chat_detail`).
   - `ui/auth/`: `LoginActivity.java` (`activity_login.xml`), `RegisterActivity.java` (`activity_register.xml`).
   - `ui/profile/`: `ProfileActivity.java` / Fragment.
   - `ui/settings/`: `SettingsActivity.java` / PreferenceFragment.
   - `ui/friends/`: `FriendsActivity.java`, `FriendListFragment.java`, `FriendRequestAdapter.java`.
   - `ui/search/`: `SearchActivity.java` / `SearchFragment.java`, `UserSearchAdapter.java`.
   - `ui/chatlist/`: `ChatListFragment.java`, `ConversationAdapter.java`.
   - `ui/chatdetail/`: `ChatDetailFragment.java`, `MessageAdapter.java`.
   - `media/`: `ImageCompressor.java`, `CloudinaryUploadService.java`, `MediaPickerHelper.java`.
   - `util/` *(dùng chung, chỉ viết static methods hoặc stateless singleton)*: `DateTimeUtil.java`, `NetworkUtil.java`, `ValidationUtil.java`, `PermissionUtil.java`.

---

## 4. Các File Nhạy cảm Dễ Conflict & Quy tắc Bảo mật

### ⚠️ Danh sách File Dễ Conflict (Cần kiểm tra kỹ & cảnh báo trước khi sửa)
| File | Quy tắc bắt buộc khi chỉnh sửa |
| :--- | :--- |
| `app/src/main/AndroidManifest.xml` | Chỉ thêm đúng Activity/Service/Permission cần thiết, giữ nguyên comment phân vùng của các Dev khác. |
| `app/src/main/java/com/prosumerchat/app/data/local/room/AppDatabase.java` | Khi thêm Entity/DAO mới: (1) Thêm class vào `@Database(entities = {...})`, (2) Khai báo abstract DAO, (3) Tăng `version` và viết `Migration` nếu DB đã lên bản trước đó, (4) Báo nhóm. |
| `gradle/libs.versions.toml` & `app/build.gradle.kts` | Không tự ý nâng version hoặc thêm dependency trùng lặp nếu chưa thống nhất. Firebase luôn dùng chung `firebase-bom`. |
| `MessageEntity.java` (khi tạo) | Dev B, C, D cùng đọc/ghi cấu trúc tin nhắn — cần thống nhất schema trước khi sửa trường dữ liệu. |
| `firestore.rules` | Mọi thay đổi rule ảnh hưởng bảo mật của toàn bộ ứng dụng. |

### 🔒 Quy tắc Bảo mật Bắt buộc
1. **KHÔNG BAO GIỜ** commit file `app/google-services.json`, `local.properties`, hoặc keystore (`.jks`, `.keystore`).
2. **KHÔNG BAO GIỜ** hardcode API key, Cloudinary secret (`cloud_name`, `api_key`, `api_secret`), hay SQLCipher passphrase dưới dạng chuỗi cố định trong code Java/XML.
3. Mọi cấu hình bí mật phải đọc từ `BuildConfig` (được inject từ `local.properties` qua `app/build.gradle.kts`) hoặc sinh từ `TinkKeysetManager` (Android Keystore).

---

## 5. Quy trình 5 Bước Thực thi cho AI Agent (Standard Execution Workflow)

Mỗi khi người dùng yêu cầu tiếp tục dự án, thêm tính năng, hoặc sửa lỗi, AI thực hiện tuần tự 5 bước sau:

### Bước 1: Định vị Yêu cầu & Kiểm tra Ngữ cảnh
- Xác định task thuộc phạm vi của **Dev A, Dev B, Dev C hay Dev D** (hoặc task dùng chung).
- Xem **Mục 6 (Checklist Tiến độ)** bên dưới để biết những class nào đã hoàn thành, những class nào còn là stub.
- Chỉ đọc các file liên quan trực tiếp đến task (không cần quét lại toàn bộ project từ đầu).

### Bước 2: Kiểm tra Ràng buộc Kiến trúc & Conflict
- Nếu task cần chạm vào một trong các **File dễ conflict** (Mục 4), thông báo rõ các dòng sẽ thêm/sửa.
- Đảm bảo luồng dữ liệu tuân thủ đúng: `Activity/Fragment (ViewBinding)` ↔ `ViewModel (LiveData)` ↔ `Repository` ↔ `DataSource / Room DAO`.
- Không thực hiện truy vấn Room DB hoặc tác vụ I/O nặng trên Main Thread (sử dụng `ExecutorService` / background thread hoặc callback/LiveData).

### Bước 3: Triển khai Code theo Chuẩn Dự án
- **Java 11 + ViewBinding:** Sử dụng `XxxBinding.inflate(...)`; trong Fragment bắt buộc gán `binding = null` ở `onDestroyView()`, trong Activity gán `binding = null` ở `onDestroy()`.
- **Resource & Giao diện Material 3:**
  - Đặt chuỗi hiển thị tiếng Việt trong `app/src/main/res/values/strings.xml`.
  - Dùng màu động từ Material 3 theme attributes (`?attr/colorPrimary`, `?attr/colorSurface`, `?attr/colorOnSurface`, v.v.) để tự động tương thích cả Light Mode (`values/themes.xml`) và Dark Mode (`values-night/themes.xml`).
- **Room & SQLCipher:** Khi `AppDatabase` có Entity đầu tiên, mở comment `@Database(entities = {...}, version = 1, exportSchema = false)`.

### Bước 4: Kiểm tra Build & Xác thực
- Kiểm tra xem máy đã có file `app/google-services.json` chưa:
  - Nếu **đã có**: chạy `./gradlew assembleDebug` (hoặc `:app:compileDebugJavaWithJavac`) để xác nhận code compile thành công 100%.
  - Nếu **chưa có** `app/google-services.json`: nhắc người dùng tải từ Firebase Console đặt vào `app/google-services.json` (hoặc kiểm tra cú pháp/diagnostics IDE).

### Bước 5: Cập nhật `WORKFLOW.md` & Gợi ý Git
- **Cập nhật ngay Mục 6** của file `WORKFLOW.md` này (đánh dấu `[x]` vào hạng mục vừa làm xong và ghi chú ngắn gọn các file đã tạo/sửa).
- Đề xuất lệnh Git đúng quy ước trong `CONTRIBUTING.md`:
  - Branch: `feat/dev-<a|b|c|d>/<ten-feature>`
  - Commit message: `<feat|fix|refactor|chore|docs>(<auth|chat|friends|media|db|security|build>): <mô tả ngắn gọn>`

---

## 6. Trạng thái Hiện tại & Checklist Tiến độ Dự án (Live Status)

> *AI Agent lưu ý: Luôn cập nhật mục này sau mỗi lần thêm/sửa tính năng để lần làm việc tiếp theo nắm bắt ngay trạng thái mới nhất.*

### 🟢 Những gì đã hoàn thành (Base Skeleton)
- [x] Khởi tạo cấu trúc Gradle, Version Catalog (`gradle/libs.versions.toml`), `app/build.gradle.kts` với đầy đủ thư viện (Firebase BoM, Room, SQLCipher, Tink, Biometric, Glide, Media3, Cloudinary, Material 3, SlidingPaneLayout).
- [x] Cấu hình ProGuard (`app/proguard-rules.pro`) và `.gitignore` chặn `google-services.json` / keystore.
- [x] Thiết lập Material 3 Theme Light & Dark (`colors.xml`, `values/themes.xml`, `values-night/themes.xml`).
- [x] Tạo khung `AndroidManifest.xml` với các quyền cơ bản (`INTERNET`, `POST_NOTIFICATIONS`, `USE_BIOMETRIC`, `CAMERA`, `RECORD_AUDIO`, `READ_MEDIA_*`) và khai báo `ChatApplication`, `MainActivity`, `LoginActivity`, `RegisterActivity`.
- [x] Tạo khung `AppDatabase.java` (Singleton với SQLCipher `SupportOpenHelperFactory`, đang chờ Entity đầu tiên để bật `@Database`).
- [x] Tạo khung stub cho `ChatApplication.java`, `TinkKeysetManager.java`, `MainActivity.java` (`activity_main.xml` 2-pane `SlidingPaneLayout`), `LoginActivity.java` (`activity_login.xml`), `RegisterActivity.java` (`activity_register.xml`).

### 🟡 Công việc cần làm tiếp theo theo từng vai trò (TODO Backlog)

#### 👤 Dev A — Auth, Security, User Profile & Settings (Tuần 1–2)
- [ ] **Cấu hình môi trường:** Đặt `app/google-services.json` vào máy local.
- [x] **`security/TinkKeysetManager.java` & `SecurePreferencesManager.java`:** Đã implement trên nhánh `feat/devA-nminh-core` (AES-GCM keyset Android Keystore + raw 256-bit SQLCipher passphrase).
- [x] **`ChatApplication.java`:** Đã khởi tạo `FirebaseApp`, `FirebaseCrashlytics`, `TinkKeysetManager`, pre-warm `AppDatabase` trên `AppExecutors.diskIO()`, gắn `FriendRepository.getInstance().attachDao(db.friendDao())` và khôi phục ngôn ngữ VI/EN.
- [x] **Room (`data/local/room/`):** Đã gộp `ChatEntity`, `MessageEntity`, `OutboxEntity`, `ReceiptEntity` (Dev C), `UserEntity` (Dev A), `FriendEntity` (Dev B) vào `AppDatabase.java` (`version = 4`, kèm `MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`).
- [x] **Remote, Repo & UI Auth:** Đã có `FirebaseAuthDataSource`, `AuthRepository`, `SessionManager`, `AuthViewModel`, `LoginActivity`, `RegisterActivity`, `VerifyEmailActivity`, `ForgotPasswordActivity`.
- [ ] **UI Profile & Settings (`ui/profile/`, `ui/settings/`):** Tạo `ProfileActivity`, `ProfileViewModel`, `SettingsActivity` (bao gồm tùy chọn khóa Biometric) và đăng ký vào `AndroidManifest.xml`.

#### 👥 Dev B — Friends & Search (Tuần 1–3)
- [x] **Room (`data/local/room/`) — Giai đoạn 2 (Tuần 1):** Đã tạo `FriendEntity.java` (bảng `friends` với 4 trạng thái `PENDING_SENT`, `PENDING_RECEIVED`, `ACCEPTED`, `BLOCKED`) và `FriendDao.java` (đầy đủ query LiveData cho bạn bè, lời mời đến/đi, đếm badge, tìm kiếm offline).
- [x] **Đăng ký vào `AppDatabase.java` & `ChatApplication.java` (Tuần 2 — nhánh `phusy_code`):** Đã thêm `FriendEntity.class` + `public abstract FriendDao friendDao();`, nâng `AppDatabase` lên `version = 2` kèm `MIGRATION_1_2` và gắn `FriendRepository.getInstance().attachDao(db.friendDao())` trong `ChatApplication.onCreate()` (tự đồng bộ và chuyển LiveData sang Room không race condition).
- [x] **Giao diện XML (`res/layout/`, `res/values*/strings.xml`, `res/drawable/`, `res/menu/`) — Giai đoạn 3 (Tuần 1):** Đã thiết kế đầy đủ layout Material 3 Light/Dark và chuỗi song ngữ VI/EN (`values`, `values-vi`, `values-en`) cho Friends & Search.
- [x] **UI Classes & Adapters (`ui/friends/`, `ui/search/`) — Giai đoạn 4 (Tuần 1–2):** Đã tạo `FriendsActivity.java` (TabLayout + BadgeDrawable), `FriendRequestsFragment.java` (chip Đã nhận/Đã gửi), `FriendListFragment.java` (lọc offline + xác nhận Hủy kết bạn/Chặn), `FriendRequestAdapter.java`, `FriendAdapter.java`, `SearchActivity.java`, `UserSearchAdapter.java` (hiển thị `@username • email`) và đăng ký vào `AndroidManifest.xml`.
- [x] **Remote, Repo & ViewModel (Tuần 2):** Đã tạo `UserSearchModel.java`, `FriendshipMapper.java`, `FriendDataSource.java` (truy vấn tiền tố `/users` bằng `startAt`/`endAt` đồng bộ schema Dev A theo `@username` / `email` / `displayName`, realtime listener & transaction trên `/friendships`), `FriendRepository.java` (Room SQLCipher + `AppExecutors.diskIO()` + `AuthStateListener` tự dọn cache khi đăng xuất), `UiMessage.java` (song ngữ VI/EN toàn bộ thông báo/lỗi), `FriendViewModel.java`, `SearchViewModel.java` (debounce `300ms` + chống race condition + `MediatorLiveData`), `firestore.rules`, nút mở nhanh Friends/Search trong `MainActivity` và `FriendshipMapperTest.java`.
- [x] **Presence RTDB & Typing Indicator RTDB (Tuần 2 — Chặng 1):** Đã tạo `PresenceModel.java`, `PresenceTypingPolicy.java` (throttle `2s`, auto-clear `4.5s`, lọc stale `10s`), `PresenceDataSource.java` (`.info/connected` + `onDisconnect()` trên `/presence/{uid}`), `TypingDataSource.java` (`/typing/{chatId}/{uid}` + `onDisconnect().removeValue()`), `PresenceRepository.java` (tích hợp `ProcessLifecycleOwner` + `AuthStateListener` trong `ChatApplication`), `TypingIndicatorManager.java` (hook `observeTypingUsers` / `onLocalUserTyping` / `formatTypingLabel` sẵn sàng cho `ChatDetailFragment` của Dev C), hiển thị chấm xanh Online / Last seen trên `FriendAdapter` (`item_friend.xml`), `database.rules.json` và `PresenceTypingPolicyTest.java`.

#### 💬 Dev C — Main SlidingPane, Chat List & Chat Detail (Tuần 1–3)
- [x] **UI Main (`ui/main/`):** Đã merge `MainActivity.java` 2-pane `SlidingPaneLayout` (gắn sẵn `ChatListFragment`, `ChatDetailFragment`, `OutboxNetworkMonitor` và Toolbar mở nhanh Friends/Search của Dev B).
- [x] **UI Chat List (`ui/chatlist/`):** Đã merge `ChatListFragment.java`, `ChatListAdapter.java`, `ChatListViewModel.java`.
- [x] **UI Chat Detail (`ui/chatdetail/`):** Đã merge `ChatDetailFragment.java`, `MessageAdapter.java`, `ChatDetailViewModel.java` và đấu nối hook `observeTypingStatus` với `TypingIndicatorManager` (Dev B).
- [x] **Room (`data/local/room/`):** Đã merge `ChatEntity`, `ChatDao`, `MessageEntity`, `MessageDao` (Paging 3), `OutboxEntity`, `OutboxDao`, `ReceiptEntity`, `ReceiptDao` vào `AppDatabase` v4.
- [x] **Repository & Outbox:** Đã merge `ChatRepository`, `MessageRepository`, `OutboxWorker`, `OutboxScheduler`, `OutboxNetworkMonitor`, `firestore.rules` (gộp Dev A + B + C) và `OutboxAndChatRepositoryTest.java`.

#### 🖼️ Dev D — Media, Cloudinary & FCM Notifications (Tuần 3–4)
- [ ] **Room (`data/local/room/`):** Tạo `MediaCacheEntity.java`, `MediaCacheDao.java` và đăng ký vào `AppDatabase.java`.
- [ ] **Cloudinary & Media (`media/`, `data/remote/cloudinary/`):** Cấu hình `BuildConfig` cho Cloudinary từ `local.properties`; tạo `CloudinaryDataSource.java`, `ImageCompressor.java`, `CloudinaryUploadService.java`, `MediaPickerHelper.java`.
- [ ] **FCM (`data/remote/firebase/`):** Tạo `FCMTokenDataSource.java` và Service nhận thông báo đẩy, đăng ký vào `AndroidManifest.xml`.
- [ ] **Repo & ViewModel:** Tạo `MediaRepository.java`, `MediaViewModel.java`.

#### 🛠️ Dùng chung (`util/`)
- [ ] Tạo các lớp tiện ích stateless khi cần: `DateTimeUtil.java`, `NetworkUtil.java`, `ValidationUtil.java`, `PermissionUtil.java`.
