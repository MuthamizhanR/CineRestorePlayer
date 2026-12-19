# CineRestore Player

**CineRestore Player** (`com.cinerestore.player`) is a native Android (Kotlin + Jetpack Compose + AndroidX Media3/ExoPlayer) VLC-class video player with a real-time, zero-distortion **"DLSS-V" OpenGL ES 3.0 Video Restoration & Super-Resolution Engine** and a real-time **Room/Ambient Audio Sanitization & Virtual Dolby Atmos Spatializer DSP**, purpose-built to restore degraded screen-capture and low-resolution legacy video recordings into crisp, cinema-grade playback on Android phones.

## Key Capabilities

### 1. Real-Time "DLSS-V" GPU Video Restoration (`com.cinerestore.player.video`)
Runs zero-copy inside Media3's `GlEffect` pipeline (`DlssVGlEffect.kt` + `DlssVShaders.kt`):
- **Pass 1 — Bilateral Denoise, MPEG Deblock & Motion-Gated Temporal Stabilizer:** Removes sensor grain, MPEG macroblocks, and screen flicker using a ping-pong previous-frame FBO with tight motion gating (zero ghosting).
- **Pass 2 — Optical Screen-Capture Recovery:** Dehaze, cinema black-level expansion, local adaptive micro-contrast, skin-tone-safe color vibrance recovery, and optional lens vignette compensation (strictly zero geometric distortion).
- **Pass 3 — Neural-Inspired Edge-Directed Super-Resolution & RCAS:** Directional edge reconstruction + AMD FSR-style Robust Contrast-Adaptive Sharpening with strict local min/max anti-ringing clamping + **Live Split-Screen A/B Wipe**.
- **Adaptive FPS Quality Governor (`QualityGovernor.kt`):** Monitors live GPU pass time with EMA smoothing and hysteresis across `ULTRA → BALANCED → PERFORMANCE → ECO` so mid-range and flagship Android phones stay locked at smooth 30–60 FPS.

### 2. Real-Time Ambient Audio Sanitization & Virtual Dolby DSP (`com.cinerestore.player.audio`)
Runs zero-GC in pure Kotlin Float32 inside Media3's `BaseAudioProcessor` (`CineAudioProcessor.kt` + `CineAudioDspEngine.kt`):
- **Sub-Rumble & Hum Removal:** 65 Hz 2nd-order Butterworth High-Pass + 50 Hz / 60 Hz narrow notch filters.
- **Envelope Dereverberation:** Suppresses hollow hall/room echo tails while keeping direct transients crisp.
- **Music-Preserving STFT Wiener Noise Sanitizer:** 512-pt Radix-2 FFT with Periodic Hann 50% COLA overlap-add and Minimum-Statistics noise-floor tracking; strips steady crowd murmur, hiss, and mic static while preserving harmonic music and SFX.
- **Dialogue Clarity + SBR Audio Upscaler + 5-Band EQ:** 2.8 kHz vocal presence EQ, 5-band graphic equalizer, and high-frequency harmonic exciter to restore airy highs lost in low-bitrate recordings.
- **Virtual Dolby Atmos Spatializer + True-Peak Limiter:** Mid/Side stereo widening, binaural Haas crossfeed, psychoacoustic virtual sub-bass, Android 12+ `Spatializer` detection, and a `-0.3 dBFS` soft-knee True-Peak Limiter guaranteeing zero clipping or distortion.

### 3. VLC-Class Player & Presets (`com.cinerestore.player.ui`)
- Local MediaStore library (folder filter, search, resolution badges, resume progress), SAF file picker, and Network Stream URL playback (HTTP/HLS/DASH/RTSP).
- Full gesture controls (brightness, volume, seek, double-tap ±10s, draggable A/B wipe divider), Speed (0.25x–4.0x), Aspect Ratio modes, A-B Loop, Sleep Timer, Screen Lock, Orientation Lock, Picture-in-Picture (PiP), embedded & external `.srt`/`.vtt` subtitles, and live FPS/GPU/NR telemetry HUD.
- One-tap Presets: *Screen-Rip Rescue*, *Cinema 4K Upscale*, *Anime / 2D Crisp*, *Night Dialogue*, and *Purist Bypass*.

## Building & Testing (Native Android ARM64)

```bash
GRADLE_USER_HOME=/data/user/0/com.agy/files/.gradle_custom \
JAVA_HOME=/data/user/0/com.agy/files/usr/lib/jvm/java-17-openjdk \
ANDROID_HOME=/data/user/0/com.agy/files/android-sdk \
GRADLE_OPTS="-Djava.io.tmpdir=/data/user/0/com.agy/files/tmp -Dorg.gradle.native=false" \
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```
