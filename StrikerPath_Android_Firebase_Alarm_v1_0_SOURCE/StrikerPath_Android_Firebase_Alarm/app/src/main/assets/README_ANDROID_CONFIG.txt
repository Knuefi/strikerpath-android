OPTIONAL FOR FAST FIREBASE LIVE UPDATES:
1. Firebase console > Timer > Add app > Android.
2. Android package name: com.strikerpath.timer.
3. Download google-services.json (ordinary client config, NOT a service-account key).
4. Copy google-services.json into THIS DIRECTORY before building APK.
Without it, the app still works with Firebase REST synchronization every 10 seconds.
