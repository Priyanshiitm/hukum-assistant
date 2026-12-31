# Hukum: voice assistant for Android

Speak or type in English or Hinglish. Hukum opens apps, calls, prepares messages, sets alarms and timers, plays music,
searches, navigates, and controls the torch and volume.

## Get the app on your phone

1. Create a new **private** GitHub repository.
2. Unzip this project. Upload everything inside the `hukum-assistant` folder, including the `.github` folder.
   If `.github` did not upload, choose **Add file > Create new file**, name it `.github/workflows/2-build.yml`, and paste
   that file's text. Do the same for `1-create-signing-key.yml`.
3. Open **Actions > 2 Build app** and wait for the green tick.
4. Download **hukum-test-apk**, unzip it, and install the APK on your phone.

A later test APK may refuse to install over an older one. Uninstall the old one first.

## Get the Play Store file (.aab)

1. In **Settings > Secrets and variables > Actions**, add a secret `KEYSTORE_PASSWORD` with a strong password. Save the password somewhere safe.
2. Run **Actions > 1 Create signing key** once. Download the result within a day and back up `upload.jks`.
3. Add a second secret, `KEYSTORE_BASE64`, with the full text of `KEYSTORE_BASE64.txt`.
4. Run **Actions > 2 Build app** again and download **hukum-play-store-aab**.

## Before you publish

- Put your email in `play-store/privacy-policy.html` and host that page at a public address.
- Take at least 2 screenshots on your phone. The icon and feature graphic are in `play-store/`.
- Check that the name "Hukum" is free on the Play Store. `applicationId` in `app/build.gradle.kts` cannot change after the first upload.

## Adding a command

Add the phrase in `Commands.kt`, the action in `Executor.kt`, and an example in `ParserTest.kt`.
