# Media Organizer

An Android app that watches one folder and moves every new image or video into its own numbered
folder inside another folder:

```
QPK/
├── 1/photo.jpg
├── 2/video.mp4
└── 3/screenshot.png
```

Kotlin, Jetpack Compose (Material 3), MVVM, Room, DataStore, Storage Access Framework,
a foreground service and WorkManager. Android 10 (API 29) and newer, including Android 17.

---

## 1. Android limitations and how the app handles them

| Limitation | What the app does |
|---|---|
| **The folder picker can't select `Download` itself** on Android 11+ (also not the storage root). | Any other folder (including sub-folders of Download, e.g. `Download/Telegram`) is picked with SAF and needs no special permission. For the Download root there is a **Use Download** option, which needs **All files access** (`MANAGE_EXTERNAL_STORAGE`). That access is only requested for this option, because moving other apps' downloads out of Download is impossible without it. |
| **No guaranteed "forever" background execution.** Android and many manufacturers (Xiaomi, Samsung, Huawei, Oppo…) kill background apps. | Real-time monitoring runs in a foreground service with a permanent notification (type `specialUse`, which isn't limited to 6 h/day like `dataSync` on Android 15+). A WorkManager job runs about every 15 minutes as a safety net and catches up on anything missed. A boot receiver restores monitoring after restarts and app updates. Turning off battery optimization (Settings → Background reliability) makes this much more dependable. |
| **Android 12+ forbids starting a foreground service from the background.** | The service is only started from the app, from the boot receiver (allowed), or attempted from the worker (failure is expected and harmless; the worker organizes files itself). |
| **Android 13+ needs notification permission.** | Requested when you tap Start. Monitoring works without it, but the notification is hidden. |
| **A file can be visible before it's fully written.** | A file is only processed after it was seen twice with the same size and date at least 5 s apart. Hidden and temporary names (`.pending-…`, `.crdownload`, `.part`, browser temp files) are ignored. |

## 2. How monitoring works

1. **MediaStore observer** — fires whenever an image or video is added or changed on shared storage.
2. **Folder observer** — an open SAF children cursor (the storage provider then reports every change
   in that folder), or a `FileObserver` for the Download root.
3. Events are coalesced (800 ms) into one scan of the top level of the source folder.
4. Follow-up checks are scheduled only while files are still downloading or a retry is pending,
   plus a cheap 2-minute safety check. There is no busy loop, and nothing wakes the phone from sleep.
5. WorkManager reconciliation every ~15 minutes, even if the service was killed.

Sub-folders of the source are never scanned, so a destination inside the source (e.g. `Download/QPK`) is safe.

## 3. File-safety pipeline

For each file, strictly one at a time (a single Mutex guards all callers):

1. Stable size and date confirmed, then re-checked right before work starts.
2. Folder `N` is created, where `N` is the next number. If a folder or file named `N` already exists,
   `N+1` is tried, and so on. Nothing is ever overwritten.
3. A journal row (`IN_PROGRESS`) is written to Room.
4. **Move**: an atomic rename when source and destination are on the same storage provider;
   otherwise copy, `fsync`, then delete.
5. Verified: bytes copied = original size = destination size, and the original didn't change during the copy.
6. Only then is the original deleted (Move mode). On any failure the new folder is removed, the original
   is left untouched, the error is logged, and the file is retried after 30 s, 2 min and 10 min.
7. Numbering and statistics are updated in the same database transaction that marks the row successful.

**Crash recovery:** on the next run, any `IN_PROGRESS` row is completed if the copy is complete,
otherwise rolled back while keeping the original.

The original file name and extension are preserved exactly. Files are created as
`application/octet-stream` so the storage provider doesn't rename them.

## 4. Architecture

```
app/src/main/java/com/mediaorganizer/app/
├── MediaOrganizerApp.kt            Application: container + notification channels
├── di/AppContainer.kt              Manual dependency injection
├── data/
│   ├── database/                   Room: activity log/journal, known files, numbering state
│   ├── preferences/                DataStore settings
│   ├── repository/                 Read-side flows for the UI
│   └── storage/                    SAF source, Download source, SAF destination
├── domain/
│   ├── models/                     Enums, settings, media type rules
│   └── usecases/OrganizeFilesUseCase.kt   The organizing engine
├── service/                        Foreground service + start/stop controller
├── worker/ReconcileWorker.kt       Periodic catch-up
├── receiver/BootReceiver.kt        Restore after reboot/update
├── ui/                             Compose screens: dashboard, activity, settings
└── utils/
```

## 5. Building the APK

### Option A — Android Studio (recommended)

1. Install Android Studio (Ladybug or newer) with JDK 17 (bundled).
2. **File → Open** and select the `MediaOrganizer` folder. Let Gradle sync (it downloads Gradle 8.11.1
   and the dependencies). If Studio asks to create the Gradle wrapper, accept.
3. **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
4. The APK is in `app/build/outputs/apk/debug/app-debug.apk`.

Release APK: **Build → Generate Signed App Bundle / APK → APK**, or from a terminal:
`./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`.

### Option B — No computer: GitHub Actions

1. Create a GitHub repository and upload this whole folder (including `.github/`).
2. Open the **Actions** tab → **Build APK** → **Run workflow**.
3. When it finishes, download **media-organizer-apk** from the run page. It contains the debug and release APKs.

### Release signing

Without your own key, the release APK is signed with the debug key, so it still installs.
To sign with your own key, create `keystore.properties` in the project root:

```
storeFile=my-release-key.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Create the key with:
`keytool -genkey -v -keystore my-release-key.jks -keyalg RSA -keysize 2048 -validity 10000 -alias media`

Keep the same key for future versions. Android only installs updates signed with the same key.

## 6. First run

1. Install the APK (allow "Install unknown apps" for your file manager or browser when asked).
2. **Watch this folder**: tap **Choose**, or **Use Download** and allow All files access.
3. **Organize into**: tap **Choose**. In the picker, create a folder such as `QPK` and select it.
4. Tap **Start** and allow notifications.
5. Settings → **Battery optimization** → allow unrestricted.
   On Xiaomi/Redmi also enable **Autostart** for the app. On Samsung, set the app's battery usage to **Unrestricted**.

## 7. Settings

- **Automatic monitoring**: resume after reboots, updates, or if Android stops the service.
- **Files to organize**: images, videos, or both.
- **Include files already in the folder**: when off, a snapshot taken at Start excludes existing files.
- **Action**: Move (default) or Copy. In Copy mode each file is copied once.
- **Starting folder number** / **Reset numbering**: taken numbers are always skipped.
- **Notifications**, **Theme**, **Clear activity history** (statistics and numbering are kept).

Supported: JPG, JPEG, PNG, WEBP, GIF, BMP, HEIC, MP4, MKV, MOV, AVI, WEBM, 3GP.
