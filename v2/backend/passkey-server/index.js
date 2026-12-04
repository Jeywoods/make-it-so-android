"use strict";

const express = require("express");
const cors = require("cors");
const { randomUUID } = require("node:crypto");
const { cert, initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const {
  FieldValue,
  Timestamp,
  getFirestore,
} = require("firebase-admin/firestore");
const {
  generateAuthenticationOptions,
  generateRegistrationOptions,
  verifyAuthenticationResponse,
  verifyRegistrationResponse,
} = require("@simplewebauthn/server");
const { isoBase64URL, isoUint8Array } = require("@simplewebauthn/server/helpers");

const PORT = Number(process.env.PORT || 3000);
const RP_NAME = process.env.PASSKEY_RP_NAME || "Make it So";
const RP_ID = process.env.PASSKEY_RP_ID || "androidlab1-e7091.web.app";

// Credential Manager reports this origin for native Android passkeys.
// It is the base64url-encoded SHA-256 of the app's signing certificate.
const ANDROID_ORIGIN =
  process.env.PASSKEY_ANDROID_ORIGIN ||
  "android:apk-key-hash:mjzPU01_fPP9H8ENTr4Sx22TDXKjoCzJHbT5zoSVDlA";

const EXPECTED_ORIGINS = [ANDROID_ORIGIN, `https://${RP_ID}`];
const CHALLENGE_TTL_MS = 5 * 60 * 1000;

// Demo mode: skip WebAuthn signature verification and trust the credential ID.
// Do not use this in production.
const MOCK_PASSKEYS =
  (process.env.MOCK_PASSKEYS || "false").toLowerCase() === "true";
const MOCK_UID = process.env.MOCK_UID || "";

const ANDROID_PACKAGE_NAME =
  process.env.ANDROID_PACKAGE_NAME || "com.google.firebase.example.makeitso";
const ANDROID_SHA256 =
  process.env.ANDROID_SHA256 ||
  "9A:3C:CF:53:4D:7F:7C:F3:FD:1F:C1:0D:4E:BE:12:C7:6D:93:0D:72:A3:A0:2C:C9:1D:B4:F9:CE:84:95:0E:50";

const rawServiceAccount = process.env.FIREBASE_SERVICE_ACCOUNT
  ? JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT)
  : undefined;

const serviceAccount = rawServiceAccount
  ? {
      projectId: rawServiceAccount.project_id ?? rawServiceAccount.projectId,
      clientEmail:
        rawServiceAccount.client_email ?? rawServiceAccount.clientEmail,
      privateKey: (
        rawServiceAccount.private_key ?? rawServiceAccount.privateKey
      )?.replace(/\\n/g, "\n"),
    }
  : undefined;

if (
  serviceAccount &&
  (!serviceAccount.projectId ||
    !serviceAccount.clientEmail ||
    !serviceAccount.privateKey)
) {
  throw new Error(
    "FIREBASE_SERVICE_ACCOUNT must contain project_id, client_email and private_key"
  );
}

initializeApp(
  serviceAccount
    ? { credential: cert(serviceAccount) }
    : undefined
);

const db = getFirestore();
const app = express();

app.use(cors());
app.use(express.json({ limit: "1mb" }));

function httpError(status, message) {
  const error = new Error(message);
  error.status = status;
  return error;
}

function readString(value, field) {
  if (typeof value !== "string" || value.length === 0) {
    throw httpError(400, `${field} is required`);
  }
  return value;
}

function asyncHandler(handler) {
  return (request, response, next) => {
    Promise.resolve(handler(request, response, next)).catch(next);
  };
}

async function requireUser(request, response, next) {
  const header = request.headers.authorization || "";
  const token = header.startsWith("Bearer ") ? header.slice(7) : "";
  if (!token) {
    response.status(401).json({ error: "Missing bearer token" });
    return;
  }

  try {
    request.user = await getAuth().verifyIdToken(token);
    next();
  } catch (error) {
    console.warn("Invalid Firebase ID token", error.message);
    response.status(401).json({ error: "Invalid or expired Firebase token" });
  }
}

