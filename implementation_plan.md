# Kế hoạch Triển khai Gọi thoại & Gọi video 1-1 (Agora RTC + Firestore + FCM + Vercel)

Kế hoạch này cụ thể hóa **Thẻ 9 — Phương án B** từ [NewFeature.md](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/NewFeature.md#L290-L430) theo 3 quyết định kiến trúc bạn đã chốt:
1. **Phạm vi:** Triển khai trọn gói **Gọi thoại & Gọi video 1-1** (chỉ giữa 2 người đã kết bạn, không bị chặn).
2. **RTC Engine:** **Agora RTC SDK** (đang dùng `io.agora.rtc:full-rtc-basic:4.6.4`) — 100% Java API, vượt NAT/4G toàn cầu ổn định. Nhật ký dự án ghi đã xác nhận `.so` căn trang **16 KB**.
3. **Đổ chuông nền & Bảo mật Token:** **Server nhỏ trên Vercel (gói Hobby miễn phí)** gửi FCM Data ưu tiên cao đánh thức máy nhận ngay cả khi app đã bị đóng hẳn, đồng thời cấp **Agora RTC Token** để không lộ `App Certificate` trong APK. Firebase **giữ nguyên gói Spark**, không cần nâng Blaze.

> [!IMPORTANT]
> Toàn bộ mã nguồn Android tuân thủ nghiêm ngặt quy chuẩn tại [AGENTS.md](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/AGENTS.md): **100% Java 11 + XML (Material 3) + ViewBinding + MVVM**, giữ nguyên **Room v8** (không đổi schema DB, tránh xung đột migration với các thẻ khác), chuỗi đa ngôn ngữ đủ 3 bộ (`values`, `values-vi`, `values-en`) và đồng bộ tuyệt đối với bảng màu **OTTER Flat Minimalist** tại [colors.xml](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/res/values/colors.xml).

---

## 1. Kiến trúc Tổng thể & Luồng Báo hiệu

### 1.1. Sơ đồ Thành phần Hệ thống

```mermaid
flowchart LR
    subgraph Caller["Máy Gọi (Android - Java)"]
        CD["ChatDetailFragment"] --> CS1["CallService (Foreground)"]
        CS1 --> CM1["AgoraCallManager (RtcEngine)"]
        CS1 --> INC1["InCallActivity (Voice / Video)"]
        CS1 --> OB["OutboxWorker (Tin CALL -> Room v8)"]
    end

    subgraph Cloud["Firebase & Agora Cloud"]
        FS["Firestore /calls/{callId}"]
        CF1["Vercel: notify-call / cancel-call"]
        CF2["Vercel: agora-token"]
        FCM["Firebase Cloud Messaging (High Priority)"]
        AG["Agora SD-RTN (Audio / Video Media)"]
    end

    subgraph Callee["Máy Nhận (Android - Java)"]
        CMS["ChatMessagingService"] --> NOTIF["CallStyle Full-Screen Notification"]
        ICL["IncomingCallListener (Khi app mở)"] --> NOTIF
        NOTIF --> ICA["IncomingCallActivity"]
        ICA --> CS2["CallService (Foreground)"]
        CS2 --> CM2["AgoraCallManager (RtcEngine)"]
        CS2 --> INC2["InCallActivity (Voice / Video)"]
    end

    CS1 -- "1. Tạo doc RINGING" --> FS
    CS1 -- "2a. Gọi notify-call (kèm ID token)" --> CF1
    FS -- "2b. Realtime Snapshot" --> ICL
    CF1 -- "3. Data Push (TTL 30s)" --> FCM
    FCM -- "4. Đánh thức app tắt" --> CMS
    CS1 -- "5. Xin RTC Token (uid=1)" --> CF2
    CS2 -- "6. Bấm Nghe -> ACCEPTED & xin Token (uid=2)" --> CF2
    CM1 <== "7. Luồng thoại / video thời gian thực" ==> AG
    AG <== "7. Luồng thoại / video thời gian thực" ==> CM2
```

### 1.2. Luồng Trạng thái Cuộc gọi (`CallStatePolicy`)

```mermaid
stateDiagram-v2
    [*] --> RINGING : Người gọi tạo /calls/{callId}
    RINGING --> ACCEPTED : Người nhận bấm Nghe (<= 30s)
    RINGING --> DECLINED : Người nhận bấm Từ chối
    RINGING --> BUSY : Máy nhận đang trong cuộc gọi khác
    RINGING --> MISSED : Quá 30s không ai bắt máy
    RINGING --> ENDED : Người gọi bấm Huỷ trước khi bắt máy
    RINGING --> FAILED : Lỗi khởi tạo kênh / quyền / mạng
    ACCEPTED --> ENDED : Một trong hai bên cúp máy
    ACCEPTED --> FAILED : Mất mạng quá 20s không khôi phục được
    DECLINED --> [*]
    BUSY --> [*]
    MISSED --> [*]
    ENDED --> [*]
    FAILED --> [*]
```

---

## 2. Thiết kế Dữ liệu, Bảo mật & Tương thích Hệ thống

### 2.1. Hợp đồng Dữ liệu Firestore `/calls/{callId}`
Không cần trao đổi SDP hay subcollection ICE candidates vì Agora đảm nhận định tuyến media. Mỗi cuộc gọi chỉ gói gọn trong **1 document duy nhất**:

| Trường | Kiểu | Mô tả |
| :--- | :--- | :--- |
| `callId` | `String` | UUID của cuộc gọi (trùng document ID) |
| `channelName` | `String` | Tên kênh Agora (`"call_" + callId`) |
| `chatId` | `String` | Mã phòng chat 1-1 chuẩn `minUid_maxUid` |
| `callerId` / `calleeId` | `String` | Firebase UID của người gọi và người nhận |
| `callerName` / `callerAvatarUrl` | `String` | Tên & ảnh hiển thị ngay trên màn đổ chuông |
| `calleeName` / `calleeAvatarUrl` | `String` | Tên & ảnh hiển thị trên màn đang gọi đi |
| `callerAgoraUid` / `calleeAgoraUid` | `int` | Cố định `1` (người gọi) và `2` (người nhận) trong kênh riêng `callId` (tránh hoàn toàn xung đột ép kiểu UID chuỗi 28 ký tự sang `int` 32-bit) |
| `type` | `String` | `"VOICE"` hoặc `"VIDEO"` |
| `status` | `String` | `RINGING`, `ACCEPTED`, `DECLINED`, `MISSED`, `BUSY`, `ENDED`, `FAILED` |
| `fromStatus` | `String` | Trạng thái trước đó — kiểm soát đồng thời (optimistic concurrency) |
| `createdAt` / `answeredAt` / `endedAt` | `Timestamp` | Mốc thời gian **server** (`FieldValue.serverTimestamp()`, rules bắt buộc `== request.time`) phục vụ tính thời lượng, hết hạn đổ chuông & chống đổ chuông cuộc gọi cũ |
| `endedBy` | `String?` | UID người kết thúc / huỷ cuộc gọi |
| `durationSec` | `long` | Thời lượng đàm thoại (giây, `0` nếu chưa `ACCEPTED`). Do máy tự ghi nên **có thể bị sửa**; máy người gọi **tính từ `endedAt - answeredAt`** (giờ server, rules đã khoá) khi ghi tin lịch sử, chỉ dùng trường này khi chưa đọc được hai mốc đó. |

### 2.2. Quy tắc Bảo mật tại [firestore.rules](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/firestore.rules)
Tái sử dụng 2 hàm `canonicalPairId(uidA, uidB)` và `isAcceptedFriendship(pairId, uidA, uidB)` đã có sẵn tại [firestore.rules](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/firestore.rules#L66-L81):
- **`read`:** Chỉ `callerId` hoặc `calleeId` được đọc/lắng nghe. Tách `get` và `list`: quyền **`list` phải khớp với bộ lọc truy vấn** (`resource.data.calleeId == request.auth.uid` cho truy vấn cuộc gọi đến của `IncomingCallListener`) — nếu điều kiện rules không suy ra được từ bộ lọc, Firestore từ chối cả truy vấn với `PERMISSION_DENIED`.
- **`create`:** `request.auth.uid == callerId`, `callerId != calleeId`, `chatId == canonicalPairId(callerId, calleeId)`, `isAcceptedFriendship(chatId, callerId, calleeId)` (tự động chặn gọi người lạ hoặc người đã chặn/huỷ kết bạn), `status == 'RINGING'`, `type in ['VOICE', 'VIDEO']`, **`createdAt == request.time`** (không cho client ghi giờ giả — mọi kiểm tra hết hạn dựa vào trường này), và **`request.resource.data.keys().hasOnly([...])`** giới hạn đúng tập trường ở bảng 2.1.
- **`update`:** Cấm sửa các trường định danh (`callerId`, `calleeId`, `chatId`, `channelName`, `type`, `createdAt`); bắt buộc trạng thái hiện tại trên server **chưa phải trạng thái cuối** và `request.resource.data.fromStatus == resource.data.status`:
  - Khi đang `RINGING`: chỉ `calleeId` được chuyển sang `ACCEPTED` / `DECLINED` / `BUSY`; chỉ `callerId` được chuyển sang `MISSED` / `ENDED` / `FAILED`.
  - **Ngoại lệ chống kẹt `RINGING`:** `calleeId` cũng được chuyển `RINGING → MISSED` khi `request.time > resource.data.createdAt + duration.value(30, 's')` (máy người gọi mất mạng / sập nguồn / bị tắt app giữa lúc đổ chuông thì không còn ai kết thúc cuộc gọi). Doc `RINGING` bị bỏ lại khi cả hai máy đều mất mạng là vô hại: truy vấn cuộc gọi đến chỉ lấy doc mới tạo trong 35 giây.
  - Khi đang `ACCEPTED`: cả 2 bên chỉ được chuyển sang `ENDED` / `FAILED`.
  - **Mốc thời gian khi cập nhật:** chuyển sang `ACCEPTED` thì bắt buộc `answeredAt == request.time`; chuyển sang trạng thái cuối thì bắt buộc `endedAt == request.time` (giống `createdAt`) — không cho client ghi giờ giả làm sai thời lượng.
- **`delete`:** `false`.
- **Chống ghi đè:** chỉ cần `update()` thường kèm `fromStatus` — rules đã từ chối nếu `fromStatus` lệch trạng thái trên server. **Không dùng thêm Transaction** (thừa, phức tạp hơn).
- **Index:** truy vấn cuộc gọi đến của `IncomingCallListener` (`calleeId ==` + `status == 'RINGING'` + `createdAt >`) cần **composite index** — khai báo trong `firestore.indexes.json` (hoặc tạo bằng link Firestore in ra Logcat lần chạy đầu) để tránh lỗi `FAILED_PRECONDITION`.

### 2.3. Chuẩn Android 14 / 15+ (`targetSdk = 37`) & Căn trang 16 KB
Để tránh toàn bộ lỗi crash hệ thống trên Android 14–16 ([app/build.gradle.kts](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/build.gradle.kts#L33-L43) đang đặt `compileSdk = 37`, `targetSdk = 37`):

> [!WARNING]
> Trên Android 14+ (`API 34+`), gọi `startForeground()` với kiểu `microphone` hoặc `camera` khi ứng dụng đang ở nền (vừa được FCM đánh thức, người dùng chưa chạm mở Activity) sẽ lập tức ném `ForegroundServiceStartNotAllowedException` hoặc `SecurityException`.

Giải pháp kiến trúc an toàn tuyệt đối:
1. **Tách giai đoạn Đổ chuông đến (`RINGING`) và Đang đàm thoại (`OUTGOING` / `ACCEPTED`):**
   - **Khi có cuộc gọi đến lúc app tắt/nền:** [ChatMessagingService.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/notification/ChatMessagingService.java) (hoặc `IncomingCallListener`) **không** bật Foreground Service thu âm ngay mà hiển thị thông báo `NotificationCompat.CallStyle.forIncomingCall(...)` trên kênh `incoming_calls` (`IMPORTANCE_HIGH`, kèm nhạc chuông & rung) gắn `setFullScreenIntent(..., true)` mở `IncomingCallActivity` (`setShowWhenLocked(true)`, `setTurnScreenOn(true)`).
   - **Nhạc chuông do kênh thông báo phát, không dùng `MediaPlayer`:** kênh `incoming_calls` đặt âm thanh nhạc chuông (`AudioAttributes.USAGE_NOTIFICATION_RINGTONE`) + rung, thông báo gắn cờ **`FLAG_INSISTENT`** để chuông lặp tới khi người dùng xử lý. FCM chỉ cho app chạy vài giây khi đang tắt, `MediaPlayer` tự phát sẽ bị dừng giữa chừng. `MediaPlayer` chỉ dùng cho âm báo chờ (ringback) phía người gọi, lúc đó app đang ở tiền cảnh.
   - **Chống hiện 2 thông báo cho cùng một cuộc gọi:** khi app chạy nền, `IncomingCallListener` vẫn sống **và** FCM cũng tới. Lấy **`callId` làm khoá**: dùng chung một mã thông báo cho mỗi cuộc gọi (`callId.hashCode()` hoặc tag = `callId`), và `IncomingCallHandler` giữ tập `callId` đang hiển thị — gặp lại `callId` đã hiện thì bỏ qua (không mở thêm `IncomingCallActivity`, không phát chuông lần hai).
   - **Khi người dùng bấm Gọi đi hoặc bấm Nghe:** Lúc này app đã ở tiền cảnh (visible Activity) và đã kiểm tra quyền `RECORD_AUDIO` / `CAMERA` → khởi động `CallService` với cờ động:
     - Gọi thoại: `ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE`
     - Gọi video: `ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE | ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA`
   - **Nút "Nghe" trên thông báo phải là `PendingIntent.getActivity(...)`** mở `InCallActivity` (Activity này mới khởi động `CallService`). **Không** đi qua `BroadcastReceiver`: receiver chạy nền, không phải tiền cảnh → khởi động FGS `microphone` / `camera` sẽ ném `SecurityException` trên Android 14+. `CallActionReceiver` chỉ xử lý **Từ chối** và **Kết thúc** (không cần mic).
2. **Thư viện Native 16 KB Page Size & kích thước APK:**
   - Giai đoạn 0 kiểm chứng thật: tên artifact, phiên bản mới nhất, và `.so` căn ELF 16 KB (chạy được trên emulator `Pixel_8` x86_64 trang 16 KB và Samsung A22 arm64-v8a). Không có bản hỗ trợ 16 KB thì dừng lại báo trước khi code tiếp.
   - Đã chọn `full-rtc-basic` thay cho `full-sdk` nên không kèm các extension không dùng (làm đẹp, tách nền, AI…).
   - **Về `abiFilters`:** [build.gradle.kts](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/build.gradle.kts#L58-L60) **đã có sẵn** `abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")` cho SQLCipher, nên thêm một dòng `+=` chỉ cộng vào, **không giới hạn được gì**. Muốn bỏ 32-bit (`armeabi-v7a`, `x86`) để giảm kích thước thì phải **sửa thẳng danh sách đó**. Đây là file build chung của nhóm (SQLCipher cũng phụ thuộc) → **báo cả nhóm trước khi sửa**; nếu chưa thống nhất thì giữ nguyên 4 kiến trúc, chỉ loại extension thừa.
3. **R8 / ProGuard cho bản Release:** Bổ sung `-keep class io.agora.** { *; }` vào [proguard-rules.pro](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/proguard-rules.pro) để tránh lỗi mất callback JNI khi build `assembleRelease`.
4. **Kiểm tra `USE_FULL_SCREEN_INTENT` (Android 14+):** Nếu `NotificationManager.canUseFullScreenIntent() == false`, hiển thị gợi ý nhẹ một lần mở `Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT` để cuộc gọi đến bung toàn màn hình khi khóa máy.
5. **Không dùng `ConnectionService` → tự xử lý cuộc gọi điện thoại thường chen vào:** `CallAudioRouter` lắng nghe mất audio focus (`AUDIOFOCUS_LOSS` / `LOSS_TRANSIENT`) và `TelephonyCallback.CallStateListener` (API 31+; `PhoneStateListener` cho API < 31, cần `READ_PHONE_STATE` — nếu không được cấp thì chỉ dựa vào audio focus): có cuộc gọi GSM đến/đang nghe → tự tắt mic và hiện "Đang tạm dừng"; GSM kết thúc → bật lại mic. Tránh hai luồng âm thanh chồng nhau.

### 2.4. Lịch sử Cuộc gọi (`type = "CALL"`) Không Đổi Schema Room v8
Tận dụng nguyên vẹn bảng `messages` hiện có tại [MessageEntity.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/data/local/room/MessageEntity.java#L58-L83) và luồng [OutboxWorker.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/data/repository/OutboxWorker.java#L312-L338):
- **Một bên ghi duy nhất, chống trùng 2 bong bóng:** khóa chính cố định `messageId = clientTempId = "call_" + callId`, `senderId == callerId` → cả hai máy phân biệt đúng mũi tên **Gọi đi / Gọi đến / Cuộc gọi nhỡ**.
  - Máy **người gọi** ghi tin khi cuộc gọi chạm trạng thái cuối, qua Outbox (thỏa rule `senderId == request.auth.uid` tại [firestore.rules](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/firestore.rules#L388)). **Không** làm cơ chế `activeOutgoingCallId` + đối soát khi mở lại app — phức tạp mà vẫn có thể sót; chấp nhận thiếu lịch sử khi máy gọi chết hẳn giữa chừng (nếu chỉ mất mạng, Outbox gửi lại khi có mạng).
  - Đã kiểm tra code: tin nhắn gửi lên Firestore **không mã hoá `content`** (kể cả chat bảo mật), nên tin `CALL` dùng chung luồng gửi với tin thường.
  - **Cuộc gọi bị ngắt do mất mạng sau khi đã nói chuyện:** giữ thời lượng, lưu `"CALL|VOICE|FAILED|192"` và hiển thị *"Cuộc gọi thoại · 03:12 · Mất kết nối"*. `FAILED` với thời lượng 0 (chưa kết nối được) thì hiển thị *"Cuộc gọi không thành công"*.
- **Lưu metadata không cần cột mới và không dùng sai trường:**
  - `type = "CALL"` (hợp lệ ngay với [firestore.rules](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/firestore.rules#L394) vì không nằm trong nhóm bắt buộc URL Cloudinary). Cập nhật comment kiểu tin trong `MessageEntity` và **mọi chỗ rẽ nhánh theo `type`** (`MessageAdapter`, xem trước ở `ChatListAdapter`, thông báo, tìm kiếm).
  - **Không dùng `mimeType`:** trường này đang phục vụ media (chọn loại tài nguyên khi upload, Kho media) — chuỗi giả `application/x-otter-call;...` có thể lọt vào các truy vấn/nhánh đó.
  - `content` lưu dạng có cấu trúc `"CALL|VOICE|ENDED|192"` (tiền tố | loại | kết quả | số giây). `CallMessageCodec` giải mã và tạo chuỗi hiển thị theo ngôn ngữ máy (`"Cuộc gọi thoại · 03:12"`, `"Missed call"`), dùng cho bong bóng, xem trước danh sách chat và thông báo.
  - **Mọi chỗ đọc `content` phải giải mã, nếu không sẽ hiện chuỗi thô `CALL|VOICE|ENDED|192`:**
    - Chỗ đọc / cập nhật `lastMessage` trong `ChatRepository` (xem trước ở danh sách chat).
    - **Tìm kiếm tin nhắn:** loại tin `type = 'CALL'` khỏi kết quả (chuỗi mã không có nghĩa để tìm).
    - Thông báo đẩy tin nhắn mới trong `ChatMessagingService`.
  - **App cũ của các bạn trong nhóm** (chưa có `CallMessageCodec`) sẽ thấy chuỗi thô — chấp nhận được trong lúc phát triển, ghi chú khi merge để mọi người cập nhật cùng lúc.

### 2.5. Mất mạng giữa cuộc gọi: chờ kết nối lại 20 giây
Áp dụng khi cuộc gọi đã `ACCEPTED`, cho **cả hai máy**. "Đang chờ" là trạng thái giao diện cục bộ (`CallUiState.RECONNECTING`), **không** ghi lên Firestore vì máy mất mạng không ghi được.

1. **Phát hiện:** mỗi máy gửi nhịp tim 1 giây/lần qua data stream của Agora (`sendStreamMessage`); **3 giây** không nhận được → vào trạng thái chờ. Máy mất mạng còn nhận biết sớm hơn qua `CONNECTION_STATE_RECONNECTING`. **Không dựa vào `onUserOffline`:** ở chế độ thoại, SDK chờ khoảng 20 giây mới báo, quá muộn để báo người dùng đang chờ. Nhịp tim cũng phân biệt được mất mạng với việc đối phương chỉ tắt mic / camera.
2. **Trong lúc chờ (đếm 20 giây từ khi vào trạng thái chờ; hằng số `RECONNECT_TIMEOUT_MS` trong `CallStatePolicy`):**
   - **Hình ảnh (gọi video):** giữ khung hình cuối của đối phương, phủ lớp tối mờ và nhãn *"Đang kết nối lại… 20"* đếm ngược. Không gỡ `setupRemoteVideo`, không xoá view, không chuyển về avatar (avatar chỉ dùng khi đối phương **chủ động** tắt camera). Đang tắt camera hoặc gọi thoại thì giữ avatar và hiện cùng nhãn.
   - **Âm thanh:** `CallAudioRouter` lặp tiếng bíp nhẹ khoảng 2 giây/lần, phát từ file trong app nên không cần mạng, đúng đường loa đang dùng.
   - **Thông báo:** cập nhật chính thông báo cuộc gọi đang diễn ra (cùng mã, `setOnlyAlertOnce(true)`) thành *"Mất kết nối, đang chờ kết nối lại…"*, không tạo thông báo mới.
   - Nút Kết thúc vẫn dùng được; đồng hồ thời lượng tạm dừng hiển thị.
3. **Có mạng lại trong 20 giây:** tắt tiếng bíp, bỏ lớp phủ, trả thông báo về *"Đang trong cuộc gọi"*, tiếp tục cuộc gọi trong cùng kênh. Huỷ bộ đếm; lần mất mạng sau đếm lại từ đầu.
4. **Quá 20 giây:** rời kênh, dừng `CallService`, hiện *"Cuộc gọi đã kết thúc do mất kết nối"* rồi đóng màn hình. Máy còn mạng ghi `ACCEPTED → FAILED`; máy mất mạng kết thúc cục bộ ngay, không chờ Firestore. Lệnh ghi xếp hàng của nó bị rules từ chối khi có mạng lại (cuộc gọi đã ở trạng thái cuối) → bỏ qua lỗi này.
5. **Đối phương chủ động cúp máy:** nhận `ENDED` qua Firestore → kết thúc ngay, không chờ.

### 2.6. Tách thông báo tin nhắn và thông báo cuộc gọi
Màn hình Cài đặt → Thông báo có **hai công tắc độc lập**:

| Tin nhắn | Cuộc gọi | Kết quả |
| :--- | :--- | :--- |
| Tắt | Bật | Không báo tin nhắn, **cuộc gọi vẫn đổ chuông bình thường** |
| Bật | Tắt | Vẫn báo tin nhắn, cuộc gọi đến im lặng |
| Tắt | Tắt | Im lặng hoàn toàn |

- **Lưu trữ:** giữ khoá cũ `notifications_enabled` cho **tin nhắn** (không mất lựa chọn hiện có của người dùng), thêm khoá `call_notifications_enabled`, mặc định **bật**.
- **Khi tắt thông báo cuộc gọi:** `IncomingCallHandler` không hiện thông báo, không reo, không rung và không tự từ chối. Người gọi nghe chờ đủ 30 giây rồi nhận "Không bắt máy"; cuộc gọi vẫn vào lịch sử là cuộc gọi nhỡ.
- **Sửa file:** `SecurePreferencesManager`, `NotificationSettingsActivity`, `activity_notification_settings.xml`, `IncomingCallHandler`, chuỗi đủ 3 ngôn ngữ. Đổi nhãn công tắc cũ thành "Thông báo tin nhắn". Công tắc âm thanh và rung hiện có tiếp tục chỉ áp dụng cho tin nhắn.
- **Quyền thông báo của Android bị tắt cho cả app:** hệ thống chặn luôn cuộc gọi, app không vượt qua được → màn hình cài đặt hiện dòng nhắc kèm nút mở cài đặt hệ thống.

---

## 3. Ma trận Xử lý Tình huống Biên

| Tình huống | Cơ chế xử lý cụ thể |
| :--- | :--- |
| **Không bắt máy sau 30 giây** | Bộ đếm trong `CallService` của người gọi chuyển `RINGING -> MISSED` ở giây 30; app gọi `cancel-call` để server gửi FCM `CALL_CANCELLED` tắt chuông máy nhận; máy nhận có thêm hẹn giờ an toàn 35s tự đóng `IncomingCallActivity` **và tự ghi `RINGING -> MISSED`** (rules cho phép khi đã quá `createdAt + 30s`). |
| **Máy người gọi chết / mất mạng khi đang đổ chuông** | Không còn ai kết thúc cuộc gọi từ phía người gọi → máy nhận tự chuyển `MISSED` sau 30s (rules ngoại lệ ở 2.2). Cuộc gọi quá hạn còn sót không làm máy nào đổ chuông lại. |
| **Có cuộc gọi điện thoại thường (GSM) chen vào** | `CallAudioRouter` bắt mất audio focus / `TelephonyCallback` → tắt mic, hiện "Đang tạm dừng"; GSM kết thúc → bật lại mic (xem 2.3 mục 5). |
| **Người nhận đang bận cuộc gọi khác** | `IncomingCallHandler` thấy `CallService.isBusy()` khác `callId` → tự cập nhật Firestore `RINGING -> BUSY`, không phát chuông đè lên cuộc gọi đang nói; máy gọi hiện *"Người nhận đang bận"* rồi đóng sau 1.5s. |
| **Hai người bấm gọi nhau cùng lúc (Glare)** | `CallStatePolicy.shouldYieldOnGlare(myUid, peerUid)`: bên có `UID` lớn hơn theo thứ tự từ điển tự huỷ cuộc gọi `RINGING` mình vừa tạo và chuyển sang nhận cuộc gọi của bên có `UID` nhỏ hơn. |
| **Mất mạng / Chuyển WiFi ↔ 4G giữa chừng** | Cả hai máy chờ kết nối lại **20 giây**: giữ khung hình cuối (gọi video), phát âm thanh chờ, đổi thông báo thành đang chờ. Có mạng lại → tiếp tục cuộc gọi; quá 20 giây → `FAILED`. Chi tiết ở mục 2.5. |
| **Từ chối quyền Camera khi bấm Gọi video** | Nếu đã cấp `RECORD_AUDIO` nhưng từ chối `CAMERA`: hỏi nhanh hoặc tự hạ cấp xuống **Gọi thoại (`VOICE`)** thay vì chặn cứng; từ chối `RECORD_AUDIO` thì báo Snackbar giải thích. |
| **Xoay màn hình / Thoát ra màn hình chính** | Toàn bộ `RtcEngine`, đồng hồ thời lượng và listener nằm trong `CallService`. Xoay máy không rớt kênh; bấm Home hiện thông báo cố định *"Đang trong cuộc gọi"* để chạm quay lại `InCallActivity`. |
| **Chat 1-1 bật Chế độ Bảo mật (`isSecureMode`)** | `InCallActivity` và `IncomingCallActivity` tự bật `WindowManager.LayoutParams.FLAG_SECURE` (chặn chụp/quay màn hình cuộc gọi video mật); thông báo màn khóa ẩn tên người gọi tương tự [ChatMessagingService.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/notification/ChatMessagingService.java#L100-L104). |
| **Đăng xuất / Thu hồi phiên từ xa** | Khi `SessionManager` hoặc người dùng đăng xuất: tự động ngắt cuộc gọi đang diễn ra, gỡ `IncomingCallListener`, và xoá `fcmToken` **của phiên đó** (`/users/{uid}/sessions/{sessionId}`) để không đổ chuông nhầm tài khoản cũ. Hiện code **chưa có** bước xoá này — làm ở Giai đoạn 2. |
| **Một tài khoản đăng nhập nhiều máy** | Hiện `ChatMessagingService.saveToken` ghi **một trường duy nhất** `/users/{uid}.fcmToken` → máy đăng nhập sau ghi đè, chỉ máy đó đổ chuông. Chuyển sang lưu token theo phiên; server Vercel gửi tới mọi phiên còn hiệu lực (`isRevoked != true`). |
| **App cùng lúc nhận cuộc gọi qua listener và FCM** | Khoá theo `callId`: một mã thông báo cho mỗi cuộc gọi, bỏ qua `callId` đã đang hiển thị (xem 2.3 mục 1). |
| **App bị "Buộc dừng" hoặc nằm trong "Ứng dụng ngủ" (Samsung)** | Vuốt app khỏi đa nhiệm **vẫn** nhận FCM và đổ chuông. Nhưng **Buộc dừng** (Cài đặt → Ứng dụng) hoặc Samsung đưa app vào **"Ứng dụng ngủ" / "Ứng dụng ngủ sâu"** thì hệ thống chặn FCM → **không đổ chuông**. Đây là giới hạn của Android, không sửa được bằng code; ghi rõ trong báo cáo và hướng dẫn tắt tối ưu pin cho app khi demo. |

---

## 4. Lộ trình Thực hiện Chi tiết (còn lại ~3–4 ngày)

### 4.0. Hiện trạng (19/12/2026) và thứ tự việc còn lại
Code Giai đoạn 0–5 **đã viết ngày 17/12/2026 theo bản plan cũ, chưa commit**. Nhật ký dự án ghi `assembleDebug` OK và 75/75 unit test pass. **Chưa deploy rules, chưa gọi thử trên máy thật**, nên chưa coi là hoàn thành.

| Phần | Trạng thái |
| :--- | :--- |
| Giai đoạn 0–5 | Đã có code, còn các điểm phải sửa ở Giai đoạn 5B |
| **Giai đoạn 5B** (sửa lỗi và bổ sung) | **Chưa làm, làm tiếp theo (~1.5 ngày)** |
| Giai đoạn 6 (Vercel) | Chưa làm; đang có `functions/` theo bản cũ, sẽ thay thế |
| Giai đoạn 7 (thử 2 máy) | Chưa làm |

**Thứ tự:** 5B → deploy rules và index → gọi thử 2 máy khi cả hai đang mở app → 6 → 7.

### Giai đoạn 0 — Hạ tầng Build, Agora SDK & Cấu hình (~1 giờ) — đã có code
- **Mục tiêu:** Đưa thư viện vào project, chạy thử được ngay ở **chế độ Testing của Agora (chỉ App ID, token `null`)** trước khi có server Vercel, đảm bảo build debug & release sạch sẽ.
- **Kiểm chứng thư viện trước tiên:** tra tên artifact và phiên bản mới nhất của Agora RTC SDK cho Android; xác nhận `.so` căn ELF 16 KB (cài thử lên emulator `Pixel_8` trang 16 KB). Không đạt → dừng, báo lại.
- **Thay đổi file:**
  - [libs.versions.toml](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/gradle/libs.versions.toml): Thêm Agora RTC SDK (phiên bản đã kiểm chứng).
  - [app/build.gradle.kts](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/build.gradle.kts): Đọc **`AGORA_APP_ID`** từ `local.properties` sang `BuildConfig` (mặc định chuỗi rỗng, không hardcode). **Không dùng `AGORA_TEMP_TOKEN`:** token tạm của Agora Console chỉ hợp lệ cho **một tên kênh cố định**, còn mỗi cuộc gọi ở đây có kênh riêng `"call_" + callId` → token tạm không bao giờ khớp. Loại `.so` extension không dùng. **Không thêm `abiFilters`** (đã có sẵn 4 kiến trúc cho SQLCipher, `+=` không giới hạn được); muốn bỏ 32-bit thì sửa danh sách có sẵn **sau khi báo nhóm** (xem 2.3 mục 2).
  - [proguard-rules.pro](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/proguard-rules.pro): Thêm rule giữ `io.agora.**`.
- **Kiểm chứng:** `.\gradlew.bat assembleDebug testDebugUnitTest` pass 100%, ghi kích thước APK trước/sau.

### Giai đoạn 1 — Lõi Nghiệp vụ Thuần Java & Unit Test (~0.5 ngày) — đã có code
- **Mục tiêu:** Tách toàn bộ state machine và trình định dạng ra khỏi Android SDK để kiểm thử tự động 100%.
- **File mới (`com.prosumerchat.app.call.model` & `policy`):**
  - `CallType.java` (`VOICE`, `VIDEO`), `CallStatus.java` (`RINGING`, `ACCEPTED`, `DECLINED`, `MISSED`, `BUSY`, `ENDED`, `FAILED`), `CallSession.java`.
  - `CallStatePolicy.java`: Kiểm tra chuyển trạng thái hợp lệ theo vai trò (`CALLER`/`CALLEE`), kiểm tra trạng thái cuối, xử lý xung đột gọi trùng lúc (`Glare`), tính timeout 30s → `MISSED`, quyết định chờ kết nối lại (3 giây mất nhịp tim → chờ, 20 giây → `FAILED`; xem 2.5), kiểm tra điều kiện được phép gọi (chat `DIRECT` + đã kết bạn + không bị chặn).
  - `CallMessageCodec.java`: Mã hoá / giải mã metadata tin nhắn `CALL` vào `content` dạng `"CALL|VOICE|ENDED|192"` (**không dùng `mimeType`**), tạo chuỗi hiển thị theo ngôn ngữ và định dạng thời lượng (`03:12`, `1 giờ 05 phút`); chuỗi hỏng / thiếu trường → trả về mô tả mặc định, không crash.
- **Unit test mới:** `CallStatePolicyTest.java`, `CallMessageCodecTest.java`.

### Giai đoạn 2 — Tầng Báo hiệu Firestore, Listener & Security Rules (~0.5 ngày) — đã có code
- **Mục tiêu:** Đồng bộ trạng thái cuộc gọi thời gian thực giữa 2 máy và khóa chặt phân quyền trên server.
- **File mới / sửa:**
  - `call/CallSignalingRepository.java`: Tạo cuộc gọi `RINGING` (`createdAt = serverTimestamp()`), cập nhật trạng thái bằng `update()` thường kèm `fromStatus` (rules đã chống ghi đè — **không dùng Transaction**), lắng nghe thay đổi của 1 `callId`, truy vấn cuộc gọi `RINGING` mới (< 35 giây), máy nhận tự ghi `MISSED` khi quá 30 giây.
  - `call/IncomingCallListener.java`: Gắn theo vòng đời `FirebaseAuth.AuthStateListener` trong [ChatApplication.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/ChatApplication.java) (tương tự [PresenceRepository.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/data/repository/PresenceRepository.java)) để bắt cuộc gọi đến tức thì khi app đang mở.
  - [firestore.rules](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/firestore.rules): Thêm khối `match /calls/{callId}` đầy đủ kiểm tra `isAcceptedFriendship`, `createdAt == request.time`, `keys().hasOnly`, luồng chuyển trạng thái và ngoại lệ `MISSED` quá hạn cho người nhận (mục 2.2).
  - `firestore.indexes.json`: composite index `calleeId` + `status` + `createdAt` cho truy vấn cuộc gọi đến.
  - **Token FCM theo phiên:** sửa `ChatMessagingService.saveToken` ghi vào `/users/{uid}/sessions/{sessionId}.fcmToken` (thay vì một trường `/users/{uid}.fcmToken` bị máy sau ghi đè); xoá token của phiên khi đăng xuất / bị thu hồi; cập nhật rules `sessions` tương ứng.
    - **Bắt buộc dùng `update()`, cấm `set(..., SetOptions.merge())`:** `SessionManager` coi **tài liệu phiên bị xoá = bị đăng xuất từ xa**. `set(merge)` sẽ **tạo lại** tài liệu phiên đã bị xoá → phá cơ chế thu hồi phiên. Tài liệu phiên đã có sẵn trường `fcmToken = ""` (tạo lúc đăng nhập tại [AuthRepository.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/data/repository/AuthRepository.java#L271)) nên chỉ cần điền giá trị; `update()` thất bại vì phiên không còn → bỏ qua.
    - **Xoá trường cũ `/users/{uid}.fcmToken`** (`FieldValue.delete()`): rules hiện cho **mọi người đã đăng nhập** đọc `/users/{uid}` → token FCM đang bị lộ.
    - **Báo nhóm trước khi sửa:** việc này đụng vào phần đăng nhập của Dev A (`ChatMessagingService`, `SessionManager`, `AuthRepository`).

### Giai đoạn 3 — Agora Engine, Foreground Service, Âm thanh & Cảm biến (~1.5–2 ngày) — đã có code
- **Mục tiêu:** Vận hành luồng thoại & video ổn định, không rớt khi xoay máy hoặc thoát ra nền.
- **File mới:**
  - `call/AgoraTokenProvider.java`: Giai đoạn 3–5 trả về `null` (project Agora ở chế độ Testing, chưa bật Certificate); từ Giai đoạn 6 gọi hàm `agora-token` trên Vercel qua `CallServerApi`. Không có token tạm.
  - `call/AgoraCallManager.java`: Bọc `RtcEngine` (`create`, `joinChannel`, `leaveChannel`, `muteLocalAudioStream`, `enableLocalVideo`, `muteLocalVideoStream`, `switchCamera`, gắn `SurfaceView` local/remote qua `setupLocalVideo` / `setupRemoteVideo`, lắng nghe `IRtcEngineEventHandler`, tự dọn tài nguyên `RtcEngine.destroy()` trên background thread).
  - `call/CallAudioRouter.java`: Quản lý `AudioManager` (`MODE_IN_COMMUNICATION`, AudioFocus, mặc định loa trong cho gọi thoại & loa ngoài cho gọi video, chuyển đổi Loa ngoài / Tai nghe dây / Bluetooth) + `Sensor.TYPE_PROXIMITY` (`PROXIMITY_SCREEN_OFF_WAKE_LOCK` tự tắt màn hình khi áp điện thoại lên tai ở chế độ thoại loa trong) + phát nhạc chuông / âm báo chờ (ringback tone) & rung + âm thanh chờ kết nối lại (2.5) + **xử lý cuộc gọi GSM chen vào** (mất audio focus / `TelephonyCallback` → tắt mic, "Đang tạm dừng"; xem 2.3 mục 5).
  - `call/CallNotificationHelper.java`: Quản lý 2 kênh thông báo (`incoming_calls` mức `HIGH` dùng `NotificationCompat.CallStyle.forIncomingCall` + `fullScreenIntent`; `active_calls` mức `LOW` dùng `CallStyle.forOngoingCall`, đổi nội dung khi đang chờ kết nối lại; xem 2.5).
  - `call/CallService.java`: Foreground Service trung tâm giữ `LiveData<CallUiState>`, điều phối `AgoraCallManager` + `CallSignalingRepository` + `CallAudioRouter` + bộ đếm thời lượng mỗi giây + hẹn giờ 30s `MISSED` / nhịp tim 1 giây và bộ đếm chờ kết nối lại 20s (2.5).

### Giai đoạn 4 — Giao diện Cuộc gọi Chuẩn OTTER Flat & Nối Khung Chat (~1 ngày) — đã có code
- **Mục tiêu:** Xây dựng trải nghiệm thị giác đồng bộ hệ thiết kế OTTER (sáng/tối) cho cả gọi thoại và gọi video.
- **File giao diện & Activity mới:**
  - `ui/call/IncomingCallActivity.java` + `activity_incoming_call.xml`: Hiển thị đè lên màn khóa, avatar tròn lớn viền `OtterRimDrawable`, tên người gọi (`Red Hat Text`), nhãn *"Cuộc gọi thoại đến…"* / *"Cuộc gọi video đến…"*, 2 nút tròn rõ ràng **Từ chối** (`otter_error_red`) và **Trả lời** (`otter_success_green`).
  - `ui/call/InCallActivity.java` + `activity_in_call.xml`:
    - **Chế độ Thoại / Đang gọi đi:** Nền phẳng OTTER (`otter_canvas` hoặc nền tối sang trọng khi video), avatar trung tâm, trạng thái (*"Đang gọi…"*, *"Đang đổ chuông…"*, *"Đang kết nối lại…"*), đồng hồ thời lượng font `Spline Sans Mono`.
    - **Chế độ Video:** Khung hình đối phương toàn màn hình + khung nhỏ PiP góc trên bo tròn kéo thả mượt có neo cạnh (snap-to-edge) cho camera của mình; khi đối phương **chủ động** tắt camera thì chuyển mượt về avatar của họ; khi **mất mạng** thì giữ khung hình cuối kèm lớp phủ đếm ngược (2.5).
    - **Thanh điều khiển nổi đáy màn hình:** Mic (Tắt/Mở), Loa ngoài, Bật/Tắt Camera (chỉ bật hoặc cho nâng cấp trong cuộc gọi), Đổi Camera trước/sau, Kết thúc (`otter_error_red`).
- **Sửa file hiện có:**
  - [fragment_chat_detail.xml](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/res/layout/fragment_chat_detail.xml#L176-L200) & [ChatDetailFragment.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/ui/chatdetail/ChatDetailFragment.java#L95): Thêm nút `btn_chat_video` cạnh `btn_chat_call` trên header chat 1-1, bật `CALL_FEATURE_AVAILABLE = true` cho cả 2 mục trong [popup_chat_header_menu.xml](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/res/layout/popup_chat_header_menu.xml), ẩn nút gọi nếu chưa kết bạn hoặc bị chặn, xin quyền `RECORD_AUDIO` (+ `CAMERA`) trước khi khởi chạy `CallService`.
  - [AndroidManifest.xml](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/AndroidManifest.xml): Khai báo quyền `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_CAMERA`, `USE_FULL_SCREEN_INTENT`, `MODIFY_AUDIO_SETTINGS`; `CallService` với **`foregroundServiceType="microphone|camera"`** (**không** dùng `phoneCall` như bản trong `NewFeature.md`: kiểu này chỉ dành cho app gọi điện mặc định của máy hoặc app dùng `ConnectionService`); `IncomingCallActivity` (`launchMode="singleTop"`, `showOnLockScreen`), `InCallActivity` (`launchMode="singleTop"`), `CallActionReceiver` (chỉ nhận nút **Từ chối / Kết thúc** từ thanh thông báo; nút **Nghe** là `PendingIntent.getActivity` mở `InCallActivity` — xem 2.3).
  - Chuỗi đa ngôn ngữ đủ 3 file: `values/strings.xml`, `values-vi/strings.xml`, `values-en/strings.xml`.

### Giai đoạn 5 — Bong bóng Lịch sử Cuộc gọi (`CALL`) & Gọi lại 1 Chạm (~0.5 ngày) — đã có code
- **Mục tiêu:** Hiển thị kết quả cuộc gọi trực quan ngay trong luồng tin nhắn và danh sách hội thoại.
- **Sửa file:**
  - [ChatRepository.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/data/repository/ChatRepository.java): Thêm `enqueueCallHistoryMessage(...)` dùng Outbox với ID cố định `"call_" + callId`, chỉ máy người gọi gọi hàm này; **không** làm đối soát `activeOutgoingCallId`. Giải mã `content` của tin `CALL` ở chỗ đọc / cập nhật `lastMessage`.
  - Tìm kiếm tin nhắn: loại `type = 'CALL'` khỏi kết quả. Thông báo tin mới (`ChatMessagingService`): giải mã `content` trước khi hiển thị.
  - `MessageEntity` (comment kiểu tin) và mọi chỗ rẽ nhánh theo `type`: thêm `CALL`.
  - [MessageAdapter.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/ui/chatdetail/MessageAdapter.java), `item_message_sent.xml`, `item_message_received.xml`: Hiển thị khối thẻ cuộc gọi (icon điện thoại/video + tiêu đề + thời lượng/trạng thái + tô màu `otter_error_red` cho cuộc gọi nhỡ đến); chạm vào bong bóng `CALL` để gọi lại đúng loại (`VOICE` hoặc `VIDEO`).
  - [ChatListAdapter.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/ui/chatlist/ChatListAdapter.java): Che nội dung cuộc gọi thành *"Tin nhắn bảo mật"* nếu hội thoại đang bật `isSecureMode`.

### Giai đoạn 5B — Sửa lỗi và bổ sung cho code đã viết (~1.5 ngày)
**A. Lỗi phải sửa trước khi gọi thử**
1. **Chuông không tự tắt:** hẹn giờ 35 giây và theo dõi trạng thái cuộc gọi chỉ nằm trong `IncomingCallActivity`. Khi máy nhận đang mở khoá, Android thường chỉ hiện thông báo nổi, không mở màn hình này → người gọi huỷ mà máy nhận vẫn reo mãi (`FLAG_INSISTENT`). Sửa: `IncomingCallHandler` tự theo dõi `/calls/{callId}`, tắt chuông khi rời `RINGING`, ghi `MISSED` khi quá 35 giây; đặt thêm `setTimeoutAfter(...)` cho thông báo để vẫn tự tắt nếu app bị dừng.
2. **Màn hình gọi có thể tự đóng ngay khi mở:** `InCallActivity` đóng khi `CallUiState` là `idle`, mà lúc vừa mở thì `CallService` chưa kịp chạy; trạng thái của cuộc gọi trước cũng còn lưu lại. Sửa: thêm trạng thái "đang khởi động", chỉ đóng khi đúng `callId` này đã kết thúc. (Phát hiện khi đọc code, cần xác nhận trên máy.)
3. **Gọi đi khi không có mạng bị treo:** bộ đếm 30 giây chỉ chạy sau khi Firestore ghi thành công, mà khi offline thì không bao giờ báo thành công. Sửa: kiểm tra mạng trước khi gọi và chạy bộ đếm ngay khi bấm gọi.

**B. Bổ sung theo yêu cầu đã chốt**
1. **Chờ kết nối lại 20 giây (2.5):** code đang để 15 giây, khi đối phương rớt mạng là 10 giây; chưa có nhịp tim, chưa giữ khung hình cuối (đang chuyển về avatar), chưa có tiếng bíp, chưa đổi thông báo. Dùng một hằng số `RECONNECT_TIMEOUT_MS = 20_000L` cho cả hai trường hợp.
2. **Giữ thời lượng khi mất kết nối (2.4):** `CallService.cleanupAndStop` và `CallMessageCodec.encode` đang đưa thời lượng về 0 nếu kết quả là `FAILED`.
3. **Tách thông báo tin nhắn và cuộc gọi (2.6).**
4. **Gợi ý cấp quyền toàn màn hình:** chưa có kiểm tra `canUseFullScreenIntent()` (2.3 mục 4).

- **Unit test thêm:** codec giữ thời lượng khi `FAILED`, mốc chờ 20 giây, quyết định có đổ chuông theo công tắc thông báo.
- **Kiểm chứng:** `.\gradlew.bat assembleDebug testDebugUnitTest` pass. Sau đó deploy rules và index, rồi gọi thử 2 máy đang mở app.
- **Trước khi deploy `firestore.rules`:** so với bản rules đang chạy trên Firebase và báo nhóm, vì deploy sẽ **ghi đè toàn bộ rules chung**.

### Giai đoạn 6 — Server nhỏ trên Vercel (Đổ chuông khi App tắt + Agora Token) (~1–1.5 ngày)
- **Mục tiêu:** Đánh thức máy nhận qua FCM ưu tiên cao ngay cả khi đã vuốt đóng app, và cấp Agora Token mà không để lộ khoá trong app. **Không cần nâng Firebase lên Blaze.**
- **Thư mục mới `call-server/` (Node.js 22, Vercel Functions):** `package.json` (`firebase-admin`, `agora-token`), `lib/firebase.js` (khởi tạo Admin SDK từ biến môi trường), `lib/auth.js` (kiểm tra ID token và quyền với cuộc gọi). Deploy từ máy bằng Vercel CLI, không cần nối repo nhóm.
- **3 hàm, đều là `POST` với `Authorization: Bearer <Firebase ID token>` và `{ "callId": "..." }`.** Server luôn tự đọc `/calls/{callId}`, không tin dữ liệu cuộc gọi do app gửi lên:
  1. **`api/notify-call.js`:** chỉ `callerId` được gọi, cuộc gọi phải còn `RINGING` và chưa quá 30 giây. Đọc `fcmToken` từ mọi phiên `/users/{calleeId}/sessions/*` (bỏ phiên `isRevoked == true` và token rỗng), gửi FCM **data-only** `INCOMING_CALL` với `priority = "high"`, TTL 30 giây; xoá token trả lỗi `registration-token-not-registered`.
     - Dữ liệu FCM phải đủ các trường app đang đọc: `type`, `callId`, `channelName`, `chatId`, `callerId`, `calleeId`, `callerName`, `callerAvatarUrl`, `callType`, `createdAtMs` (tất cả là chuỗi). Thiếu `callerId` hoặc `calleeId` thì app bỏ qua cuộc gọi.
  2. **`api/cancel-call.js`:** `callerId` hoặc `calleeId` được gọi, cuộc gọi phải **đã rời** `RINGING`. Gửi FCM `CALL_CANCELLED` tới mọi phiên của người nhận để tắt chuông (người gọi huỷ, hết giờ, hoặc đã nghe / từ chối ở máy khác).
  3. **`api/agora-token.js`:** `callerId` nhận token `uid = 1`, `calleeId` nhận token `uid = 2`, chỉ khi cuộc gọi chưa ở trạng thái cuối. Token hạn 1 giờ, chỉ dùng cho kênh `call_{callId}`.
  - Mã lỗi: `401` (ID token sai / hết hạn), `403` (không thuộc cuộc gọi), `409` (sai trạng thái), `500` (lỗi server). Phải `await` gửi FCM xong rồi mới trả lời, vì Vercel có thể dừng hàm ngay sau khi trả lời.
- **Bí mật:** `FIREBASE_SERVICE_ACCOUNT`, `AGORA_APP_ID`, `AGORA_APP_CERTIFICATE` chỉ nằm trong Environment Variables của Vercel. Thêm `call-server/.env*`, `call-server/.vercel/`, `call-server/node_modules/` vào `.gitignore` **trước khi** tạo các file này.
- **Cập nhật phía Android:**
  - `call/CallServerApi.java` (mới): lấy ID token bằng `getIdToken(false)`, gửi POST bằng `HttpURLConnection` trên luồng nền (project chưa có OkHttp, không cần thêm thư viện), timeout 10 giây; gặp `401` thì lấy token mới bằng `getIdToken(true)` và thử lại 1 lần. Địa chỉ server đọc từ `CALL_SERVER_URL` trong `local.properties` qua `BuildConfig`.
  - `CallService`: gọi `notify-call` **sau khi** Firestore xác nhận đã tạo cuộc gọi; gọi `cancel-call` sau khi cuộc gọi rời `RINGING`. `notify-call` lỗi thì cuộc gọi vẫn tiếp tục, vì máy nhận đang mở app vẫn đổ chuông qua `IncomingCallListener`.
  - `AgoraTokenProvider`: đổi từ hàm `generateAgoraToken` của Firebase sang gọi `agora-token`, vẫn bật bằng cờ `AGORA_USE_TOKEN_SERVER` có sẵn (tắt thì trả về `null`); khi Agora báo `onTokenPrivilegeWillExpire` thì xin token mới và gọi `renewToken`. Không lấy được token → báo lỗi, chuyển cuộc gọi sang `FAILED`.
  - [ChatMessagingService.java](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/app/src/main/java/com/prosumerchat/app/notification/ChatMessagingService.java): `INCOMING_CALL` (chưa quá 35 giây từ `createdAtMs`) → `IncomingCallHandler` kiểm tra bận / hiện `CallStyle` Full-Screen Notification; `CALL_CANCELLED` → tắt chuông **đúng `callId` đó**, bỏ qua nếu máy này đang trong chính cuộc gọi đó.
- **Dọn bản cũ:** sau khi server Vercel chạy được, xoá `functions/`, mục `functions` trong `firebase.json` và thư viện `firebase-functions`. Không deploy `functions/`.
- **Khác biệt đã chấp nhận so với Cloud Functions:** server không tự chạy khi Firestore thay đổi, app phải chủ động gọi. Vì vậy máy người gọi vẫn là bên ghi lịch sử (2.4) và máy nhận tự tắt chuông sau 35 giây nếu máy gọi mất mạng.
- **Kiểm chứng:** gọi từng hàm không có token → `401`; bằng tài khoản thứ ba → `403`. Vuốt đóng app ở máy B rồi gọi từ máy A → B đổ chuông; A huỷ → B tắt chuông.

### Giai đoạn 7 — Kiểm thử Tích hợp 2 Thiết bị & Hoàn thiện Hồ sơ (~0.5–1 ngày)
- **Tự động:** Chạy `.\gradlew.bat testDebugUnitTest` và `.\gradlew.bat assembleRelease` đảm bảo toàn bộ suite hiện có (75 test) + test mới của Giai đoạn 5B đều pass 100%, không cảnh báo R8.
- **Thực tế trên 2 máy (Samsung A22 + Emulator Pixel_8 / 2 điện thoại):**
  1. Gọi thoại & gọi video trên cùng WiFi và khác mạng (WiFi ↔ 4G).
  2. Vuốt app khỏi đa nhiệm ở máy B + khóa màn hình → máy A gọi → máy B sáng màn hình đổ chuông qua FCM trong ≤ 2–3 giây, chuông lặp tới khi bấm (`FLAG_INSISTENT`). Thử thêm: app đang chạy nền → chỉ **1** thông báo cho cuộc gọi (listener + FCM không trùng). Ghi vào báo cáo: **Buộc dừng** hoặc Samsung "Ứng dụng ngủ" thì không đổ chuông (giới hạn Android).
  3. Kiểm tra Tắt mic, Loa ngoài, Tắt/Bật camera, Đổi camera trước/sau, Cảm biến tiệm cận áp tai, Xoay ngang/dọc, Thoát ra Home rồi chạm thông báo quay lại.
  4. Kiểm tra các ca biên: Không nghe 30s → *"Cuộc gọi nhỡ"*; Máy B đang gọi → báo *"Đang bận"*; Hai máy bấm gọi cùng lúc; Bấm vào bong bóng lịch sử trong chat để gọi lại.
  5. Mất mạng khi đang gọi (thoại và video): bật chế độ máy bay ở một máy → **cả hai** máy giữ hình, có tiếng bíp và thông báo chờ; tắt chế độ máy bay trong 20 giây → gọi tiếp; để quá 20 giây → cả hai tự kết thúc. Thử thêm khi đối phương đang tắt mic + camera (không được báo nhầm mất mạng).
  6. Công tắc thông báo: tắt tin nhắn, bật cuộc gọi → vẫn đổ chuông; tắt cuộc gọi → im lặng, máy gọi báo không bắt máy.
  7. Máy B đang mở khoá và dùng app khác, A gọi rồi huỷ → chuông máy B tắt ngay. A gọi khi không có mạng → báo lỗi, không treo.
- **Tài liệu:** Cập nhật [WORKFLOW.md](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/WORKFLOW.md) (và [NewFeature.md](file:///D:/Data/MOPR/Lap-trinh-Mobile_Nhom5/NewFeature.md) nếu cần chốt chính thức Phương án B).

---

## 5. Phần Chuẩn bị Cần Bạn Cung cấp Trước Khi Vào Code

> [!TIP]
> Giai đoạn 5B và gọi thử 2 máy chỉ cần **`AGORA_APP_ID`** (chế độ Testing trên Agora Console, chưa cần bật Certificate hay server ngay lập tức), sau đó nối server Vercel ở **Giai đoạn 6**. Firebase giữ gói Spark suốt quá trình.

> [!IMPORTANT]
> **Báo nhóm trước khi sửa file dùng chung:** `app/build.gradle.kts` (nếu bỏ 32-bit khỏi `abiFilters`) và phần đăng nhập của Dev A (`ChatMessagingService`, `SessionManager`, `AuthRepository` — đổi token FCM theo phiên ở Giai đoạn 2).

1. **Agora Console (có hạn mức miễn phí hàng tháng, khoảng 10.000 phút — kiểm tra lại trên trang Agora):**
   - Tạo 1 project mới trên [console.agora.io](https://console.agora.io) ở **chế độ Testing (App ID only, chưa bật Certificate)** → gửi cho mình **`AGORA_APP_ID`** để ghi vào `local.properties` (file này đã nằm trong `.gitignore`, tuyệt đối không commit lên Git nhóm). Không cần tạo token tạm.
   - Khi sang Giai đoạn 6, bật **Primary Certificate** và tự nhập vào Environment Variables của Vercel. Từ lúc chỉ chấp nhận token, bản app cũ dùng token `null` sẽ không gọi được → cả nhóm phải cập nhật app.
2. **Firebase Console (Cho Giai đoạn 2 và Giai đoạn 6, giữ gói Spark):**
   - Giai đoạn 2: deploy `firestore.rules` và index qua Firebase Console hoặc `firebase-tools`, không cần Blaze.
   - Giai đoạn 6: Project settings → Service accounts → **Generate new private key**. File này có **toàn quyền với Firebase của nhóm**: báo nhóm trước khi tạo, không gửi vào chat, không để trong thư mục dự án, không đưa lên Git.
3. **Vercel (chỉ cho Giai đoạn 6):**
   - Tạo tài khoản gói **Hobby** (miễn phí, chỉ cho mục đích phi thương mại; xem lại điều kiện lúc đăng ký).
   - Tự nhập 3 biến `FIREBASE_SERVICE_ACCOUNT`, `AGORA_APP_ID`, `AGORA_APP_CERTIFICATE` trên trang Vercel, rồi ghi địa chỉ server vào `CALL_SERVER_URL` trong `local.properties`.
