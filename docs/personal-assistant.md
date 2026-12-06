# VisionHUD Personal Assistant — development prototype
- In Android Studio install the debug build on an emulator or USB-connected test phone.
- Run the private backend on the development PC with Python 3 and an authorized OpenAI API key in the process environment (OPENAI_API_KEY). Do not commit credentials. API calls may incur charges.
- Run `python tools/assistant_backend.py` and `adb reverse tcp:8765 tcp:8765`.
- Open the destination dialog, press the microphone button, read the disclosure, grant microphone permission and speak. Review HERE results manually. No automatic route starts.
- Android speech recognition may use its own remote service. Only recognized text is sent to the backend; the backend asks OpenAI for a structured intent. No raw audio sent to OpenAI by this app. No application-level transcript logging.
- Test stationary or in an emulator. This is not a validated driver assistance system.
- Release builds intentionally cannot use the loopback backend. Production requires authenticated HTTPS infrastructure, privacy review, age-appropriate safeguards, rate limits and cost controls.
- First milestone: face, blinking, partial transcript, cleaned destination, cancel/clarify. Android German TTS confirms an extracted destination or asks for clarification. Wake word and HUD assistant are not implemented yet.
