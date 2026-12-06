# VisionHUD Personal Assistant — provider-independent prototype

The Android assistant uses an injected AiProvider. Its default is GemmaLocalProvider, an on-device Gemma navigation intent parser using MediaPipe Tasks GenAI 0.10.27. LocalTestProvider remains a deterministic test double for unit tests. No Python proxy, ADB reverse, API key or cloud AI is required. Android speech recognition and HERE may still use network services.

AiProvider.Request contains a transcript and a bounded in-memory dialogue history. AiProvider.Reply exposes validated, allowlisted actions: SEARCH_DESTINATION, CLARIFY, CANCEL. No arbitrary commands are executed. Future providers require a compatible adapter, eligibility and privacy review, secure credential handling, and tests. No external provider is enabled by this change. Gemma produces structured navigation intents only; all actions remain allowlisted and destination selection requires user confirmation.

Open the destination dialog, consent to speech recognition, and speak. Search results require manual selection. If search fails, the assistant resumes listening after TTS. Manual search, cancellation, lifecycle changes and selecting a result end the session. Three consecutive speech timeouts pause the session. Actual routing happens later in HUD; recovery from that phase is not yet integrated.

The face remains a custom Canvas illustration. It blinks at randomized intervals and reacts to a tap in the destination dialog with a short heart animation. No touch effect is added to the driving HUD.

Run unit tests with gradlew testDebugUnitTest after configuring the existing Android SDK and HERE SDK. Test on a stationary device or emulator. Not a validated driver assistance system.

The historical Python prototype is retained for reference but is no longer invoked by the Android assistant. No production provider, wake word, telephone or map-control actions are implemented in this milestone.

## Model setup (internal debug tests)

Review the model license and applicable consent requirements with a parent or guardian before obtaining the model. The model weights are not bundled or committed. Use the Gemma3-1B-IT 4-bit MediaPipe `.task` model from https://huggingface.co/litert-community/Gemma3-1B-IT (filename `gemma3-1b-it-int4.task`). Follow the model host's access requirements. After installing the debug APK and starting it once, copy the file to the app-specific external files directory using ADB on the authorized test device:

```powershell
adb push .\gemma3-1b-it-int4.task /sdcard/Android/data/com.hammouda.visionhud/files/gemma3-1b-it-int4.task
```

If the directory is absent, open the app and trigger a voice request once; Android will create it when the provider resolves the model path. If access or runtime initialization fails, do not bypass device restrictions. The UI displays a missing-model or unavailable-model message and manual search remains available. The model is loaded off the UI thread and closed after each request; warm-start performance is not yet optimized. The 1B model may misunderstand German requests or emit invalid JSON, which results in a clarification. The device build, memory load, latency and model compatibility still require validation. Only stationary testing is supported.
