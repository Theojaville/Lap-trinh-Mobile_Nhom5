# WORKFLOW — ProsumerChat (Lịch sử tiến độ triển khai)

> Quy ước: Chỉ **append** các đợt cập nhật mới vào cuối file, không ghi đè lịch sử các lần cập nhật trước.

---

## Đợt cập nhật — 09/12/2026 10:37 (+07:00)

**Nhánh làm việc:** `feat/dev-b/full-code`  
**Kiểm thử xác minh:** `./gradlew testDebugUnitTest` — **BUILD SUCCESSFUL** (56/56 JVM unit tests pass, bao gồm `PublicProfilePolicyTest` và `GroupRbacPolicyTest`).

### 1. Danh sách công việc đã hoàn thành (Việc 1 → Việc 7)

#### Việc 1 — Nối nút "Nhắn tin" sang tạo/mở phòng chat 1-1 thật
- **Mã SRS liên quan:** `FR-02.02`, `FR-02.03`
- **Trạng thái:** `Done`
- **Các file đã thêm/sửa:**
  - `app/src/main/java/com/prosumerchat/app/data/remote/firebase/FriendDataSource.java` — bổ sung mã lỗi `ERR_NOT_FRIENDS`.
  - `app/src/main/java/com/prosumerchat/app/viewmodel/UiMessage.java` — ánh xạ `ERR_NOT_FRIENDS` và `ERR_PIN_LIMIT_REACHED` sang chuỗi đa ngôn ngữ VI/EN.
  - `app/src/main/java/com/prosumerchat/app/data/repository/ChatRepository.java` — bổ sung `getInstance(Context)`, `openOrCreateDirectChat(...)` (tính `chatId = minUid_maxUid`, kiểm tra Room `FriendDao` trước rồi fallback Firestore `/friendships/{chatId}` chấp nhận `ACCEPTED`/`FRIEND`, kiểm tra/tạo mới `/chats/{chatId}` với `type = "DIRECT"`, `memberIds`, `memberProfiles`, `unreadCount`, đồng bộ `ChatEntity` vào Room) và `startUserChatsSync()` đồng bộ realtime danh sách hội thoại vào Room.
  - `app/src/main/java/com/prosumerchat/app/ui/main/MainActivity.java` — bổ sung `createOpenChatIntent(...)`, xử lý `EXTRA_OPEN_CHAT_ID`/`EXTRA_OPEN_CHAT_TITLE` trong `onCreate` & `onNewIntent` để mở `ChatDetailFragment` trên `SlidingPaneLayout`, kích hoạt `startUserChatsSync()`.
  - `app/src/main/java/com/prosumerchat/app/viewmodel/FriendViewModel.java` & `app/src/main/java/com/prosumerchat/app/ui/friends/FriendListFragment.java` — thay `openChatPlaceholder` bằng `openDirectChat(...)` và điều hướng thật sang `MainActivity`.
  - `app/src/main/java/com/prosumerchat/app/viewmodel/PublicProfileViewModel.java` & `app/src/main/java/com/prosumerchat/app/ui/friends/PublicProfileActivity.java` — thay Snackbar tạm bằng `openDirectChat()` và điều hướng thật sang `MainActivity`.
  - `app/src/main/res/values/strings.xml`, `app/src/main/res/values-vi/strings.xml`, `app/src/main/res/values-en/strings.xml` — xóa hoàn toàn chuỗi tạm `friends_chat_not_ready`.

