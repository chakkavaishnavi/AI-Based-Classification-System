# Change: deletion now follows the real phone gallery

File changed: app/src/main/java/com/mini/gallerycleaner/CategoryActivity.kt

1. A photo is removed from the app's list ONLY when MediaStore (the phone's real gallery database)
   confirms that it no longer exists. If MediaStore cannot be queried, nothing is counted as deleted
   (before, a failed check could be counted as success).
2. The check now includes the trash (MATCH_INCLUDE). If a photo was only moved to the trash, the app
   sends a second system delete request to remove it permanently.
3. The unfinished deletion (queue, counts) survives screen recreation while the Android confirmation
   dialog is open.
4. After a successful deletion the app notifies MediaStore so that gallery apps refresh.
5. Result messages say whether photos were deleted from the phone; progress is logged under the
   Logcat tag "PixSweepDelete".

Android 11+ always shows its own confirmation dialog for photos the app did not create. This cannot be skipped.

## Direct deletion (All files access)
On Android 11+ the app now offers "All files access". When it is granted, photo files are deleted
directly from the phone, MediaStore rows are removed, MediaScanner refreshes the gallery and the
result is verified. Without it, the Android confirmation dialog path is used as before.
After deleting, a "Deletion report" dialog shows what Android reported.
