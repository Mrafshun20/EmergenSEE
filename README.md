# MirrorBridge (EmergenSEE)

Rootless USB-OTG ADB screen mirroring and remote control for Android — built for rescuing phones with a broken LCD.
نمایش و کنترل گوشی اندروید از طریق USB-OTG و ADB، بدون روت؛ مناسب گوشی با نمایشگر خراب.

## Features
- Pure-Kotlin ADB over USB Host (CNXN / AUTH RSA-2048 / multiplexed streams), no external binaries
- Low-latency H.264 (`screenrecord` → MediaCodec → SurfaceView) with automatic raw-framebuffer fallback
- Touch, swipe, long-press, keys, text injection through a persistent ordered shell stream
- Broken-LCD rescue pad: wake, swipe, PIN entry, D-pad
- Persian (RTL, default) and English UI

## Build
Open in Android Studio (AGP 9, JDK 17) or run `./gradlew assembleDebug`. Unit tests: `./gradlew testDebugUnitTest`.

## Layout
- `adb/` – USB transport, protocol framing, key management, connection manager
- `mirror/` – capture engine, H.264 decoder, input controller
- `ui/` – ViewModel, Compose screens, theme, bilingual strings
