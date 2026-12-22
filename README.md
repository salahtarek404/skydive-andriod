# Skydive for Android

A voice-controlled phone agent for Android, based on [skydive-ios](https://github.com/WolfCustoms-Agent/skydive-ios).

**Status: Phase 2 (safety) in progress.** You can type or speak a task. The app sends the words on the screen to your
own small server, which asks Gemini or Claude what to do next. Screenshots aren't used yet.

## Safety

Every action goes through `SafetyGate` in `core/safety`. The driver accepts only an `Approval`, and only
the gate can create one, so no other code can skip these rules:

- Banking, payment and password apps, and apps you add to the block list, are never read or touched.
- Password, PIN, card and one-time-code fields are never read or typed in.
- Send, Pay, Delete and similar actions need a spoken yes or a tap on Yes. Anything else, silence included, is a no.
  A no ends the task, so the AI can't ask again.
- One request sends a message at most once to each person.

Phase 3 has started: you can speak a task from a Quick Settings tile, or with the power button after choosing Skydive
as your assistant app.
  While the question is open, the AI can't act, so it can't press the button itself.
- Actions chosen from an old screen are dropped.

The app also checks what the AI claims. A task counts as done only if the words the AI gives as proof are really
on the screen. That stops made-up results, but it can't judge whether the proof is a good one.

## Server

The API key stays on the server and never reaches the phone. To run it on a Windows PC, unpack
`skydive-server.zip`, open `start.cmd` and paste your Gemini or Claude API key. It needs Java 17 or later and finds the
one in Android Studio. Scan the code it shows with the phone, on the same Wi-Fi, and tap Pair.

The first start creates a pairing code and a certificate in `skydive-data`. Keep that folder private. The app
accepts only that certificate. The server writes no tasks or screens to disk or to its log.

| Setting | Meaning |
| --- | --- |
| `GEMINI_API_KEY` or `ANTHROPIC_API_KEY` | Your key. `start.cmd` asks for it if neither is set. Claude is used if both are |
| `SKYDIVE_API_URL`, `SKYDIVE_API_KEY`, `SKYDIVE_MODEL` | Another service that speaks OpenAI's chat completions, such as DeepSeek or OpenAI, with a model that can use tools. `start.cmd` asks for these if you press Enter at the key question |
| `SKYDIVE_DAILY_TOKENS` | Stops the AI after this many tokens a day (1,000,000) |
| `SKYDIVE_MODEL` | The model: `gemini-3.5-flash-lite`, with `gemini-3.8-flash` asked as well after 7 seconds, or instead when the first is used up (a hung request is asked again), or `claude-opus-5-6`, which needs 30-day data retention on your account |
| `SKYDIVE_DATA`, `PORT` | The data folder and the port (8787) |
| `SKYDIVE_BEHIND_TLS=1` | For a host that adds HTTPS itself. The app refuses servers without HTTPS |

On Gemini's free tier, Google may use what you send to improve its products, and
[people may read it](https://ai.google.dev/gemini-api/terms). That includes the words on your screen, so use it
only for testing with nothing private.

If a safety filter at Anthropic declines a request, the server lets Anthropic retry it on another Claude model.

## Build

You need JDK 21 and the Android SDK (platform 36). Android 11 is the oldest supported version.

```
./gradlew assembleDebug              # app/build/outputs/apk/debug/app-debug.apk
./gradlew :proxy:distZip             # proxy/build/distributions/skydive-server.zip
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
| `backend/official` | Talks to the server and checks its certificate |
| `proxy` | The server that holds the API key |
| `device/voice` | Speech in and out, with the phone's own services |
| `device/accessibility` | The accessibility service, screen reader and driver |
| `app` | Setup, tasks, pairing, the self-test and typed commands |

## Licence

Apache-2.0. Parts are ported from skydive-ios and cell-use (Apache-2.0) and adapted from
[Diva](https://github.com/vardan9674/Diva-opensource) (MIT). The ideas of
planning several steps at once and of pasting when a field refuses text came from reading
[Musedive](https://github.com/notef-neighbor/musedive-android) (Apache-2.0); none of its code is copied. See [NOTICE](NOTICE) and [licenses](licenses).
This project is not affiliated with OpenAI, Google or Anthropic.