#### Việc 2 — Hiện chấm xanh Online trên danh sách hội thoại
- **Mã SRS liên quan:** `FR-02.04`, `FR-07.04`
- **Trạng thái:** `Done`
- **Các file đã thêm/sửa:**
  - `app/src/main/java/com/prosumerchat/app/data/repository/PresenceRepository.java` — nâng cấp theo dõi theo scope (`SCOPE_CHAT_LIST`, `SCOPE_FRIENDS`, `SCOPE_DEFAULT`) với giới hạn `MAX_WATCHED_USERS_PER_SCOPE = 80` theo NFR và hàm `clearWatchedUserIds(scopeKey)` tránh leak/ghi đè listener giữa các màn hình.
  - `app/src/main/res/layout/item_chat.xml` — thêm `view_online_dot` (`bg_online_indicator`) trên avatar.
  - `app/src/main/java/com/prosumerchat/app/ui/chatlist/ChatListViewModel.java` — subscribe `PresenceRepository` cho các hội thoại `DIRECT` đang hiển thị, kết hợp bộ lọc quyền riêng tư đối xứng `PublicProfilePolicy.canViewPresence(...)` và trạng thái bạn bè, có `startPresenceObservation()` / `stopPresenceObservation()`.
  - `app/src/main/java/com/prosumerchat/app/ui/chatlist/ChatListAdapter.java` — cập nhật chấm xanh theo payload cục bộ (`PAYLOAD_ONLINE_STATUS`) cùng `ListAdapter`/`DiffUtil` để không giật danh sách hay tải lại ảnh.
  - `app/src/main/java/com/prosumerchat/app/ui/chatlist/ChatListFragment.java` — gắn observer và hủy subscribe đúng vòng đời `onStart` / `onStop` / `onDestroyView`.

#### Việc 3 — Hiện Online/Last seen & tiêu đề chat 1-1 mở từ/tới `PublicProfileActivity`
- **Mã SRS liên quan:** `FR-02.03`, `FR-02.04`, `FR-07.04`
- **Trạng thái:** `Done`
- **Các file đã thêm/sửa:**
  - `app/src/main/java/com/prosumerchat/app/util/PresenceUiFormatter.java` *(thêm mới)* — chuẩn hóa định dạng thời gian tương đối Online / Last seen dùng chung cho `PublicProfileActivity`, `FriendAdapter` và `ChatDetailFragment`.
  - `app/src/main/java/com/prosumerchat/app/ui/chatdetail/ChatDetailViewModel.java` — trích xuất `directPeerUid`, quan sát `PresenceRepository.observeUserPresence(peerUid)`, quan sát `privacy.lastSeen` của cả 2 phía + trạng thái quan hệ để tính `canShowPeerPresence`.
  - `app/src/main/java/com/prosumerchat/app/ui/chatdetail/ChatDetailFragment.java` — hiển thị Online / "Hoạt động X phút trước" trên subtitle toolbar của chat 1-1 (có lọc quyền riêng tư FR-07.04) và bấm tiêu đề/toolbar chat 1-1 mở `PublicProfileActivity.createIntent(...)`.

#### Việc 4 — Lọc quyền riêng tư `privacy.lastSeen` thống nhất trên `FriendAdapter`, `ChatListAdapter`, `ChatDetailFragment` và `PublicProfileActivity`
- **Mã SRS liên quan:** `FR-02.04`, `FR-07.04`
- **Trạng thái:** `Done`
- **Các file đã thêm/sửa:**
  - `app/src/main/java/com/prosumerchat/app/data/remote/firebase/PublicProfilePolicy.java` — mở rộng `normalizePrivacyLevel(...)` hỗ trợ cả tiếng Việt (`"Mọi người"` / `"Chỉ bạn bè"` / `"Không ai cả"`) và enum tiếng Anh (`EVERYONE` / `FRIENDS` / `NOBODY`); bổ sung `extractLastSeenPrivacy(...)`, `extractDirectChatPeerUid(...)` và hàm dùng chung `canViewPresence(viewerPrivacy, targetPrivacy, isFriend)` áp dụng quy tắc đối xứng FR-07.04.
  - `app/src/main/java/com/prosumerchat/app/data/remote/firebase/PublicProfileDataSource.java` & `app/src/main/java/com/prosumerchat/app/data/repository/PublicProfileRepository.java` — bổ sung `listenUserLastSeenPrivacy`, `fetchUsersLastSeenPrivacy` (chia batch 10 phần tử + cache 60s), `observeCurrentUserLastSeenPrivacy`, `observeUserLastSeenPrivacy`.
  - `app/src/main/java/com/prosumerchat/app/ui/friends/FriendAdapter.java` & `app/src/main/java/com/prosumerchat/app/ui/friends/FriendListFragment.java` — lọc Online/Last seen bằng `PublicProfilePolicy.canViewPresence(...)` trước khi bind từng bạn bè.
  - `app/src/main/java/com/prosumerchat/app/ui/friends/PublicProfileActivity.java` — đồng bộ dùng `PublicProfilePolicy.canViewPresence(...)` và `PresenceUiFormatter`.
  - `app/src/test/java/com/prosumerchat/app/data/remote/firebase/PublicProfilePolicyTest.java` — bổ sung unit test cho chuẩn hóa nhãn VI/EN, quy tắc đối xứng `canViewPresence`, `extractLastSeenPrivacy`, `extractDirectChatPeerUid`.

