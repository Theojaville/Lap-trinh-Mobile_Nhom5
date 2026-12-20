const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const logger = require("firebase-functions/logger");
const admin = require("firebase-admin");
const { RtcTokenBuilder, RtcRole } = require("agora-token");

admin.initializeApp();
const db = admin.firestore();
const messaging = admin.messaging();

const TERMINAL_STATUSES = new Set(["DECLINED", "MISSED", "BUSY", "ENDED", "FAILED"]);

async function getActiveSessionTokens(uid) {
  const snap = await db.collection("users").doc(uid).collection("sessions").get();
  const tokens = [];
  snap.forEach((doc) => {
    const data = doc.data() || {};
    if (data.isRevoked === true) return;
    if (typeof data.fcmToken === "string" && data.fcmToken.trim().length > 0) {
      tokens.push({ sessionId: doc.id, token: data.fcmToken.trim() });
    }
  });
  return tokens;
}

async function sendDataToUserSessions(uid, dataPayload, ttlMs) {
  const entries = await getActiveSessionTokens(uid);
  if (entries.length === 0) return;

  const response = await messaging.sendEachForMulticast({
    tokens: entries.map((e) => e.token),
    data: dataPayload,
    android: {
      priority: "high",
      ttl: ttlMs,
    },
  });

  const cleanupPromises = [];
  response.responses.forEach((res, idx) => {
    if (!res.success && res.error) {
      const code = res.error.code || "";
      if (
        code === "messaging/registration-token-not-registered" ||
        code === "messaging/invalid-registration-token"
      ) {
        cleanupPromises.push(
          db.collection("users").doc(uid).collection("sessions").doc(entries[idx].sessionId)
            .update({ fcmToken: "" })
            .catch(() => {})
        );
      }
    }
  });
  await Promise.all(cleanupPromises);
}

/**
 * 1. Đánh thức máy nhận khi có cuộc gọi mới (/calls/{callId})
 */
exports.onCallCreated = onDocumentCreated("calls/{callId}", async (event) => {
  const data = event.data && event.data.data();
  if (!data || data.status !== "RINGING") return;

  const createdAtMs = data.createdAt ? data.createdAt.toMillis() : Date.now();
  await sendDataToUserSessions(
    data.calleeId,
    {
      type: "INCOMING_CALL",
      callId: data.callId || event.params.callId,
      channelName: data.channelName || `call_${event.params.callId}`,
      chatId: data.chatId || "",
      callerId: data.callerId || "",
      callerName: data.callerName || "",
      callerAvatarUrl: data.callerAvatarUrl || "",
      calleeId: data.calleeId || "",
      callType: data.type || "VOICE",
      createdAtMs: String(createdAtMs),
    },
    30000
  );
});

/**
 * 2. Tắt chuông tức thì khi rời RINGING + ghi 1 tin CALL duy nhất khi kết thúc
 */