async function consumeChallenge(challenge, type, uid) {
  const ref = db.collection("passkeyChallenges").doc(challenge);
  const snapshot = await ref.get();
  if (!snapshot.exists) {
    throw httpError(400, "Challenge not found or already used");
  }

  const data = snapshot.data();
  await ref.delete();

  if (data.type !== type) {
    throw httpError(400, "Challenge type mismatch");
  }
  if ((data.uid ?? null) !== uid) {
    throw httpError(403, "Challenge owner mismatch");
  }
  if (!data.expiresAt || data.expiresAt.toMillis() < Date.now()) {
    throw httpError(400, "Challenge expired");
  }
}

app.get("/health", (_request, response) => {
  response.json({ ok: true });
});

app.get("/.well-known/assetlinks.json", (_request, response) => {
  response.json([
    {
      relation: [
        "delegate_permission/common.handle_all_urls",
        "delegate_permission/common.get_login_creds",
      ],
      target: {
        namespace: "android_app",
        package_name: ANDROID_PACKAGE_NAME,
        sha256_cert_fingerprints: [ANDROID_SHA256],
      },
    },
  ]);
});

app.post(
  "/passkeys/register/options",
  requireUser,
  asyncHandler(async (request, response) => {
    const uid = request.user.uid;
    const user = await getAuth().getUser(uid);
    const existing = await db
      .collection("passkeys")
      .where("uid", "==", uid)
      .get();

    const excludeCredentials = existing.docs.map((doc) => {
      const transports = doc.get("transports");
      return Array.isArray(transports) && transports.length > 0
        ? { id: doc.id, transports }
        : { id: doc.id };
    });

    const options = await generateRegistrationOptions({
      rpName: RP_NAME,
      rpID: RP_ID,
      userID: isoUint8Array.fromUTF8String(uid),
      userName: user.email ?? uid,
      userDisplayName: user.displayName ?? user.email ?? uid,
      attestationType: "none",
      excludeCredentials,
      authenticatorSelection: {
        residentKey: "required",
        userVerification: "required",
      },
    });

    await db.collection("passkeyChallenges").doc(options.challenge).set({
      uid,
      type: "registration",
      expiresAt: Timestamp.fromMillis(
        Date.now() + CHALLENGE_TTL_MS
      ),
    });

    response.json({
      optionsJson: JSON.stringify(options),
      challenge: options.challenge,
    });
  })
);

app.post(
  "/passkeys/register/verify",
  requireUser,
  asyncHandler(async (request, response) => {
    const uid = request.user.uid;
    const responseJson = readString(
      request.body && request.body.responseJson,
      "responseJson"
    );
    const challenge = readString(
      request.body && request.body.challenge,
      "challenge"
    );

    await consumeChallenge(challenge, "registration", uid);

    let registrationResponse;
    try {
      registrationResponse = JSON.parse(responseJson);
    } catch {
      throw httpError(400, "responseJson is not valid JSON");
    }

    let credential;
    if (MOCK_PASSKEYS) {
      credential = {
        id:
          typeof registrationResponse.id === "string" &&
          registrationResponse.id.length > 0
            ? registrationResponse.id
            : `mock-${randomUUID()}`,
        publicKey: new Uint8Array(),
        counter: 0,
        transports: [],
      };
    } else {
      const verification = await verifyRegistrationResponse({
        response: registrationResponse,
        expectedChallenge: challenge,
        expectedOrigin: EXPECTED_ORIGINS,
        expectedRPID: RP_ID,
        requireUserVerification: true,
      });

      if (!verification.verified || !verification.registrationInfo) {
        throw httpError(401, "Passkey registration failed");
      }

      credential = verification.registrationInfo.credential;
    }

    const user = await getAuth().getUser(uid);

    await db.collection("passkeys").doc(credential.id).set({
      uid,
      email: user.email ?? null,
      displayName: user.displayName ?? null,
      publicKey: isoBase64URL.fromBuffer(credential.publicKey),
      counter: credential.counter,
      transports: credential.transports ?? [],
      createdAt: FieldValue.serverTimestamp(),
      lastUsedAt: FieldValue.serverTimestamp(),
      mocked: MOCK_PASSKEYS,
    });

    console.log(
      `Passkey registered: uid=${uid} credentialId=${credential.id} mocked=${MOCK_PASSKEYS}`
    );

    response.json({
      ok: true,
      credentialId: credential.id,
      mocked: MOCK_PASSKEYS,
    });
  })
);