#### Việc 5 — Cưỡng chế rule kiểm tra đã kết bạn khi tạo chat `DIRECT` trong `firestore.rules`
- **Mã SRS liên quan:** `FR-02.02`
- **Trạng thái:** `Done nhưng cần review thêm` *(cần chạy Firebase Emulator / deploy lên Firebase Console để xác minh thực tế với 2 tài khoản thật)*
- **Các file đã thêm/sửa:**
  - `firestore.rules` — bổ sung `canonicalPairId(uidA, uidB)`, `friendshipPath(pairId)`, `isAcceptedFriendship(...)` và `isValidDirectChatCreate(chatId, data)`.

#### Việc 6 — Tạo nhóm chat & Phân quyền RBAC 3 cấp
- **Mã SRS liên quan:** `FR-04.01`
- **Trạng thái:** `Done nhưng cần review thêm` *(luồng upload ảnh đại diện nhóm dùng `AvatarUploadManager` phụ thuộc cấu hình `CLOUDINARY_CLOUD_NAME` / unsigned preset trong `local.properties` và cần test end-to-end với Firestore Rules sau khi deploy)*
- **Các file đã thêm/sửa:**
  - `app/src/main/java/com/prosumerchat/app/data/remote/firebase/GroupRbacPolicy.java` — bổ sung `canDisbandGroup`, `canDeleteViolatingMessage`, `isEncryptionAllowed`.
  - `app/src/main/java/com/prosumerchat/app/data/remote/firebase/GroupDataSource.java` — hỗ trợ `avatarUrl` khi tạo nhóm, bổ sung `updateGroupAvatar`, `deleteViolatingMessage`, sửa `fetchUserDisplayProfiles` chia batch 10 để hỗ trợ nhóm > 10 thành viên.
  - `app/src/main/java/com/prosumerchat/app/data/repository/GroupRepository.java` — bổ sung upload ảnh đại diện nhóm qua `AvatarUploadManager` trên `ioExecutor` (cắt vuông 1:1 + nén WebP + Cloudinary), `updateGroupAvatar`, `deleteViolatingMessage`, bảo toàn các cờ Room cục bộ (`isPinned`/`isMuted`/`isArchived`/`isWorkTab`) khi `persistGroupSync`.
  - `app/src/main/res/layout/activity_create_group.xml`, `app/src/main/java/com/prosumerchat/app/viewmodel/CreateGroupViewModel.java`, `app/src/main/java/com/prosumerchat/app/ui/group/CreateGroupActivity.java` — bổ sung chọn ảnh đại diện nhóm tùy chọn (`PickVisualMedia`) kèm xem trước.
  - `app/src/main/res/layout/activity_group_info.xml`, `app/src/main/java/com/prosumerchat/app/viewmodel/GroupInfoViewModel.java`, `app/src/main/java/com/prosumerchat/app/ui/group/GroupInfoActivity.java` — hiển thị avatar nhóm, bổ sung nút *Đổi ảnh nhóm* (OWNER) và nút *Giải tán nhóm* (OWNER), giữ nguyên quy tắc chặn OWNER rời nhóm trực tiếp khi còn thành viên khác.
  - `app/src/test/java/com/prosumerchat/app/data/remote/firebase/GroupRbacPolicyTest.java` — bổ sung unit test cho `canDisbandGroup`, `canDeleteViolatingMessage`, `isEncryptionAllowed`.
  - `firestore.rules` — tách rõ phân quyền 3 cấp `OWNER` / `MODERATOR` / `MEMBER`.