exports.onCallUpdated = onDocumentUpdated("calls/{callId}", async (event) => {
  const before = event.data && event.data.before.data();
  const after = event.data && event.data.after.data();
  if (!before || !after) return;

  const callId = after.callId || event.params.callId;

  // Tắt chuông trên mọi thiết bị của người nhận khi cuộc gọi không còn RINGING
  if (before.status === "RINGING" && after.status !== "RINGING") {
    await sendDataToUserSessions(
      after.calleeId,
      {
        type: "CALL_CANCELLED",
        callId,
      },
      15000
    );
  }

  // Chỉ ghi lịch sử đúng 1 lần khi chuyển sang trạng thái cuối
  if (!TERMINAL_STATUSES.has(before.status) && TERMINAL_STATUSES.has(after.status)) {
    let durationSec = 0;
    if (after.status === "ENDED" && after.answeredAt && after.endedAt) {
      const diffMs = after.endedAt.toMillis() - after.answeredAt.toMillis();
      durationSec = diffMs > 0 ? Math.floor(diffMs / 1000) : 0;
    }
    const callType = after.type === "VIDEO" ? "VIDEO" : "VOICE";
    const encodedContent = `CALL|${callType}|${after.status}|${durationSec}`;
    const messageId = `call_${callId}`;
    const chatId = after.chatId;
    if (!chatId) return;

    const batch = db.batch();
    const msgRef = db.collection("chats").doc(chatId).collection("messages").doc(messageId);
    batch.set(
      msgRef,
      {
        messageId,
        clientTempId: messageId,
        chatId,
        senderId: after.callerId,
        senderName: after.callerName || "",
        type: "CALL",
        content: encodedContent,
        status: "SENT",
        isEdited: false,
        isRecalled: false,
        timestamp: admin.firestore.FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    const chatRef = db.collection("chats").doc(chatId);
    const chatUpdate = {
      lastMessage: {
        messageId,
        senderId: after.callerId,
        senderName: after.callerName || "",
        content: encodedContent,
        type: "CALL",
        timestamp: admin.firestore.FieldValue.serverTimestamp(),
      },
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    };
    if (after.status === "MISSED" && after.calleeId) {
      chatUpdate[`unreadCount.${after.calleeId}`] = admin.firestore.FieldValue.increment(1);
    }
    batch.set(chatRef, chatUpdate, { merge: true });
    await batch.commit();
  }
});

/**
 * 3. Cấp Agora RTC Token động theo callId (không lộ App Certificate trong APK)
 */
exports.generateAgoraToken = onCall(async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  const callId = request.data && request.data.callId;
  if (!callId || typeof callId !== "string") {
    throw new HttpsError("invalid-argument", "callId is required.");
  }

  const appId = process.env.AGORA_APP_ID;
  const appCertificate = process.env.AGORA_APP_CERTIFICATE;
  if (!appId || !appCertificate) {
    throw new HttpsError("failed-precondition", "Agora credentials are not configured.");
  }

  const callSnap = await db.collection("calls").doc(callId).get();
  if (!callSnap.exists) {
    throw new HttpsError("not-found", "Call not found.");
  }
  const callData = callSnap.data();
  const uid = request.auth.uid;
  let agoraUid = 0;
  if (uid === callData.callerId) {
    agoraUid = callData.callerAgoraUid || 1;
  } else if (uid === callData.calleeId) {
    agoraUid = callData.calleeAgoraUid || 2;
  } else {
    throw new HttpsError("permission-denied", "User is not a participant of this call.");
  }

  const channelName = callData.channelName || `call_${callId}`;
  const expireSeconds = 3600;
  const privilegeExpiredTs = Math.floor(Date.now() / 1000) + expireSeconds;
  const token = RtcTokenBuilder.buildTokenWithUid(
    appId,
    appCertificate,
    channelName,
    agoraUid,
    RtcRole.PUBLISHER,
    privilegeExpiredTs,
    privilegeExpiredTs
  );
  logger.info(`Issued Agora token for call=${callId}, agoraUid=${agoraUid}`);
  return { token };
});

/**
 * 4. Dọn cuộc gọi RINGING bị treo quá 60 giây
 */
exports.cleanupStaleCalls = onSchedule("every 5 minutes", async () => {
  const cutoff = admin.firestore.Timestamp.fromMillis(Date.now() - 60000);
  const staleSnap = await db
    .collection("calls")
    .where("status", "==", "RINGING")
    .where("createdAt", "<", cutoff)
    .limit(50)
    .get();

  if (staleSnap.empty) return;
  const batch = db.batch();
  staleSnap.forEach((doc) => {
    batch.update(doc.ref, {
      fromStatus: "RINGING",
      status: "MISSED",
      endedAt: admin.firestore.FieldValue.serverTimestamp(),
      endedBy: "system",
      durationSec: 0,
    });
  });
  await batch.commit();
});
