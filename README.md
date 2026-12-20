This app was created with Codex under the direction of Blakkguard.

# Requestarr

Requestarr is an Android client for Lidarr. It supports artist and album lookup, adding music with Lidarr's monitoring options, and manually choosing a release in Interactive Search. Adding music leaves the initial automatic search off.

## Build from source

Use a JDK, Android SDK Platform 37.0, and Android SDK Build Tools 36.0.0. Set `ANDROID_HOME` to your Android SDK path and `JAVA_HOME` to your JDK path if needed. The app builds from source without third-party runtime libraries or Gradle.

Run `./build-apk.sh --unsigned` to produce `build/aligned.apk` for external signing. Run `./build-apk.sh` to produce a locally signed test APK at `build/requestarr.apk`.

## Connect

In Requestarr, enter the address and API key of your Lidarr server. In Lidarr, the existing key is under **Settings → General → Security**. The app stores the key on the device using Android Keystore-backed encryption.
