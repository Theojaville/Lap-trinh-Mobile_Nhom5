const { getFirebaseAdmin, verifyBearerUser } = require("../lib/firebaseAdmin");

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

module.exports = async function handler(req, res) {
  if (req.method !== "POST") {
    return res.status(405).json({ error: "Method not allowed" });
  }

  try {
    const decodedToken = await verifyBearerUser(req);
    const uid = decodedToken.uid;

    const body = typeof req.body === "string" ? JSON.parse(req.body || "{}") : (req.body || {});
    const callId = typeof body.callId === "string" ? body.callId.trim() : "";
    const event = typeof body.event === "string" ? body.event.trim() : "INCOMING_CALL";
    if (!callId) {
      return res.status(400).json({ error: "callId is required" });
    }

    const fb = getFirebaseAdmin();
    const db = fb.firestore();
    const messaging = fb.messaging();

    const callSnap = await db.collection("calls").doc(callId).get();
    if (!callSnap.exists) {
      return res.status(404).json({ error: "Call not found" });
    }
    const callData = callSnap.data() || {};
    if (uid !== callData.callerId && uid !== callData.calleeId) {
      return res.status(403).json({ error: "User is not a participant of this call" });
    }

    if (event === "CALL_CANCELLED") {
      const sent = await sendDataToUserSessions(
        db,
        messaging,
        callData.calleeId,
        {
          type: "CALL_CANCELLED",
          callId,
        },
        15000
      );
      return res.status(200).json({ ok: true, sent });
    }

    if (callData.status !== "RINGING") {
      return res.status(200).json({ ok: true, skipped: "not_ringing" });
    }

    const createdAtMs = callData.createdAt ? callData.createdAt.toMillis() : Date.now();
    const sent = await sendDataToUserSessions(
      db,
      messaging,
      callData.calleeId,
      {
        type: "INCOMING_CALL",
        callId: callData.callId || callId,
        channelName: callData.channelName || `call_${callId}`,
        chatId: callData.chatId || "",
        callerId: callData.callerId || "",
        callerName: callData.callerName || "",
        callerAvatarUrl: callData.callerAvatarUrl || "",
        calleeId: callData.calleeId || "",
        callType: callData.type || "VOICE",
        createdAtMs: String(createdAtMs),
      },
      30000
    );

    return res.status(200).json({ ok: true, sent });
  } catch (err) {
    const status = err.statusCode || (err.code && String(err.code).startsWith("auth/") ? 401 : 500);
    console.error("call-notify error:", err);
    return res.status(status).json({ error: err.message || "Internal server error" });
  }
};
