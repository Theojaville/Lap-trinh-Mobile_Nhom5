const admin = require("firebase-admin");

/**
 * Trích xuất và parse object JSON đầu tiên hợp lệ từ biến môi trường,
 * chịu được BOM, khoảng trắng, Base64 hoặc ký tự rác bám ở đầu/cuối.
 */
function parseServiceAccountJson(raw) {
  if (typeof raw !== "string") {
    throw new Error("FIREBASE_SERVICE_ACCOUNT_JSON is not configured");
  }
  let text = raw.replace(/^\uFEFF/, "").trim();
  if (!text) {
    throw new Error("FIREBASE_SERVICE_ACCOUNT_JSON is empty");
  }
  if (!text.startsWith("{")) {
    try {
      const decoded = Buffer.from(text, "base64").toString("utf8").replace(/^\uFEFF/, "").trim();
      if (decoded.startsWith("{")) {
        text = decoded;
      }
    } catch (_) {
      // ignore base64 fallback failure
    }
  }

  const startIdx = text.indexOf("{");
  if (startIdx < 0) {
    throw new Error("Invalid service account JSON format");
  }

  let depth = 0;
  let inString = false;
  let escaped = false;
  let endIdx = -1;

  for (let i = startIdx; i < text.length; i++) {
    const ch = text[i];
    if (inString) {
      if (escaped) {
        escaped = false;
      } else if (ch === "\\") {
        escaped = true;
      } else if (ch === "\"") {
        inString = false;
      }
      continue;
    }
    if (ch === "\"") {
      inString = true;
    } else if (ch === "{") {
      depth++;
    } else if (ch === "}") {
      depth--;
      if (depth === 0) {
        endIdx = i;
        break;
      }
    }
  }

  if (endIdx < 0) {
    throw new Error("Incomplete service account JSON object");
  }

  const parsed = JSON.parse(text.slice(startIdx, endIdx + 1));
  if (typeof parsed.private_key === "string") {
    parsed.private_key = parsed.private_key.replace(/\\n/g, "\n");
  }
  if (!parsed.project_id || !parsed.client_email || !parsed.private_key) {
    throw new Error("Service account JSON missing required fields");
  }
  return parsed;
}

function getFirebaseAdmin() {
  if (!admin.apps.length) {
    const serviceAccount = parseServiceAccountJson(process.env.FIREBASE_SERVICE_ACCOUNT_JSON);
    admin.initializeApp({
      credential: admin.credential.cert(serviceAccount),
    });
  }
  return admin;
}

async function verifyBearerUser(req) {
  const authHeader = req.headers.authorization || req.headers.Authorization || "";
  if (!authHeader.startsWith("Bearer ")) {
    const err = new Error("Missing Bearer token");
    err.statusCode = 401;
    throw err;
  }
  const idToken = authHeader.slice(7).trim();
  if (!idToken) {
    const err = new Error("Empty Bearer token");
    err.statusCode = 401;
    throw err;
  }
  const fb = getFirebaseAdmin();
  return fb.auth().verifyIdToken(idToken);
}

module.exports = {
  parseServiceAccountJson,
  getFirebaseAdmin,
  verifyBearerUser,
};