#### Việc 7 — Quản trị hội thoại nhóm, Ghim tin nhắn & Announcement Mode
- **Mã SRS liên quan:** `FR-04.02`
- **Trạng thái:** `Done`
- **Các file đã thêm/sửa:**
  - `app/src/main/res/layout/fragment_chat_detail.xml` — bổ sung nút `btn_pinned_more` trên Sticky Banner để vừa bấm banner cuộn thẳng tới tin gốc, vừa xem/quản lý danh sách tối đa 5 tin ghim.
  - `app/src/main/java/com/prosumerchat/app/ui/chatdetail/MessageAdapter.java` — bổ sung `OnMessageLongClickListener` trên bong bóng tin nhắn và `findPositionByMessageId(String)` để cuộn tới tin gốc.
  - `app/src/main/java/com/prosumerchat/app/ui/chatdetail/ChatDetailViewModel.java` — bổ sung `pinMessage`, `deleteViolatingMessage`, kiểm tra phân quyền RBAC và chặn gửi tin ở tầng ViewModel khi nhóm bật `isAnnouncementOnly` đối với `MEMBER`.
  - `app/src/main/java/com/prosumerchat/app/ui/chatdetail/ChatDetailFragment.java` — gắn menu nhấn giữ tin nhắn (*Ghim/Bỏ ghim tin nhắn*, *Xóa tin vi phạm* cho OWNER/MODERATOR), bấm Sticky Banner cuộn tới tin gốc (tự nạp thêm lịch sử cũ nếu tin chưa nằm trong trang hiện tại), và bảo đảm hội thoại `GROUP` luôn ở chế độ văn bản thường (không áp dụng `FLAG_SECURE`/E2EE).
  - `app/src/main/java/com/prosumerchat/app/ui/chatlist/ChatListAdapter.java` — bảo đảm preview hội thoại `GROUP` luôn là văn bản thường.
  - `app/src/main/res/values/strings.xml`, `app/src/main/res/values-vi/strings.xml`, `app/src/main/res/values-en/strings.xml` — đồng bộ đầy đủ chuỗi song ngữ VI/EN cho các thao tác nhóm/ghim/xóa tin vi phạm.

---

### 2. Các rule Firestore đã thêm/sửa trong `firestore.rules`

