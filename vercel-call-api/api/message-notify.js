const { getFirebaseAdmin, verifyBearerUser } = require("../lib/firebaseAdmin");
const { sendDataToUserSessions } = require("../lib/push");

// Chỉ báo tin còn mới: chặn gửi lại tin cũ để spam thông báo.
const MAX_MESSAGE_AGE_MS = 10 * 60 * 1000;
// Tin đã gửi được giữ trên FCM tối đa 1 ngày nếu máy nhận đang tắt.
const MESSAGE_TTL_MS = 24 * 60 * 60 * 1000;
const MAX_PREVIEW_LENGTH = 200;
const MAX_RECIPIENTS = 256;
const NOTIFY_TYPES = ["TEXT", "IMAGE", "VIDEO", "VOICE", "FILE", "TASK"];

function isMutedNow(pref, nowMs) {
  if (!pref || pref.isMuted !== true) return false;
  const until = typeof pref.mutedUntil === "number" ? pref.mutedUntil : 0;
  return until <= 0 || until > nowMs;
}

function truncate(text, max) {
  const oneLine = String(text || "").replace(/\s+/g, " ").trim();
  return oneLine.length <= max ? oneLine : oneLine.slice(0, max - 1).trim() + "…";
}

/**
 * POST /api/message-notify  { chatId, messageId }
 * Người gửi gọi sau khi tin đã lên Firestore. Server tự đọc tin và phòng chat để kiểm tra,
 * rồi gửi FCM data "NEW_MESSAGE" tới mọi phiên của từng người nhận (bỏ qua người đã tắt
 * thông báo chat này). Chat bảo mật: không gửi nội dung tin qua FCM.
 */
module.exports = async function handler(req, res) {
  if (req.method !== "POST") {
    return res.status(405).json({ error: "Method not allowed" });
  }

  try {
    const decodedToken = await verifyBearerUser(req);
    const uid = decodedToken.uid;

    const body = typeof req.body === "string" ? JSON.parse(req.body || "{}") : (req.body || {});
    const chatId = typeof body.chatId === "string" ? body.chatId.trim() : "";
    const messageId = typeof body.messageId === "string" ? body.messageId.trim() : "";
    if (!chatId || !messageId || chatId.includes("/") || messageId.includes("/")) {
      return res.status(400).json({ error: "chatId and messageId are required" });
    }

    const fb = getFirebaseAdmin();
    const db = fb.firestore();
    const messaging = fb.messaging();

    const chatRef = db.collection("chats").doc(chatId);
    const [chatSnap, msgSnap] = await Promise.all([
      chatRef.get(),
      chatRef.collection("messages").doc(messageId).get(),
    ]);
    if (!chatSnap.exists || !msgSnap.exists) {
      return res.status(404).json({ error: "Message not found" });
    }
    const chat = chatSnap.data() || {};
    const msg = msgSnap.data() || {};
    const memberIds = Array.isArray(chat.memberIds) ? chat.memberIds : [];

    if (msg.senderId !== uid || !memberIds.includes(uid)) {
      return res.status(403).json({ error: "Only the sender can notify this message" });
    }
    const msgType = typeof msg.type === "string" ? msg.type : "TEXT";
    if (!NOTIFY_TYPES.includes(msgType) || msg.isRecalled === true) {
      return res.status(200).json({ ok: true, skipped: "type" });
    }
    const nowMs = Date.now();
    const sentAtMs = msg.timestamp && msg.timestamp.toMillis ? msg.timestamp.toMillis() : nowMs;
    if (nowMs - sentAtMs > MAX_MESSAGE_AGE_MS) {
      return res.status(200).json({ ok: true, skipped: "stale" });
    }

    const chatType = typeof chat.type === "string" ? chat.type : "DIRECT";
    if (chatType === "SAVED") {
      return res.status(200).json({ ok: true, skipped: "saved" });
    }
    if (chatType === "DIRECT") {
      const friendship = await db.collection("friendships").doc(chatId).get();
      if (friendship.exists && (friendship.data() || {}).status === "BLOCKED") {
        return res.status(200).json({ ok: true, skipped: "blocked" });
      }
    }

    // Mỗi tin chỉ báo một lần (máy gửi có thể gọi lại khi thử lại mạng).
    try {
      await db.collection("push_receipts").doc(`${chatId}_${messageId}`).create({
        chatId,
        messageId,
        senderId: uid,
        createdAt: fb.firestore.FieldValue.serverTimestamp(),
      });
    } catch (e) {
      if (e && (e.code === 6 || String(e.message || "").includes("ALREADY_EXISTS"))) {
        return res.status(200).json({ ok: true, skipped: "duplicate" });
      }
      throw e;
    }

    const secure = chat.isSecureMode === true;
    const profiles = chat.memberProfiles || {};
    const senderProfile = profiles[uid] || {};
    const senderName = truncate(senderProfile.displayName || msg.senderName || "", 80);
    const payload = {
      type: "NEW_MESSAGE",
      chatId,
      messageId,
      chatType,
      chatTitle: chatType === "GROUP" ? truncate(chat.title || "", 80) : "",
      senderId: uid,
      senderName,
      msgType,
      preview: secure ? "" : (msgType === "TEXT" ? truncate(msg.content, MAX_PREVIEW_LENGTH)
        : (msgType === "FILE" ? truncate(msg.fileName || "", 80)
        : (msgType === "TASK" ? truncate(msg.content, 120) : ""))),
      albumCount: String(typeof msg.albumCount === "number" ? msg.albumCount : 0),
      secure: secure ? "true" : "false",
      sentAtMs: String(sentAtMs),
    };

    const recipients = memberIds.filter((m) => typeof m === "string" && m && m !== uid)
      .slice(0, MAX_RECIPIENTS);
    let sent = 0;
    await Promise.all(recipients.map(async (recipientId) => {
      const prefSnap = await db.collection("users").doc(recipientId)
        .collection("chat_prefs").doc(chatId).get();
      if (isMutedNow(prefSnap.exists ? prefSnap.data() : null, nowMs)) {
        return;
      }
      sent += await sendDataToUserSessions(db, messaging, recipientId,
        { ...payload, recipientId }, MESSAGE_TTL_MS);
    }));

    return res.status(200).json({ ok: true, sent });
  } catch (err) {
    const status = err.statusCode || (err.code && String(err.code).startsWith("auth/") ? 401 : 500);
    console.error("message-notify error:", err && err.message ? err.message : "unknown");
    return res.status(status).json({
      error: status === 500 ? "Internal server error" : (err.message || "Request rejected"),
    });
  }
};
