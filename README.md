# PixSweep - AI Gallery Cleaner (Android Studio source)

Package: com.mini.gallerycleaner  |  Language: Kotlin  |  UI: classic Views (XML)

## 1. Install (5 steps)
1. Close Android Studio's open project (or keep it open - it will reload).
2. Unzip this file into your project's ROOT folder (the folder that contains `app/`).
   Choose "Replace" when asked. This overwrites MainActivity.kt, PermissionHelper.kt,
   activity_main.xml, AndroidManifest.xml, colors.xml, strings.xml, themes.xml.
3. Open `app/build.gradle.kts`:
   - `minSdk` is now 26: the app runs on Android 8.0 and above
   - replace the WHOLE `dependencies { ... }` block with the one in DEPENDENCIES.txt
4. Click "Sync Now".
5. Run on a phone/emulator (Android 8.0+). Emulator: drag some photos onto it first.

## 2. How the requirements are met
- Accesses the gallery: MediaStore query (READ_MEDIA_IMAGES / READ_EXTERNAL_STORAGE).
- Categorises into: Duplicates, Blurry, Screenshots, Low quality (each photo in exactly one).
- Notification: after every scan and once a day in the background (WorkManager).
- Deletion: you open a category, select photos, tap Delete, confirm in the app, then confirm
  again in Android's own system dialog. Nothing is ever deleted automatically.
  Android 11+: MediaStore.createDeleteRequest (batches of 100).
  Android 10: Android asks you to allow each photo.
  Android 8-9: storage permission, then direct delete.
  After every delete the app asks MediaStore which photos are really gone.

## 3. Security techniques used
- No INTERNET permission: photos cannot leave the device.
- Scan results encrypted with AES-256-GCM, key held in Android Keystore.
- App lock using the phone's PIN / pattern / fingerprint (re-asked after 30 s in background).
- FLAG_SECURE: blocks screenshots and hides photos in the recent-apps view.
- allowBackup=false, no cleartext traffic, all extra activities not exported.
- Deletion only through the system confirmation dialog.
- Settings -> "Erase saved scan data".

## 4. How detection works (all on-device, no model file needed)
- Screenshots: folder / file-name metadata.
- Duplicates: perceptual difference hashes (horizontal + vertical, 128 bits) + aspect ratio;
  similar photos are grouped and the sharpest one is kept.
- Blur: variance of the Laplacian on a 256 px grayscale copy (tune in Settings).
- Low quality: too dark / too bright / almost no contrast / under 0.3 MP.

## 5. Tuning and notes
- Too many (or too few) blurry photos? Move the "Blur threshold" slider in Settings and rescan.
- On Android 14+ choose "Allow all" for photos, otherwise only the photos you pick are scanned.
- "Secure screen" blocks screenshots - turn it off in Settings when you need report screenshots.
- To use MobileNet/TFLite embeddings later, replace the hash comparison in ScanEngine.kt.
