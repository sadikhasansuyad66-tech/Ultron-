# Maya AI — Feature Parity Build Plan

This plan tracks the requested Maya-like personal assistant experience. The goal is functional parity in user-visible workflows where Android and provider APIs permit it; this is not a claim of access to or copying of Maya's proprietary source code.

## Delivery rules
- A feature is **DONE** only after implementation, device testing, and a documented result.
- **IN PROGRESS** means code exists but testing or integration is incomplete.
- **BLOCKED** means a provider account, secure backend, Android permission/role, hardware support, or external approval is required.
- Never show a planned feature as working. Show its actual state in the app.
- Ask before sending messages, placing calls, publishing content, deleting data, or performing sensitive device actions.
- Keep API secrets on a secure backend, never in the APK or web assets.

## Full feature scope and acceptance checks

### A. Voice and conversation
- [ ] Natural low-latency voice conversation in Bangla, English, and Hindi. Acceptance: several back-and-forth turns without manually restarting each turn; latency and network state shown.
- [ ] Barge-in. Acceptance: user speech stops Maya's TTS promptly and the user's final utterance is processed once.
- [ ] Partial transcript. Acceptance: interim text is display-only; only final recognized speech can trigger a command.
- [ ] Wake phrase “Hey Maya AI” and sleep phrase “Bye Maya AI”. Acceptance: explicit opt-in, visible foreground notification/mic indicator, battery controls, and reboot behavior tested.
- [ ] GF, Professional, and Venom personalities. Acceptance: one voice command changes both response style and supported TTS voice; no deceptive impersonation.
- [ ] Voice Guardian. Acceptance: enrollment, anti-spoof/liveness evaluation, confidence threshold, PIN/biometric fallback, and negative tests with other speakers. Speech-to-text alone is never identity proof.

### B. Calls, messaging, and phone control
- [ ] Caller announcement and answer/reject voice actions. Acceptance: supported default dialer/call-screening role, permission flow, and explicit confirmation where required.
- [ ] WhatsApp and WhatsApp Business message workflows. Acceptance: use supported Android intents/share targets or official APIs; read/send only with user consent. No scraping or private APIs.
- [ ] Voice/video call handoff to supported WhatsApp app intents where available; do not claim full in-app call control.
- [ ] App launch and supported device controls (torch, volume, brightness, DND, hotspot, lock). Acceptance: each action checks Android version, permission, and capability; unavailable actions explain why.
- [ ] Accessibility automation for tap/type/swipe. Acceptance: separate opt-in Accessibility Service, visible status, user-defined allowlist, confirmation for consequential actions, and stop switch.
- [ ] Notification reading and approved auto-replies. Acceptance: Notification Listener opt-in, per-app allowlist, preview and duplicate-send protection.

### C. Vision and live context
- [ ] Camera image understanding. Acceptance: user-triggered capture/pick, clear permission and preview, backend analysis, and no background capture.
- [ ] Screen understanding and screen sharing. Acceptance: MediaProjection consent each session, persistent indicator, stop control, and tested OCR/vision Q&A.
- [ ] BGMI/Free Fire commentary. Acceptance: opt-in screen capture, performance/network warning, and game-policy compliance.

### D. Work and creation
- [ ] Project/code builder. Acceptance: creates project files in a sandbox, runs tests, reports exact errors, applies fixes, and exports a verifiable artifact.
- [ ] Deep research. Acceptance: cited sources, dates, uncertainty notes, and no fabricated references.
- [ ] Image generation and optional social publishing. Acceptance: generated image preview; publishing only through supported official integrations and explicit final approval.
- [ ] Word, Excel, PowerPoint, and PDF creation; email drafting/sending. Acceptance: valid downloadable files; email sending only through a connected provider with confirmation.
- [ ] Interactive whiteboard. Acceptance: touch drawing, erase/clear, save/export, and spoken explanation.

### E. Personalization and connected systems
- [ ] User-controlled long-term memory with view, export, and delete controls.
- [ ] Background task queue with progress, notification, cancellation, and retry.
- [ ] User-created routines/macros with review, permissions, and confirmation for risky steps.
- [ ] PC-to-phone pairing using authenticated encrypted transport and revocable sessions.
- [ ] Maya AI Home dashboard for compatible devices through supported local/cloud smart-home integrations.

### F. Markets and reliability
- [ ] Live market/watchlist data with source and timestamp; never fabricate prices.
- [ ] Local calculations with unit/time-zone correctness.
- [ ] Weak-network fallback, retry/backoff, offline basic commands, and duplicate-send prevention.
- [ ] Adaptive shortcuts/cache that never bypass permission or consent.

## Implementation phases
1. **Voice foundation:** language selection, partial/final transcript separation, TTS interruption, continuous-turn state machine, and robust error handling.
2. **Secure AI service:** authenticated backend, provider abstraction for streaming speech/LLM/TTS, rate limits, privacy controls, and secrets management.
3. **Wake word and Guardian:** foreground service, opt-in wake engine, speaker verification with anti-spoofing and fallback.
4. **Android integrations:** contacts/calls, notification listener, approved messaging handoff, accessibility service, and supported device controls.
5. **Vision:** camera and consent-based screen capture with backend vision.
6. **Creation and research:** sandboxed project builder, cited research, file generation, whiteboard, and approved publishing.
7. **Memory, automation, PC and Home:** user-controlled storage, task queue, routines, pairing, and smart-home connectors.
8. **Markets and hardening:** licensed/live data provider, offline mode, performance, privacy/security review, and device test matrix.

## Current verified baseline
- Android WebView shell and feature catalogue exist.
- Native Android speech recognition and Text-to-Speech bridge exist.
- Bengali, English, and Hindi locale selection is present in the current native bridge.
- TTS is stopped when a new listen action starts.
- Partial recognition text is surfaced separately from final results.
- The current chat response logic is a local demo, not a connected general-purpose AI.
- Wake word, continuous background listening, biometric-grade speaker verification, WhatsApp integration, call control, vision backend, and the other items above are not verified as implemented.

## Required device test matrix
Test on the target Vivo Y20 / Android 10 and at least one newer Android version. Record microphone permission denial/recovery, unavailable speech service, Bengali/English/Hindi recognition, interruption latency, TTS language availability, network loss, app backgrounding, battery optimization, and app restart. Do not mark a feature DONE based only on a successful build.
