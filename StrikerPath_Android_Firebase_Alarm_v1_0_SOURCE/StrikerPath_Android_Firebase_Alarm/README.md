# StrikerPath Android Timer (Firebase + local alarms)

Native Android project for Xperia 10 IV (Android 14). Retains the 3-account
`SPREM4` shared state used by the existing StrikerPath Windows v5.1.1 app.

**Build artifact is source only.** An Android SDK is needed to compile an APK.
A GitHub Actions workflow builds a debug APK without Node.js/Gradle locally.
See `START_HIER_DE.txt` for German step-by-step installation instructions.

- Firebase Auth email/password, encrypted refresh token via Android Keystore.
- Firestore REST `users/{uid}/sync/state` with updateTime CAS and offline merge.
- Optional Android Firebase SDK snapshot listener for near-real-time updates (requires separately registered Android app and `google-services.json` in `app/src/main/assets`). Without it, automatic REST polling every 10 seconds. With the listener, fallback REST reconciliation every two minutes.
- Notification shade chronometer counts to actual completion time.
- AlarmManager warning/finish alarms and lockscreen alert where allowed.
- Firebase Authentication and Firestore Android SDKs are downloaded by Gradle; no Node.js or own server.

The repository contains only public Firebase app identifiers, **not** user
credentials or ntfy Premium tokens. Only install APKs you build or trust.
