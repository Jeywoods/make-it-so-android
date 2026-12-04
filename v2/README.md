<img width="1062" alt="Make it So Version 2" src="https://github.com/user-attachments/assets/57b9cdef-3fa7-4620-a33e-32db9c704ff4" />

## Make it So Version 2

This is a sample Android app that demonstrates how to use Firebase Authentication, Credential Manager, passkeys, Crashlytics and Cloud Firestore. Make it So is a simple to-do list application that allows the user to add and edit to-do items, add flags and priorities, and mark the tasks as completed.

## Setting up Firebase

In order for this app to work, you will need to create a [Firebase project](https://firebase.google.com/):

1. Clone this repository.
1. Create a Firebase project in the [Firebase Console](https://console.firebase.google.com/).
1. Follow [these steps](https://firebase.google.com/docs/android/setup#register-app) to register the Make it So app in your Firebase project.
1. Follow [these steps](https://firebase.google.com/docs/android/setup#add-config-file) to add the Firebase Android configuration file to `v2/app/google-services.json`.
1. Add the SHA-1 of your debug signing key to the Android app in Firebase Console. For the standard debug keystore:
   ```powershell
   keytool -list -v -keystore "$env:USERPROFILE\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
   ```
1. [Create a Cloud Firestore database](https://firebase.google.com/docs/firestore/quickstart#create) in your Firebase project.
1. Enable **Email/Password** and **Google** providers under Authentication → Sign-in method.
1. Deploy the Firestore rules:
   ```powershell
   cd v2/backend
   firebase deploy --only firestore:rules --project androidlab1-e7091
   ```
1. Run the app using Android Studio Ladybug+ on a device/emulator with API level 23 or above. Google sign-in and passkeys require a device/emulator image with Google Play services.

> `v2/app/google-services.json` is intentionally ignored by git. Every developer must provide their own file.
>
> If you use a different Firebase project, also update `WEB_CLIENT_ID` in `v2/app/build.gradle.kts`, the project ID in `v2/backend/.firebaserc`, and the passkey RP ID / asset links values described below.

## Passkeys

Passkeys are implemented through Android Credential Manager and a small relying-party server in `v2/backend/passkey-server`. The server creates WebAuthn challenges, verifies registration/authentication responses, stores public keys in Firestore and issues Firebase custom tokens.

### Digital Asset Links

Credential Manager verifies that the app is allowed to use the relying-party domain. The Digital Asset Links file is in:

`v2/backend/hosting/.well-known/assetlinks.json`

It is deployed with Firebase Hosting to:

`https://androidlab1-e7091.web.app/.well-known/assetlinks.json`

The file contains the package name and the SHA-256 fingerprint of the debug signing key. If you use another signing key, update both:

- `sha256_cert_fingerprints` in `assetlinks.json`;
- `PASSKEY_ANDROID_ORIGIN` for the passkey server.

`PASSKEY_ANDROID_ORIGIN` is the base64url encoding of the same SHA-256 bytes, prefixed with `android:apk-key-hash:`.

Deploy the asset links file and the Firestore rules (Firebase Hosting works on the free Spark plan):

```powershell
cd v2/backend
firebase deploy --only hosting,firestore:rules --project androidlab1-e7091
```

### Running the passkey server

1. Install Node.js 22 or newer.
1. Create a service account key: Firebase Console → Project settings → Service accounts → Generate new private key. Do not commit this file; `v2/backend/.gitignore` excludes common service-account file names.
1. Install the server dependencies:
   ```powershell
   cd v2/backend/passkey-server
   npm install
   ```
1. Start the server with the service account:
   ```powershell
   $env:GOOGLE_APPLICATION_CREDENTIALS="C:\path\to\service-account.json"
   npm start
   ```
   Alternatively, put the whole service account JSON into the `FIREBASE_SERVICE_ACCOUNT` environment variable.

The server listens on port `3000` by default. It also serves `/.well-known/assetlinks.json` if you host it on the relying-party domain.

### Pointing the app at the server

The default `PASSKEY_SERVER_URL` is `http://10.0.2.2:3000`, which works from an Android emulator with the server running on the host machine.

For a physical device, use `adb reverse`:

```powershell
adb reverse tcp:3000 tcp:3000
```

and build with:

```powershell
cd v2
.\gradlew.bat :app:assembleDebug -PPASSKEY_SERVER_URL=http://127.0.0.1:3000
```

Or point the app at a public HTTPS URL:

```powershell
.\gradlew.bat :app:assembleDebug -PPASSKEY_SERVER_URL=https://your-passkey-server.example.com
```

Cleartext HTTP is enabled only in the debug manifest. Use HTTPS for release builds.

### Using passkeys in the app

- Sign in with email/password or Google.
- Open **Settings → Add passkey** to register a passkey for the current account.
- On the sign-in screen, tap **Sign in with passkey** to sign in using Credential Manager.
- Passkey sign-in returns a Firebase custom token from the server and establishes a normal Firebase session.
- The device must run Android 9+ with Google Play services and have a screen lock. On an emulator, use an image with Google Play.

### Mock mode for the demo

The server verifies WebAuthn responses by default. If you explicitly want the simpler demo behavior allowed by the assignment, start it with:

```powershell
$env:MOCK_PASSKEYS="true"
npm start
```

In this mode the server skips cryptographic verification, trusts the credential ID and still issues a Firebase custom token. Registration is stored and sign-in works through Credential Manager as usual.

You can also set `MOCK_UID` to a Firebase user UID. In that case any passkey will sign in as that user, even if it was not registered by the server:

```powershell
$env:MOCK_PASSKEYS="true"
$env:MOCK_UID="your-firebase-uid"
npm start
```

> This mode is insecure and is only intended for the assignment demo. Leave `MOCK_PASSKEYS=false` for real verification.

Passkey records are stored in Firestore:

- `passkeys/{credentialId}` — public key, counter, owner UID;
- `passkeyChallenges/{challenge}` — short-lived registration/authentication challenges.

Both collections deny all client reads/writes by Firestore rules. Only the passkey server (Firebase Admin SDK) can access them.

Challenges are deleted after they are consumed. You can additionally enable a Firestore TTL policy on the `passkeyChallenges.expiresAt` field to remove abandoned challenges automatically.
