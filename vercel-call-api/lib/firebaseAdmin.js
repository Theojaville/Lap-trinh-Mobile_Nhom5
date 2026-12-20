const admin = require("firebase-admin");

function getFirebaseAdmin() {
  if (!admin.apps.length) {
    const rawJson = process.env.FIREBASE_SERVICE_ACCOUNT_JSON;
    if (!rawJson) {
      throw new Error("FIREBASE_SERVICE_ACCOUNT_JSON is not configured");
    }
    const serviceAccount = JSON.parse(rawJson);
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
  getFirebaseAdmin,
  verifyBearerUser,
};
