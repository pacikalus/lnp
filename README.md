# Local Network Play (LNP)

A simple, remote-friendly **media player for Android TV boxes and Fire TV**. Point it at a
folder — on local/USB storage or an **SMB network share** — and it recursively finds every
audio and video file, plays them back-to-back with auto-advance, and handles the awkward
formats that most TV-box players choke on.

Built for the living room: big focusable rows, D-pad navigation, and no accounts or cloud.

![LNP](app/src/main/res/drawable-nodpi/app_banner.png)

---

## What it does

- **Browse and play folders.** Pick a folder and LNP walks it recursively, turning every
  audio/video file inside into one playlist that auto-advances.
- **Local + USB + network.** Add a local/USB folder (via the Android folder picker) or an
  **SMB share** on your LAN.
- **Finds shares for you.** The "Add Network Share" flow **scans your network** for SMB
  hosts and lists each host's shares — no need to remember IPs or paths. Manual IP / share
  entry and **username/password login** are there too when needed.
- **Folder browser.** Drill into folders, go **Up** a level, or hit **▶ Play This Folder**
  to play everything under it. View as a **list or icon grid**.
- **Plays almost anything.** Mainstream formats play on the device's hardware decoders
  (ExoPlayer). Anything it can't handle — **AC3 / DTS audio, DivX/Xvid in .avi**, etc. —
  is played by a **built-in VLC engine** (libVLC), so you don't need any other app.
- **Multiple audio tracks.** Switch between languages (e.g. Rus / Eng dubs) right from the
  player — the **🔊 Audio** button, or the remote's **MENU** button while in the VLC view.
- **Smooth network streaming.** A read-ahead buffer and tuned loading keep high-bitrate
  files playing over Wi-Fi/SMB.

---

## Install

1. Go to the [**Releases**](../../releases) page and download the latest `LNP-*.apk`.
2. Put it on your TV box/stick and install it. Easiest ways:
   - **Downloader app** (Fire TV / Android TV): enter the APK's direct download URL.
   - **adb:** `adb connect <box-ip>:5555` then `adb install LNP-0.23.apk`
   - Or copy the APK to a USB stick and open it with a file manager.
3. You may need to allow **"Install unknown apps"** for your file manager/Downloader.

> Requirements: Android 6.0+ (API 23). The APK includes native libraries for
> **armeabi-v7a** (32-bit) and **arm64-v8a** (64-bit) devices.

---

## Using it

1. **Add a source** on the home screen:
   - **+ Add Network Share** — scans the LAN, pick a host → pick a share → (optionally drill
     into a subfolder) → **Use This Folder**. Enter a login if the host asks for one.
   - **+ Add Local / USB Folder** — pick a folder with the system picker.
2. **Open the favorite** to browse it. Navigate with the D-pad; **Up** goes to the parent
   folder; **List / Icons** switches the view.
3. **Play:** press **▶ Play** on a folder (plays everything inside), **▶ Play This Folder**
   for the current level, or select a file.
4. **In the player:**
   - **OK** = play/pause, **◀ / ▶** = seek, **next / previous** moves through the playlist.
   - **🔊 Audio** (in the control bar) = switch audio track / language.
   - For files playing in the VLC engine: **MENU** opens the audio-track list.

---

## How it works (for the curious)

LNP uses **two playback engines** and picks the right one automatically:

| Engine | Used for |
| --- | --- |
| **ExoPlayer** (AndroidX Media3) | Mainstream formats on the device's **hardware** decoders — efficient, low power. |
| **libVLC** (embedded) | Anything ExoPlayer can't decode — AC3/DTS/E-AC3 audio, DivX/Xvid `.avi`, etc. |

SMB access uses **smbj** (with DCE/RPC share enumeration), plus a custom seeking data
source with a 1 MB read-ahead buffer so ExoPlayer streams smoothly over the network.
Favorites and credentials are stored only in the app's private storage on the device.

### Build from source

Standard Gradle Android project (Java, no Android Studio required):

```bash
./gradlew assembleDebug      # debug APK -> app/build/outputs/apk/debug/
./gradlew assembleRelease    # release APK (needs app/keystore.properties, see below)
```

- Toolchain: AGP 8.6, Gradle 8.7, `compileSdk 35`, `minSdk 23`, Java 17.
- Key dependencies: `androidx.media3` (ExoPlayer), `com.hierynomus:smbj`,
  `com.rapid7.client:dcerpc`, `org.videolan.android:libvlc-all`.
- Release signing reads from `app/keystore.properties` (gitignored); without it, the
  release build falls back to the debug key.

---

## Notes

- It's a **LAN tool** — no internet features, telemetry, or accounts.
- The APK is large (~100 MB) because it bundles the full VLC engine so it can play
  everything on-device.

*Not affiliated with VideoLAN / VLC or Google. Uses their open-source libraries.*
