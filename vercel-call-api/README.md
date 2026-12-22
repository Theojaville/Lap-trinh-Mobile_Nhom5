# OTTER Call API trên Vercel (0đ, không cần thẻ tín dụng)

Backend serverless Node.js 22 thay cho Firebase Cloud Functions (không cần nâng gói Blaze):
- `POST /api/agora-token`: xác thực Firebase ID Token, kiểm tra thành viên của `/calls/{callId}` trên Firestore và cấp Agora RTC Token động (hạn 1 giờ cho mỗi cuộc gọi).
- `POST /api/call-notify`: bắn FCM Data ưu tiên cao (`INCOMING_CALL` / `CALL_CANCELLED`) tới các phiên đang hoạt động của người nhận.
- `POST /api/message-notify` (`{ chatId, messageId }`): người gửi gọi sau khi tin đã lên Firestore. Server kiểm tra người gọi đúng là người gửi, tin còn mới (≤ 10 phút), chat 1-1 chưa bị chặn, rồi gửi FCM Data `NEW_MESSAGE` tới mọi phiên của từng người nhận, bỏ qua người đã tắt thông báo chat đó (`users/{uid}/chat_prefs/{chatId}`). Chat bảo mật không gửi nội dung. Mỗi tin chỉ gửi một lần nhờ `push_receipts/{chatId}_{messageId}`.

## Cách deploy miễn phí lên Vercel (2 phút)

1. Vào **Firebase Console** → **Project Settings** → tab **Service accounts** → bấm **Generate new private key** để tải file JSON tài khoản dịch vụ về máy (giữ bí mật, không commit lên Git).
2. Đăng nhập [vercel.com](https://vercel.com) bằng GitHub (gói Hobby miễn phí).
3. Bấm **Add New → Project** (hoặc dùng Vercel CLI: `npm i -g vercel && cd vercel-call-api && vercel --prod`).
   - Nếu deploy từ GitHub: chọn repo và đặt **Root Directory** là `vercel-call-api`.
4. Trong **Settings → Environment Variables** trên Vercel, thêm 3 biến:
   - `AGORA_APP_ID`: App ID Agora của bạn (vd `34a33461579548cbac345ece65e6468f`)
   - `AGORA_APP_CERTIFICATE`: Primary Certificate của project Agora đó
   - `FIREBASE_SERVICE_ACCOUNT_JSON`: dán **toàn bộ nội dung 1 dòng** của file JSON tải ở bước 1
5. Redeploy để nhận biến môi trường, copy URL Vercel (vd `https://otter-call-api.vercel.app`) và điền vào `local.properties` của Android:
   ```properties
   AGORA_APP_ID=34a33461579548cbac345ece65e6468f
   AGORA_USE_TOKEN_SERVER=true
   CALL_SERVER_BASE_URL=https://otter-call-api.vercel.app
   ```
