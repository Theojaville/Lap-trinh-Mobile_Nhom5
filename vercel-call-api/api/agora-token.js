const { RtcTokenBuilder, RtcRole } = require("agora-token");
const { getFirebaseAdmin, verifyBearerUser } = require("../lib/firebaseAdmin");

module.exports = async function handler(req, res) {
  if (req.method !== "POST") {
    return res.status(405).json({ error: "Method not allowed" });
  }

  try {
    const decodedToken = await verifyBearerUser(req);
    const uid = decodedToken.uid;

    const body = typeof req.body === "string" ? JSON.parse(req.body || "{}") : (req.body || {});
    const callId = typeof body.callId === "string" ? body.callId.trim() : "";
    if (!callId) {
      return res.status(400).json({ error: "callId is required" });
    }

    const appId = (process.env.AGORA_APP_ID || "").trim();
    const appCertificate = (process.env.AGORA_APP_CERTIFICATE || "").trim();
    if (!appId || !appCertificate) {
      return res.status(500).json({ error: "Agora credentials are not configured" });
    }

    const db = getFirebaseAdmin().firestore();
    const callSnap = await db.collection("calls").doc(callId).get();
    if (!callSnap.exists) {
      return res.status(404).json({ error: "Call not found" });
    }

    const callData = callSnap.data() || {};
    let agoraUid = 0;
    if (uid === callData.callerId) {
      agoraUid = callData.callerAgoraUid || 1;
    } else if (uid === callData.calleeId) {
      agoraUid = callData.calleeAgoraUid || 2;
    } else {
      return res.status(403).json({ error: "User is not a participant of this call" });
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

    return res.status(200).json({ token, channelName, agoraUid });
  } catch (err) {
    const status = err.statusCode || (err.code && String(err.code).startsWith("auth/") ? 401 : 500);
    console.error("agora-token error:", err && err.message ? err.message : "unknown");
    return res.status(status).json({
      error: status === 500 ? "Internal server error" : (err.message || "Request rejected"),
    });
  }
};
