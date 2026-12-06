# VisionHUD Personal Assistant — provider-independent prototype

The Android assistant uses an injected AiProvider. Its current default is LocalTestProvider, an offline deterministic test double, not an LLM. No Python proxy, ADB reverse, API key or cloud AI is required for this default. Android speech recognition and HERE may still use network services.

AiProvider.Request contains a transcript and a bounded in-memory dialogue history. AiProvider.Reply exposes validated, allowlisted actions: SEARCH_DESTINATION, CLARIFY, CANCEL. No arbitrary commands are executed. Future providers require a compatible adapter, eligibility and privacy review, secure credential handling, and tests. No external provider is enabled by this change.

Open the destination dialog, consent to speech recognition, and speak. Search results require manual selection. If search fails, the assistant resumes listening after TTS. Manual search, cancellation, lifecycle changes and selecting a result end the session. Three consecutive speech timeouts pause the session. Actual routing happens later in HUD; recovery from that phase is not yet integrated.

The face remains a custom Canvas illustration. It blinks at randomized intervals and reacts to a tap in the destination dialog with a short heart animation. No touch effect is added to the driving HUD.

Run unit tests with gradlew testDebugUnitTest after configuring the existing Android SDK and HERE SDK. Test on a stationary device or emulator. Not a validated driver assistance system.

The historical Python prototype is retained for reference but is no longer invoked by the Android assistant. No production provider, wake word, telephone or map-control actions are implemented in this milestone.
