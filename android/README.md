# FinCore Android companion

Android 8+ account launcher. Sign in, Create account and Forgot password open the corresponding path on your configured HTTPS server in the system browser. See the project README for optional USB testing. It does not store login details or request permissions. The APK under downloads is signed with a preview certificate. The signing key is excluded. Uninstall a previous preview before installing a build signed with a new key.

For a fresh build, create an Android application project in Android Studio using package app.fincore.mobile, compile SDK 35 or higher, min SDK 26, target 35. Put Main.java in app/src/main/java/app/fincore/mobile, copy res to app/src/main/res and replace app/src/main/AndroidManifest.xml with this manifest (remove its package attribute for recent Gradle plugins). Use a Java 8+ source level. Generate a signed APK with your own key. Test on physical devices before distributing.
