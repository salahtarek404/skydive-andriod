# Skydive for Android

A voice-controlled phone agent for Android, based on [skydive-ios](https://github.com/WolfCustoms-Agent/skydive-ios).

**Status: Phase 1 in progress.** The app reads the screen, taps, scrolls and types through Android's
accessibility service. The agent loop exists but isn't connected to an AI provider yet, and there is no
voice. The app has no internet permission.

## Safety

Every action goes through `SafetyGate` in `core/safety`. The driver accepts only an `Approval`, and only
the gate can create one, so no other code can skip these rules:

- Banking, payment and password apps are never read or touched.
- Password, PIN, card and one-time-code fields are never read or typed in.
- Send, Pay, Delete and similar actions need a yes. This version stops at them, because the confirmation
  comes in a later phase.
- Actions chosen from an old screen are dropped.

## Build

You need JDK 21 and the Android SDK (platform 36). Android 11 is the oldest supported version.

```
./gradlew assembleDebug              # app/build/outputs/apk/debug/app-debug.apk
./gradlew test ktlintCheck detekt    # unit tests and code checks
python3 qa/smoke.py app/build/outputs/apk/debug/app-debug.apk   # needs a running emulator
```

On Windows, use `gradlew.bat`.

## Modules

| Module | What it holds |
| --- | --- |
| `core/model` | Screen and action types |
| `core/commands` | Gesture limits, typed commands, finding elements |
| `core/safety` | The safety gate |
| `agent` | The agent loop, its tools and prompt, and the interface for AI providers |
| `device/accessibility` | The accessibility service, screen reader and driver |
| `app` | Setup steps, the self-test and typed commands |

## Licence

Apache-2.0. Parts are ported from skydive-ios and cell-use (Apache-2.0) and adapted from
[Diva](https://github.com/vardan9674/Diva-opensource) (MIT). See [NOTICE](NOTICE) and [licenses](licenses).
This project is not affiliated with OpenAI, Google or Anthropic.
