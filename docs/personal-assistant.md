# VisionHUD Personal Assistant — development prototype
- The default provider is Mistral Small (cloud); OpenAI remains available.
- Before enabling a provider, the responsible adult must confirm lawful eligibility, parental consent, the provider's data terms, and billing. Mistral Studio/API is restricted to business customers in the EEA and its free mode does not include inference API usage. Never misrepresent eligibility or use a shared third-party credential.
- Until privacy review is complete, use only fictional or public, non-personal test destinations. Do not send private addresses, names of minors or other personal data.
- The authorized operator configures AI_PROVIDER (mistral or openai) and the corresponding server-side credential MISTRAL_API_KEY or OPENAI_API_KEY. Optional MISTRAL_MODEL and OPENAI_MODEL override the default models. Never commit secrets, paste them in chat, or embed them in the APK.
- Install a debug build on an emulator or USB-connected test phone. Start the private backend with Python 3: `python tools/assistant_backend.py`. Use `adb reverse tcp:8765 tcp:8765`.
- Android speech recognition may use its own remote service. Recognized text is sent to the configured cloud provider; only the extracted query goes to HERE. No raw audio sent to the LLM by this app. No application-level transcript logging.
- Open the destination dialog, read the disclosure, grant microphone permission and speak. Review HERE results manually. No automatic route starts.
- Run the backend unit tests: `python -m unittest discover -s tools -p "test_assistant_backend.py"`. Tests mock provider calls and do not require API keys.
- Test stationary or in an emulator. This is not a validated driver assistance system.
- Release builds intentionally cannot use the loopback backend. Production requires authenticated HTTPS infrastructure, privacy review, age-appropriate safeguards, rate limits and cost controls.
- First milestone: face, blinking, partial transcript, cleaned destination, cancel/clarify, German TTS. Wake word and HUD assistant not implemented yet.

## Connection troubleshooting
- Wireless debugging also requires an ADB reverse mapping to the selected device. Use `adb devices`, then `adb reverse tcp:8765 tcp:8765` (or specify the device with `adb -s SERIAL reverse tcp:8765 tcp:8765`). Verify with `adb reverse --list`. Reapply after disconnecting.
- Check the local backend with `Invoke-RestMethod http://127.0.0.1:8765/health` from PowerShell. This checks only the local server, not provider authorization.
- The backend logs request arrival and sanitized provider HTTP status, never transcripts, credentials or provider error bodies. The assistant speaks user-friendly error messages with Android TTS when available.
