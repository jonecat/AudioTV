# AudioTV

**AudioTV** is a modern, TV-first music player for **Android TV** and **Google TV** (Android 11 / API 30+) that streams your personal music collection directly from an **SMBv2 / SMBv3** network share (NAS, Linux/Samba, Windows, or macOS) with gapless playback, high-resolution & DSD support, synced lyrics, and a real-time 48-band spectrum analyzer.

> [!WARNING]
> ### Sideloading & No-Warranty Disclaimer
> **AudioTV is distributed for sideloading only** and is not published on the Google Play Store.
>
> This software is provided **"AS IS"**, without warranty of any kind, express or implied, including but not limited to the warranties of merchantability, fitness for a particular purpose, and non-infringement. By downloading, building, sideloading, or running this application on your television or streaming device, **you accept full responsibility for any and all risks**. If you brick, destabilize, or otherwise damage your TV or device while enabling developer options, using ADB, or installing/using this app, **it is solely on you and not the author or contributors**.

---

## Screenshots

### Home & Library Discovery
Browse randomized album and artist picks, local playlists, and recently played tracks with sharp square album artwork, automatic 2×2 artist/playlist mosaics, and a live mini-player bar on a neutral dark charcoal theme accented dynamically by the active album.

![AudioTV Home Screen](docs/screenshots/home.png)

### Artists Grid & Smart Sorting
Browse all indexed artists with automatic 2×2 multi-album artwork mosaics and smart `"The "`-ignoring alphabetical sorting.

![AudioTV Artists Grid](docs/screenshots/artists.png)

### Album Detail & Queue Management
Dynamic ambient backdrop colors extracted from album artwork, full tracklists with understated `LRC` and file-type badges, one-click **Play Album** / **Add To Queue**, and per-track **Add to Queue** and **Add to Playlist** actions.

![AudioTV Album Detail](docs/screenshots/album_detail.png)

### Songs Library & Instant Filter
Browse all indexed tracks with `LRC` and format badges (`FLAC`, `MP3`, `M4A`, `DSD`, etc.), instant filtering, and quick **Add to Queue** / **Add to Playlist** buttons.

![AudioTV Songs Library](docs/screenshots/songs.png)

### Now Playing & Auto-Scrolling Up Next Queue
Full-screen playback view with album artwork, live audio quality & `LRC` badges, an auto-scrolling **Up Next** queue with an animated 3-bar equalizer indicator on the active track, and D-pad-friendly transport controls.

![AudioTV Now Playing](docs/screenshots/now_playing.png)

### Synced `.lrc` Lyrics
Full-screen synchronized lyrics automatically paired from sibling `.lrc` files on your SMB share, keeping the active line vertically centered as the track plays.

![AudioTV Synced Lyrics](docs/screenshots/lyrics.png)

### Real-Time 48-Band FFT Spectrum Analyzer
Hardware-latency-synchronized 48-band logarithmic RMS spectrum analyzer (`20 Hz` – `20 kHz`) colored from the current album's palette with smooth analog ballistics and responsive peak-hold caps.

![AudioTV 48-Band Spectrum Analyzer](docs/screenshots/spectrum.png)

---

## Key Features

### Network & SMBv2/v3 Streaming
- **Automatic LAN & mDNS Discovery:** Finds SMB servers on your local network automatically via mDNS (`_smb._tcp.`) and parallel subnet scanning, plus direct RFC 6762 `.local` hostname resolution.
- **Built-in Share Browser:** List available shares on your SMB server directly from the TV UI.
- **Resilient Direct Streaming:** Custom Media3 `DataSource` with 256 KB read-ahead buffering, byte-range seeking, and automatic mid-stream reconnect/retry.
- **Encrypted Credentials:** Optional credential storage encrypted with **Android Keystore (AES-256-GCM)**, or ephemeral in-memory session-only authentication.

### Audiophile Format Support & Playback
- **Supported Formats:** `FLAC`, `MP3`, `M4A / AAC / ALAC`, `WAV`, `OPUS`, `OGG`, `APE`, `WV`, and **DSD (`.dsf` and `.dff`)**.
- **Native Real-Time DSD Playback:** Pure-Kotlin Media3 extractor with a high-speed 2-stage polyphase Blackman-Harris FIR decimator supporting uncompressed **DSD64 (2.8 MHz)**, **DSD128 (5.6 MHz)**, and **DSD256 (11.2 MHz)** with >90 dB ultrasonic noise rejection and full seeking support.
- **Gapless Playback:** Powered by AndroidX Media3 / ExoPlayer with tuned network buffering.
- **Live Audio Quality Badges:** Displays codec, bit depth, sample rate, and bitrate (or `DSD64 / DSD128 / DSD256`) on Now Playing and the Mini Player.

### Library, Playlists, Lyrics & Visualizations
- **Fast Local Indexing:** Incremental SMB scanner with header-only metadata parsing, album-deduplicated artwork disk caching, and a local Room SQLite database.
- **Smart Sorting:** Ignores leading `"The "` when sorting Artists and Albums (e.g., *The Beatles* sorts under **B**), and sorts Artist discographies chronologically from oldest to newest.
- **Local Playlists & History:** Create, rename, delete, and manage playlists locally on the TV, plus a persistent 100-track **Recently Played** history.
- **Synced `.lrc` Lyrics:** Automatically pairs sibling `.lrc` files from your SMB share and keeps the active lyric line vertically centered on screen as the song plays.
- **48-Band Spectrum Analyzer:** Real-time 2048-point Hann-windowed FFT (`20 Hz – 20 kHz`, sample-rate-adaptive hop for 44.1 kHz through 192 kHz audio) synchronized to ExoPlayer's playback clock.
- **TV-First Design:** Built with Jetpack Compose for TV (`tv-material`), WCAG 2.1 AA/AAA dark theme contrast, GPU-animated collapsible side rail, click-to-edit TV text inputs, and optional **Keep Screen On** mode.

---

## Requirements

- **Device:** Android TV or Google TV running **Android 11 (API 30) or newer**
- **Network:** Local SMBv2 or SMBv3 file share (guest or username/password)
- **Build Toolchain:** JDK 21 and Android SDK (API 36)

---

## Building & Sideloading

### 1. Build the APK
```bash
./gradlew assembleDebug
```
The compiled APK will be generated at:
```text
app/build/outputs/apk/debug/app-debug.apk
```

### 2. Enable ADB Debugging on Your TV
On your Android TV / Google TV:
1. Go to **Settings → System → About** and click **Android TV OS build** 7 times to unlock Developer Options.
2. Go to **Settings → System → Developer options** and enable **USB debugging** (or **Wireless debugging**).

### 3. Sideload via ADB
```bash
adb connect <TV_IP_ADDRESS>:<PORT>
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Running Unit Tests

```bash
./gradlew testDebugUnitTest
```

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, `androidx.tv:tv-material`, Material 3
- **Playback & DSP:** AndroidX Media3 (`ExoPlayer`, `MediaSessionService`, custom `BaseAudioProcessor` FFT, custom `DsdExtractor`)
- **Networking:** `smbj` (SMBv2/v3), `dcerpc` (SMB share enumeration), RFC 6762 mDNS
- **Storage & Caching:** Room (SQLite), DataStore Preferences, Android Keystore (AES-256-GCM), Coil, AndroidX Palette
- **Background Sync:** WorkManager
