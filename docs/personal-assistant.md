## Quality update — December 2026

Knowledge inference now has a 25-second UI deadline and an online bridge read timeout of 22 seconds (previously 70 seconds). Late callbacks are discarded, and failures produce a spoken clarification. Cloudflare guard/generation socket timeouts are 5/9 seconds; these are not guarantees of wall-clock response times. Both guard checks remain mandatory. No safety or activation setting has changed. Provider name and elapsed times are logged without transcripts. German year formatting is display-independent. Responses are prompted to be complete and admit uncertainty; no live search was added.

A narrow local reference covers the reported BMW regression questions:
- BMW company history and March 1929 first car in Berlin-Johannisthal: https://www.press.bmwgroup.com/deutschland/article/detail/T0292575DE/103-jahre-bmw-group-100-jahre-rekorde-und-siege
- BMW iX3 50 xDrive maximum 806 km WLTP, official German model overview checked December 2026: https://www.bmw.de/de/neufahrzeuge/x/ix3/bmw-ix3.html . Other variants differ. This is a dated snapshot, not automatically refreshed.
Only exact ordinary knowledge questions match. No vehicle controls are added.

Unit tests added; run before device sign-off. Real API latency and stationary integration still require authorized testing.

# VisionHUD Personal Assistant — Cloudflare Workers AI debug integration

Cloudflare is the default *configured* chat provider, with Llama 3.3 70B and Llama Guard 3 input/output classification. Cloud requests are disabled until explicit server-side activation and debug app opt-in. The free Workers plan currently has a shared daily quota of 10,000 Neurons; keep the account on the free plan if avoiding usage charges. Do not upgrade or enable paid credits automatically. Moderation calls also consume quota. No real API request is made by this commit.

A responsible adult operator must review applicable provider/model terms, consent, data protection, age-appropriate safety and the account plan before activating. The adapter uses two fixed Cloudflare-hosted models, does not call external AI Gateway providers, and only returns text. The current question and up to six prior knowledge turns are transmitted; avoid personal data. Moderation and instructions are not a complete youth-safety guarantee. Do not deploy publicly or use for driving. Existing local navigation and stationary safety checks are unchanged.

Server configuration uses VISIONHUD_CHAT_PROVIDER=cloudflare and the private server environment variables CLOUDFLARE_ACCOUNT_ID and CLOUDFLARE_API_TOKEN. Credentials are never stored in the Android app or committed. VISIONHUD_CHAT_ENABLED remains disabled by default; the legacy extract endpoint also remains disabled unless separately enabled. Keep the existing private loopback-only debug bridge; no public endpoint or credentials are provisioned. The old OpenAI chat adapter remains selectable by the responsible operator. No automatic paid-provider fallback.

Mocked unit tests cover successful response, unsafe input, unsafe output, invalid provider result and ambiguous guard result. Run: python -m unittest discover -s tools -p "test_assistant_backend.py". Actual provider access, build and device validation remain outstanding.

## Previous implementation notes

# VisionHUD Personal Assistant — online knowledge debug prototype

General conversation can use a private opt-in OpenAI bridge. Local navigation and settings remain deterministic and subject to existing stationary and lifecycle checks. Default builds still use Gemma. No production service is enabled.

Before real API requests, an authorized parent/guardian must review provider eligibility, privacy, consent, billing and under-18 safety requirements. For users below the applicable age of digital consent, personal data must not be sent without required zero-data-retention configuration. This prototype is not a public service. The current question and up to six knowledge-dialogue turns are sent to the provider when enabled. No GPS coordinates, saved address records, local command results or API credentials are included by the adapter. Avoid speaking personal data. Provider retention policies apply despite store=false. Input/output moderation and age-appropriate instructions are enabled but do not guarantee safety or compliance.

After review, the authorized operator configures a server-side OPENAI_API_KEY, AI_PROVIDER=openai and VISIONHUD_CHAT_ENABLED=1. OPENAI_CHAT_MODEL is optional (default gpt-5.4-mini). No secret belongs in local.properties, Git, the APK or chat. Run tools/assistant_backend.py on the PC. It binds only to 127.0.0.1:8765. The existing debug-only network policy permits an authorized ADB reverse connection. Set VISIONHUD_ONLINE_AI_DEBUG=true in ignored local.properties, rebuild the debug APK, and use adb reverse tcp:8765 tcp:8765 for the authorized test device. Release builds cannot enable this adapter. Stop the backend and remove the reverse connection after testing. No automatic fallback to local conversation if online fails.

POST /chat returns only an answer; Android cannot execute server-generated navigation or other commands. Previous /extract behavior is retained. Android speech recognition and TTS remain unchanged; full-duplex audio is not part of this change.

Run mocked Python tests: python -m unittest discover -s tools -p "test_assistant_backend.py". Run Android tests: gradlew testDebugUnitTest after configuring Android and HERE SDK. Live connectivity, billing, latency and stationary phone tests require separate validation.

## Historical local prototype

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