| Rule / Helper | Phạm vi | Mô tả ngắn |
| :--- | :--- | :--- |
| `canonicalPairId(uidA, uidB)` & `isAcceptedFriendship(...)` | `/chats/{chatId}` (`create`) | Cưỡng chế chat 1-1 (`type == 'DIRECT'`) phải có `chatId == minUid_maxUid` theo thứ tự từ điển, đúng 2 UID khác nhau, có `request.auth.uid` và tồn tại `/friendships/{chatId}` với `status in ['ACCEPTED', 'FRIEND']`. |
| `isValidSavedChatCreate(...)` | `/chats/{chatId}` (`create`) | Kho lưu trữ cá nhân (`SAVED`) bắt buộc có `chatId == 'saved_' + uid` và `memberIds == [uid]`. |
| `isValidGroupChatCreate(data)` | `/chats/{chatId}` (`create`) | Nhóm (`GROUP`) yêu cầu `memberIds.size() >= 3`, người tạo là `OWNER`, tên nhóm 1–60 ký tự, `isSecureMode == false` (plaintext) và `avatarUrl` (nếu có) là URL Cloudinary hợp lệ. |
| `isNonOwnerSelfLeaving(...)` | `/chats/{chatId}` (`update`) | Cho phép `MEMBER` và `MODERATOR` tự rời nhóm (xóa đúng chính mình khỏi `memberIds`/`memberRoles`), đồng thời **chặn `OWNER` rời trực tiếp** khi chưa chuyển quyền. |
| `isModeratorAddingMembers(...)` & `isModeratorRemovingMember(...)` | `/chats/{chatId}` (`update`) | Giới hạn `MODERATOR` chỉ được thêm thành viên mới (không đổi vai trò thành viên cũ) hoặc xóa thành viên có vai trò `MEMBER` (không xóa được `OWNER` hay `MODERATOR` khác, không sửa tên/ảnh/Announcement Mode). |
| `isOwnerManagingGroup(...)` | `/chats/{chatId}` (`update`) | Cho phép `OWNER` đổi tên/ảnh nhóm (Cloudinary), quản lý thành viên, bổ nhiệm/bãi nhiệm `MODERATOR`, bật/tắt `isAnnouncementOnly`, chuyển quyền `OWNER`, đồng thời giữ `isSecureMode == false` và không tự xóa mình khi còn là `OWNER`. |
| `allow delete` trên `/chats/{chatId}` | `/chats/{chatId}` (`delete`) | Thu hẹp quyền giải tán nhóm: chỉ duy nhất `OWNER` của phòng `GROUP` được xóa (trước đó `MODERATOR` cũng xóa được). |
| `canSendToChat(chatId)` & `update`/`delete` trên `/messages/{messageId}` | `/chats/{chatId}/messages/{messageId}` | Chặn `MEMBER` tạo tin nhắn khi `isAnnouncementOnly == true`; cho phép `OWNER`/`MODERATOR` thu hồi/xóa tin vi phạm. |
| `/chats/{chatId}/pins/{messageId}` | Subcollection `pins` | Thành viên nhóm được `read`; chỉ `OWNER`/`MODERATOR` được `create`/`update`/`delete`. |

---

### 3. Những điểm còn cần làm tiếp / Phụ thuộc phần khác

1. **Deploy Security Rules lên Firebase:** Cần publish `firestore.rules` và `database.rules.json` lên Firebase Console (hoặc chạy Firebase Rules Emulator test) trước khi kiểm thử end-to-end trên 2 thiết bị thật.
2. **Kiểm tra giới hạn tối đa 5 tin ghim ở mức server (tùy chọn):** Hiện giới hạn 5 tin ghim được kiểm tra nguyên tử ở client/repository (`GroupDataSource.pinMessage` đọc danh sách `/pins` trước khi ghi) vì Firestore Security Rules v2 không hỗ trợ đếm số document trong một subcollection. Nếu cần cưỡng chế tuyệt đối phía server, có thể bổ sung trường `pinnedMessageIds` (array, `size() <= 5`) trên document `/chats/{chatId}` ở bước nâng cấp sau.
3. **Đồng bộ tên màn hình Cài đặt Quyền riêng tư (Dev A):** Khi Dev A hoàn thiện màn `SettingsActivity` ghi trường `privacy.lastSeen` (hoặc `privacy.lastSeenVisibility`) lên `/users/{uid}`, toàn bộ 4 màn hình (`FriendAdapter`, `ChatListAdapter`, `ChatDetailFragment`, `PublicProfileActivity`) sẽ tự động phản hồi realtime theo đúng quy tắc đối xứng `FR-07.04`.
4. **Cấu hình Cloudinary cho ảnh đại diện nhóm:** Cần điền `CLOUDINARY_CLOUD_NAME` và unsigned upload preset trong `local.properties` trên máy build để upload ảnh nhóm thành công lên Cloudinary.
5. **Thư mục `prosumerchat/` chưa theo dõi (untracked):** Repo hiện có sẵn một thư mục `prosumerchat/` chưa nằm trong git từ trước; toàn bộ code trong đợt này được chỉnh sửa đúng trong module `:app` gốc theo `settings.gradle.kts`.
