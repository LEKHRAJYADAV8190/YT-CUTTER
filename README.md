<div align="center">

# ✂️ Krishna YT Cutter

**Download, trim, and combine YouTube clips — in high quality, on your own device.**

[![Version](https://img.shields.io/badge/version-4.4-blue?style=for-the-badge)](https://github.com/LEKHRAJYADAV8190/YT-CUTTER)
[![Platform](https://img.shields.io/badge/platform-Windows%20%7C%20Android-2ea44f?style=for-the-badge)](https://github.com/LEKHRAJYADAV8190/YT-CUTTER)
[![Python](https://img.shields.io/badge/Python-3.10%2B-3776AB?style=for-the-badge&logo=python&logoColor=white)](https://www.python.org/)
[![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![FastAPI](https://img.shields.io/badge/FastAPI-Backend-009688?style=for-the-badge&logo=fastapi&logoColor=white)](https://fastapi.tiangolo.com/)
[![License](https://img.shields.io/badge/license-MIT-yellow?style=for-the-badge)](LICENSE)

*A cross-platform YouTube clip toolkit powered by **yt-dlp**, **FFmpeg**, and a modern WebView UI.*

[Features](#-key-features) •
[Screenshots](#-screenshots) •
[Installation](#-installation-windows) •
[Usage](#-usage) •
[Roadmap](#-future-roadmap) •
[Contributing](#-contributing)

</div>

---

<p align="center">
  <img src="assets/banner.png" alt="Krishna YT Cutter Banner" width="100%">
</p>

<p align="center">
  <img src="assets/demo.gif" alt="Krishna YT Cutter Demo" width="90%">
</p>

---

## 📖 About

**Krishna YT Cutter** is a practical media utility for creators, students, and editors who need **only a specific part of a YouTube video** — not the full file.

Paste a link, preview the video, mark one or more time ranges, pick your quality (360p–1080p), and export a clean MP4 clip. Need highlights from multiple moments? Combine up to **8 segments** into a single video with optional transitions or a **lossless Direct Join** for maximum quality.

The project ships in two modes:

| Mode | Best for |
|------|----------|
| 🖥️ **Desktop / Web** | Run the FastAPI server on Windows and use the browser UI from PC or phone |
| 📱 **Android App** | Standalone APK with native download, FFmpeg processing, and offline-friendly workflow |

---

## ✨ Key Features

| Feature | Description |
|---------|-------------|
| 🔗 **YouTube Link Parsing** | Supports standard, Shorts, and embed URLs for public videos |
| ✂️ **Precision Trimming** | Set start/end times with sliders, digit-shift input, or quick presets |
| 🎬 **Multi-Clip Combine** | Merge up to 8 segments into one export |
| 🎞️ **Transition Effects** | Fade, wipe, slide, dissolve, and more — or Direct Join for zero quality loss |
| 📺 **Quality Control** | Export at 360p, 480p, 720p, or 1080p with smart stream preservation |
| ⚡ **Native Android Pipeline** | Kotlin + WebView bridge with on-device yt-dlp and FFmpeg |
| 🌐 **Browser UI** | Shared responsive frontend for desktop server and Android WebView |
| 📥 **Downloads Folder Export** | Android saves directly to the device Downloads directory |
| 🔒 **Local Processing** | Clips are processed on your machine — no third-party upload |

<br>

| | Desktop Server | Android App |
|---|:---:|:---:|
| Paste & preview YouTube URL | ✅ | ✅ |
| Multi-segment clip editor | ✅ | ✅ |
| Quality selection (360p–1080p) | ✅ | ✅ |
| Combine clips with transitions | ✅ | ✅ |
| Standalone (no PC required) | ❌ | ✅ |
| Access from phone browser (LAN) | ✅ | — |

---

## 🖼️ Screenshots

<p align="center">
  <img src="assets/screenshot1.png" alt="Home screen — paste URL and load video" width="32%">
  &nbsp;
  <img src="assets/screenshot2.png" alt="Multi-clip editor with time ranges" width="32%">
  &nbsp;
  <img src="assets/screenshot3.png" alt="Quality and export settings" width="32%">
</p>

<p align="center">
  <sub><b>Left:</b> Load a video &nbsp;•&nbsp; <b>Center:</b> Trim multiple clips &nbsp;•&nbsp; <b>Right:</b> Choose quality & export</sub>
</p>

> 💡 Replace the placeholder images in `assets/` with real screenshots of your app for the best GitHub presentation.

---

## 🛠️ Tech Stack

<p align="center">

![Python](https://img.shields.io/badge/Python-3776AB?style=flat-square&logo=python&logoColor=white)
![FastAPI](https://img.shields.io/badge/FastAPI-009688?style=flat-square&logo=fastapi&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-3DDC84?style=flat-square&logo=android&logoColor=white)
![JavaScript](https://img.shields.io/badge/JavaScript-F7DF1E?style=flat-square&logo=javascript&logoColor=black)
![HTML5](https://img.shields.io/badge/HTML5-E34F26?style=flat-square&logo=html5&logoColor=white)
![CSS3](https://img.shields.io/badge/CSS3-1572B6?style=flat-square&logo=css3&logoColor=white)
![FFmpeg](https://img.shields.io/badge/FFmpeg-007808?style=flat-square&logo=ffmpeg&logoColor=white)
![yt--dlp](https://img.shields.io/badge/yt--dlp-FF0000?style=flat-square&logo=youtube&logoColor=white)

</p>

| Layer | Technology | Role |
|-------|------------|------|
| **Frontend** | HTML, CSS, JavaScript | Clip editor UI, quality picker, progress feedback |
| **Backend API** | FastAPI + Uvicorn | Video info, download orchestration, static file serving |
| **Android Shell** | Kotlin, WebView, JS Bridge | Native download, FFmpeg, MediaStore integration |
| **Downloader** | yt-dlp | YouTube stream extraction and section-based downloads |
| **Media Engine** | FFmpeg / libffmpeg.so | Trim, remux, encode, concat, and transition rendering |
| **Build** | Gradle (Android), pip (Python) | APK builds and server dependency management |

---

## 📁 Folder Structure

```text
Krishna-YT-Cutter/
├── 📂 assets/                  # README images (banner, demo, screenshots)
├── 📂 backend/
│   ├── main.py                 # FastAPI server & REST endpoints
│   └── youtube.py              # yt-dlp download, trim, merge logic
├── 📂 static/                  # Web UI (browser & server mode)
│   ├── index.html
│   ├── app.js
│   ├── style.css
│   └── sw.js
├── 📂 android/
│   ├── app/
│   │   ├── src/main/
│   │   │   ├── assets/www/     # WebView UI bundle
│   │   │   ├── java/.../       # Kotlin source (bridge, downloader, merger)
│   │   │   └── res/            # Android layouts & resources
│   │   └── build.gradle.kts
│   ├── build.gradle.kts
│   └── gradlew.bat
├── requirements.txt            # Python dependencies
├── start.bat                   # One-click Windows server launcher
├── build-apk.bat               # Android debug APK builder
├── .gitignore
└── README.md
```

---

## 💻 Installation (Windows)

### Prerequisites

| Tool | Version | Purpose |
|------|---------|---------|
| [Python](https://www.python.org/downloads/) | 3.10+ | Backend server |
| [Git](https://git-scm.com/) | Latest | Clone the repository |
| [Android Studio](https://developer.android.com/studio) | Latest | *(Optional)* Build the APK |
| [JDK 17](https://adoptium.net/) | 17 | *(Optional)* Android builds |

> **Note on FFmpeg & yt-dlp**
>
> - **yt-dlp** is installed automatically via `pip` when you run `start.bat`.
> - **FFmpeg** is bundled through `imageio-ffmpeg` for the Python backend.
> - On **Android**, FFmpeg ships as `libffmpeg.so` via the youtubedl-android package — no manual install needed.

---

### 1️⃣ Clone the repository

```bash
git clone https://github.com/LEKHRAJYADAV8190/YT-CUTTER.git
cd YT-CUTTER
```

### 2️⃣ Set up the Python backend

```bash
python -m venv venv
venv\Scripts\activate
pip install -r requirements.txt
```

### 3️⃣ *(Optional)* Build the Android APK

```bash
build-apk.bat
```

APK output:

```text
android\app\build\outputs\apk\debug\app-debug.apk
```

---

## 🚀 How to Run

### Option A — Desktop / Web Server (Recommended for PC)

Double-click or run:

```bash
start.bat
```

Then open in your browser:

```text
http://localhost:8000
```

**Access from your phone (same Wi-Fi):**

1. Run `start.bat` on your PC
2. Find your PC's IPv4 address (`ipconfig` in CMD)
3. On your phone browser, open: `http://<YOUR_PC_IP>:8000`

---

### Option B — Android Standalone App

1. Build or install `app-debug.apk`
2. Open **Krishna YT Cutter** on your device
3. Paste a YouTube URL and start clipping — no PC required

---

## 📋 Usage

### Step-by-step workflow

1. **Paste** a public YouTube URL and tap **Load**
2. **Preview** the video title, duration, and embedded player
3. **Add clips** — use *+ Option* for multiple segments (up to 8)
4. **Set time ranges** using sliders, digit-shift input (`1` → `0:01`, `2` → `0:12`), or quick presets
5. **Choose quality** — 360p / 480p / 720p / 1080p
6. **Pick a transition** — *Direct Join* for best quality, or fade/wipe/slide effects
7. **Download** — clip saves to Downloads (Android) or browser download (Web)

### Quality tips

| Setting | When to use |
|---------|-------------|
| **1080p** | Best sharpness when the source supports it |
| **720p** | Balanced speed and clarity (default) |
| **Direct Join** | Combining multiple clips without re-encoding |
| **Transitions** | Visual polish (requires re-encode) |

### API endpoints (Desktop mode)

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/health` | Server health check |
| `POST` | `/api/info` | Fetch video metadata |
| `POST` | `/api/download` | Download & export clip(s) |

---

## 🗺️ Future Roadmap

- [ ] 🎵 **Audio-only export** (MP3 / M4A)
- [ ] 🌍 **Multi-language UI** (English / Hindi toggle)
- [ ] 📋 **Playlist batch processing**
- [ ] ☁️ **Cloud worker mode** for faster server-side exports
- [ ] 🍎 **macOS & Linux** install scripts
- [ ] 📦 **Google Play release** with signed APK
- [ ] 🎨 **Custom watermark** on exported clips
- [ ] 📊 **Download history & favorites**
- [ ] 🔐 **Optional login** for saved projects

---

## 💡 Why This Project Was Built

Most YouTube downloaders grab **entire videos** — wasting time, storage, and bandwidth when you only need a 30-second highlight.

**Krishna YT Cutter** was built to solve a real, everyday problem:

> *"I just want this one moment from a video — in good quality — without screen recording or complicated desktop software."*

This project combines:

- The **reliability of yt-dlp** for stream extraction
- The **power of FFmpeg** for precise cutting and merging
- A **clean, mobile-first UI** that anyone can use

It also serves as a portfolio-grade example of full-stack engineering — Python APIs, native Android integration, media pipelines, and a polished user experience in one repository.

---

## 🤝 Contributing

Contributions are welcome! Whether it's a bug fix, UI improvement, or new feature — every PR helps.

### How to contribute

1. **Fork** the repository
2. **Create** a feature branch
   ```bash
   git checkout -b feature/amazing-feature
   ```
3. **Commit** your changes
   ```bash
   git commit -m "Add: amazing feature description"
   ```
4. **Push** to your branch
   ```bash
   git push origin feature/amazing-feature
   ```
5. **Open** a Pull Request

### Guidelines

- Keep PRs focused — one feature or fix per PR
- Follow existing code style (Kotlin for Android, PEP 8 for Python)
- Test on Windows before submitting
- Do **not** commit `venv/`, `build/`, `.apk`, or `.env` files

---

## 📄 License

This project is licensed under the **MIT License** — free to use, modify, and distribute.

See the [LICENSE](LICENSE) file for full details.

---

## 📬 Contact

<p align="center">

[![GitHub](https://img.shields.io/badge/GitHub-LEKHRAJYADAV8190-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/LEKHRAJYADAV8190)
[![LinkedIn](https://img.shields.io/badge/LinkedIn-Connect-0A66C2?style=for-the-badge&logo=linkedin&logoColor=white)](https://www.linkedin.com/in/YOUR-LINKEDIN-USERNAME)
[![Email](https://img.shields.io/badge/Email-Contact-D14836?style=for-the-badge&logo=gmail&logoColor=white)](mailto:YOUR.EMAIL@example.com)

</p>

| | |
|---|---|
| 👤 **Developer** | LEKHRAJYADAV8190 |
| 🐙 **GitHub** | [github.com/LEKHRAJYADAV8190](https://github.com/LEKHRAJYADAV8190) |
| 💼 **LinkedIn** | [linkedin.com/in/YOUR-LINKEDIN-USERNAME](https://www.linkedin.com/in/YOUR-LINKEDIN-USERNAME) |
| 📧 **Email** | YOUR.EMAIL@example.com |

---

<div align="center">

**If this project helped you, consider giving it a ⭐ on GitHub!**

Made with ❤️ by [LEKHRAJYADAV8190](https://github.com/LEKHRAJYADAV8190)

</div>
