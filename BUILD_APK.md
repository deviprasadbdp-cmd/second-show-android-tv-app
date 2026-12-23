# Producing the APK

This source folder includes a GitHub Actions workflow at `.github/workflows/build-apk.yml`.

## Build without installing Android Studio locally

1. Create a new empty repository on GitHub.
2. Extract this ZIP and upload the contents of the `second-show-android-tv` folder to the repository's `main` branch.
3. Open the repository's **Actions** tab and choose **Build Second Show APK**.
4. Select **Run workflow**. The workflow installs JDK 17, Android SDK platform 35 and Gradle 8.9, then builds the debug APK.
5. Open the completed workflow run and download the `second-show-debug-apk` artifact. Inside it is `app-debug.apk`.

The APK is signed with the build runner's Android debug key. For a later update, keep a consistent signing key or uninstall the earlier debug build before installing a differently signed build.

## Build locally

Open the extracted folder in Android Studio, allow Gradle sync, then choose **Build > Build Bundle(s) / APK(s) > Build APK(s)**. The output should be under `app/build/outputs/apk/debug/`.
