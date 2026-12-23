/**
 * Gửi FCM data tới mọi phiên còn hiệu lực của một người dùng
 * (/users/{uid}/sessions/{sessionId}.fcmToken). Token hết hạn thì xoá khỏi phiên.
 */
async function sendDataToUserSessions(db, messaging, uid, dataPayload, ttlMs) {
  const snap = await db.collection("users").doc(uid).collection("sessions").get();
  const entries = [];
  snap.forEach((doc) => {
    const data = doc.data() || {};
    if (data.isRevoked === true) return;
    if (typeof data.fcmToken === "string" && data.fcmToken.trim().length > 0) {
      entries.push({ sessionId: doc.id, token: data.fcmToken.trim() });
    }
  });
  if (entries.length === 0) return 0;

  const response = await messaging.sendEachForMulticast({
    tokens: entries.map((e) => e.token),
    data: dataPayload,
    android: {
      priority: "high",
      ttl: ttlMs,
    },
  });

  const cleanup = [];
  response.responses.forEach((r, idx) => {
    if (!r.success && r.error) {
      const code = r.error.code || "";
      if (
        code === "messaging/registration-token-not-registered" ||
        code === "messaging/invalid-registration-token"
      ) {
        cleanup.push(
          db.collection("users").doc(uid).collection("sessions").doc(entries[idx].sessionId)
            .update({ fcmToken: "" })
            .catch(() => {})
        );
      }
    }
  });
  await Promise.all(cleanup);
  return response.successCount || 0;
}

module.exports = { sendDataToUserSessions };
