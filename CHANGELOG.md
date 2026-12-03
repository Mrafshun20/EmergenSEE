# Changelog

## 1.1.0

### Reliability (technical)
- **No more silent data loss:** ADB stream channels are now unbounded. Previously a slow consumer could drop WRTE chunks, corrupting H.264 NAL units and `screencap` frames.
- **Cable-pull detection:** the USB reader loop no longer spins on a dead endpoint; a lost link is detected, the session is torn down and the UI shows a localized "USB link lost" error.
- **Ordered input:** touch/key/text commands go through a single ordered queue, so DOWN → MOVE → UP can never be re-ordered (previously each event ran in its own coroutine). Stale MOVE events are dropped under load.
- **Safe text injection:** `input text` payloads are single-quoted (previously several shell metacharacters such as `#`, `{`, `~` were unescaped).
- **Surface lifecycle:** the H.264 decoder survives surface destruction/re-creation (tab switch, rotation, background) by rebuilding the codec from the cached SPS/PPS and restarting the stream for a clean keyframe.
- Larger timeouts for full-resolution `screencap` over USB 2.
- Localized, dismissible error banner (permission denied, no ADB interface, key rejected, handshake failed, link lost). The permission-denied banner was previously never shown.

### UI / UX
- Connection progress stepper (USB access → ADB handshake → key trust → live stream) and pulsing status indicator.
- Device telemetry chips (Android version, resolution, battery with low-battery warning).
- Mirror screen: fullscreen mode (Back exits), first-frame loading state, FPS color coding, session timer, long-press support, haptic feedback on keys, localized key labels, Enter/Delete keys and IME "send" in the text bar, IME "done" in the rescue PIN field.
- Console: copy-all-logs, severity accent bars, monospaced messages, event counter.
- Settings: wrapping chip rows, engine hint, About card with version.
- Navigation: live badge on the Mirror tab, divider, branded colors, faster transitions.
- Typography: Vazirmatn / JetBrains Mono now render proper weight hierarchy (synthetic bold) instead of all-regular.
- Dark window background removes the white flash at launch; app logo in the header.

### Tests
- Added JVM unit tests for ADB framing/checksum/magic validation and shell-safe text encoding.