app.post(
  "/passkeys/sign-in/options",
  asyncHandler(async (_request, response) => {
    const options = await generateAuthenticationOptions({
      rpID: RP_ID,
      userVerification: "required",
    });

    await db.collection("passkeyChallenges").doc(options.challenge).set({
      uid: null,
      type: "authentication",
      expiresAt: Timestamp.fromMillis(
        Date.now() + CHALLENGE_TTL_MS
      ),
    });

    response.json({
      optionsJson: JSON.stringify(options),
      challenge: options.challenge,
    });
  })
);

app.post(
  "/passkeys/sign-in/verify",
  asyncHandler(async (request, response) => {
    const responseJson = readString(
      request.body && request.body.responseJson,
      "responseJson"
    );
    const challenge = readString(
      request.body && request.body.challenge,
      "challenge"
    );

    await consumeChallenge(challenge, "authentication", null);

    let authenticationResponse;
    try {
      authenticationResponse = JSON.parse(responseJson);
    } catch {
      throw httpError(400, "responseJson is not valid JSON");
    }

    let passkey;
    let passkeySnapshot = null;

    if (MOCK_PASSKEYS && MOCK_UID) {
      passkey = { uid: MOCK_UID, publicKey: "", counter: 0 };
    } else {
      passkeySnapshot = await db
        .collection("passkeys")
        .doc(authenticationResponse.id)
        .get();
      if (!passkeySnapshot.exists) {
        throw httpError(401, "Unknown passkey");
      }
      passkey = passkeySnapshot.data();
    }

    if (
      typeof passkey.uid !== "string" ||
      typeof passkey.publicKey !== "string" ||
      typeof passkey.counter !== "number"
    ) {
      throw httpError(500, "Stored passkey is malformed");
    }

    if (!MOCK_PASSKEYS) {
      const credential = {
        id: authenticationResponse.id,
        publicKey: isoBase64URL.toBuffer(passkey.publicKey),
        counter: passkey.counter,
        ...(Array.isArray(passkey.transports) && passkey.transports.length > 0
          ? { transports: passkey.transports }
          : {}),
      };

      const verification = await verifyAuthenticationResponse({
        response: authenticationResponse,
        expectedChallenge: challenge,
        expectedOrigin: EXPECTED_ORIGINS,
        expectedRPID: RP_ID,
        credential,
        requireUserVerification: true,
      });

      if (!verification.verified) {
        throw httpError(401, "Passkey sign-in failed");
      }

      await passkeySnapshot.ref.update({
        counter: verification.authenticationInfo.newCounter,
        lastUsedAt: FieldValue.serverTimestamp(),
      });
    }

    const customToken = await getAuth().createCustomToken(passkey.uid);
    console.log(
      `Passkey sign-in: uid=${passkey.uid} mocked=${MOCK_PASSKEYS}`
    );
    response.json({
      customToken,
      uid: passkey.uid,
      mocked: MOCK_PASSKEYS,
    });
  })
);

app.use((error, _request, response, _next) => {
  console.error(error);
  response
    .status(error.status || 500)
    .json({ error: error.status ? error.message : "Passkey request failed" });
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`Passkey server listening on http://0.0.0.0:${PORT}`);
  console.log(`RP ID: ${RP_ID}`);
  console.log(`Expected origins: ${EXPECTED_ORIGINS.join(", ")}`);
  if (MOCK_PASSKEYS) {
    console.warn(
      "MOCK_PASSKEYS is enabled: WebAuthn verification is skipped. Use for demos only."
    );
  }
});
