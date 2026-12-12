package com.hammouda.visionhud;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class PersonalAssistant {
    private final Context context;
    private final AiProvider provider;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayList<AiProvider.Turn> history = new ArrayList<>();
    private final ArrayList<AiProvider.Turn> knowledgeHistory = new ArrayList<>();
    private SpeechRecognizer recognizer, interruptionRecognizer;
    private VadMonitor vadMonitor, retiringVadMonitor;
    private long vadReleaseDeadline;
    private boolean captureTerminal, interruptionTerminal;
    private Runnable interruptionRetry, interruptionDeadline;
    private boolean bargeActive;
    private Runnable pendingPlayback;
    private boolean interruptionReady;
    private TextToSpeech tts;
    private boolean speechReady, busy, closed, knowledgeAllowed;
    private int generation, capture, silenceCount, utterance;
    private AssistantFaceView face;
    private TextView status;
    private Consumer<String> result;
    private static final long INPUT_SILENCE_MS = 2000L;
    private static final long PLAYBACK_ECHO_TAIL_MS = 650L;
    private Runnable speechFallback, captureTimeout, inferenceDeadline;
    private java.util.concurrent.Future<?> inferenceTask;
    private int inferenceToken;
    private int microphoneRetries;
    private boolean hadAnswer, awaitingFollowup, lastAnswerWasKnowledge;
    private boolean selectionPending;
    private int selectionTimeouts;
    private static final long SELECTION_SILENCE_MS = 6000L;
    private Runnable sessionEnded;
    private java.util.function.Function<String, String> localSetting;

    PersonalAssistant(Context context) { this(context, OnlineAssistantProvider.create(context)); }
    PersonalAssistant(Context context, AiProvider provider) {
        this.context = context; this.provider = provider;
        tts = new TextToSpeech(context.getApplicationContext(), code -> main.post(() -> {
            if (!closed && tts != null && code == TextToSpeech.SUCCESS)
                speechReady = tts.setLanguage(Locale.GERMANY) >= TextToSpeech.LANG_AVAILABLE;
        }));
    }

    boolean isBusy() { return busy; }
    private boolean valid(int session) { return !closed && busy && generation == session; }

    private void clearCaptureTimeout() {
        if (captureTimeout != null) main.removeCallbacks(captureTimeout);
        captureTimeout = null;
    }

    private void stopCapture() {
        clearCaptureTimeout();
        capture++;
        SpeechRecognizer old = recognizer;
        boolean terminal = captureTerminal;
        recognizer = null;
        captureTerminal = false;
        releaseRecognizer(old, terminal);
    }
    // A final result/error already ends a recognition request. Avoid sending a
    // redundant cancel to the speech service; invalidate callbacks before release.
    private void releaseRecognizer(SpeechRecognizer old, boolean terminal) {
        if (old == null) return;
        try {
            if (!terminal) old.cancel();
        } catch (RuntimeException e) {
            android.util.Log.w("VisionHUD", "Assistant recognizer cancel failed", e);
        } finally {
            try { old.destroy(); }
            catch (RuntimeException e) {
                android.util.Log.w("VisionHUD", "Assistant recognizer release failed", e);
            }
        }
    }

    void cancel() {
        generation++; busy = false; cancelInference(); stopCapture(); stopInterruptionCapture();
        clearPendingPlayback();
        if (speechFallback != null) main.removeCallbacks(speechFallback);
        speechFallback = null;
        if (tts != null) tts.stop();
        if (face != null) {
            face.setState("idle");
            face.clearAcknowledgement();
        }
        history.clear();
        knowledgeHistory.clear();
        selectionPending = false;
        selectionTimeouts = 0;
        face = null; status = null; result = null;
        localSetting = null; sessionEnded = null;
    }
    void close() {
        closed = true; cancel(); worker.shutdownNow();
        if (tts != null) { tts.shutdown(); tts = null; }
    }

    void listen(AssistantFaceView face, TextView status, Consumer<String> result) {
        listen(face, status, result, false);
    }

    void listen(AssistantFaceView face, TextView status, Consumer<String> result, boolean knowledgeAllowed) {
        listen(face, status, result, knowledgeAllowed, null, null);
    }

    void listen(AssistantFaceView face, TextView status, Consumer<String> result, boolean knowledgeAllowed,
                Runnable sessionEnded, java.util.function.Function<String, String> localSetting) {
        listen(face, status, result, knowledgeAllowed, sessionEnded, localSetting, null);
    }

    void listen(AssistantFaceView face, TextView status, Consumer<String> result, boolean knowledgeAllowed,
                Runnable sessionEnded, java.util.function.Function<String, String> localSetting,
                String initialTranscript) {
        cancel();
        if (closed) return;
        this.knowledgeAllowed = knowledgeAllowed;
        this.sessionEnded = sessionEnded;
        this.localSetting = localSetting;
        this.face = face; this.status = status; this.result = result;
        busy = true; silenceCount = 0; microphoneRetries = 0;
        hadAnswer = false; awaitingFollowup = false; lastAnswerWasKnowledge = false;
        if (initialTranscript != null) handleTranscript(generation, initialTranscript);
        else startCapture(generation);
    }

    private void remember(String role, String text) {
        history.add(new AiProvider.Turn(role, text));
        while (history.size() > 16) history.remove(0);
    }

    void setSelectionContext(boolean pending) {
        selectionPending = busy && pending;
        selectionTimeouts = 0;
    }

    /** Called only after the actual search callback; keeps the same session alive. */
    void continueAfterSearch(String message) {
        if (!busy || closed) return;
        remember("tool", message);
        hadAnswer = true;
        lastAnswerWasKnowledge = false;
        speakThenListen(generation, message);
    }

    private void handleSilence(int session) {
        if (!valid(session)) return;
        stopCapture();
        if (selectionPending) {
            if (++selectionTimeouts >= 2) {
                endWith("Zielauswahl beendet.");
            } else {
                speakThenListen(session, "Welche Nummer soll ich auswählen?");
            }
            return;
        }
        if (awaitingFollowup) {
            endWith("Sprachsitzung beendet.");
        } else if (hadAnswer) {
            awaitingFollowup = true;
            speakThenListen(session, lastAnswerWasKnowledge
                    ? "Gibt es sonst noch etwas, was du wissen möchtest?"
                    : "Kann ich dir sonst noch irgendwie helfen?");
        } else if (++silenceCount >= (knowledgeAllowed ? 2 : 3)) {
            endWith("Sprachsitzung beendet.");
        } else {
            speakThenListen(session, knowledgeAllowed
                    ? "Ich habe dich nicht verstanden. Bitte wiederhole deine Frage."
                    : "Ich habe dich nicht verstanden. Bitte wiederhole dein Ziel.");
        }
    }

    static boolean isHowAreYou(String text) {
        return speechWords(text).matches("(?:(?:hi|hey|hallo|servus) )?(?:wie geht es dir|wie gehts dir|wie geht s dir|wie geht es ihnen|wie geht es dir heute|wie gehts dir heute|wie geht s dir heute|wie geht es dir denn|alles gut bei dir|wie fühlst du dich)");
    }

    static boolean isCancelCommand(String text) {
        return speechWords(text).matches("(?:(?:bitte )?(?:abbruch|abbrechen|abbrechen bitte|stopp|stop|beenden|gespräch beenden|assistent beenden|abbrechen danke)|danke das war alles|nein(?: danke)?|das war alles|nichts mehr)");
    }

    private void endWith(String message) {
        TextView old = status;
        Runnable ended = sessionEnded;
        cancel();
        if (old != null) old.setText(message);
        if (ended != null) {
            android.util.Log.i("VisionHUD", "Assistant session ended: "
                    + ("Abgebrochen.".equals(message) ? "abort" :
                    "Sprachsitzung beendet.".equals(message) ? "timeout" : "other"));
            ended.run();
        }
    }

    private void speakThenListen(int session, String message) {
        if (!valid(session)) return;
        // Normal STT stays paused during TTS. Parked-only acoustic VAD listens
        // through a separate echo-cancelled microphone stream.
        stopCapture();
        stopInterruptionCapture();
        clearPendingPlayback();
        status.setText(message);
        face.setState("speaking");
        if (speechFallback != null) main.removeCallbacks(speechFallback);
        final int token = ++utterance;
        final String id = "assistant-" + session + "-" + token;
        Runnable next = () -> {
            if (!valid(session) || utterance != token) return;
            final int captureToken = ++utterance;
            clearPendingPlayback();
            if (speechFallback != null) main.removeCallbacks(speechFallback);
            speechFallback = null;
            stopInterruptionCapture();
            if (tts != null) tts.stop();
            main.postDelayed(() -> {
                if (valid(session) && utterance == captureToken && speechFallback == null)
                    startCapture(session);
            }, PLAYBACK_ECHO_TAIL_MS);
        };
        speechFallback = next;
        if (!speechReady || tts == null) {
            main.postDelayed(next, 800L);
            return;
        }
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String value) {
                if (id.equals(value)) android.util.Log.i("VisionHUD", "Assistant TTS: microphone paused");
            }
            @Override public void onDone(String value) { if (id.equals(value)) main.post(next); }
            @Override public void onError(String value) { if (id.equals(value)) main.post(next); }
        });
        String spoken = spokenText(message);
        // Watchdog for missing TTS callbacks; allow enough time for long answers.
        main.postDelayed(next, Math.max(30000L, 5000L + spoken.length() * 120L));
        try {
            if (tts.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR) {
                main.post(next);
            } else if (knowledgeAllowed) {
                main.postDelayed(() -> {
                    if (interruptionActive(session, token)) startVadMonitor(session, token);
                }, 180L);
            }
        } catch (RuntimeException failure) {
            android.util.Log.w("VisionHUD", "Assistant TTS failed", failure);
            main.post(next);
        }
    }

    private void clearPendingPlayback() {
        if (pendingPlayback != null) main.removeCallbacks(pendingPlayback);
        pendingPlayback = null;
    }

    private void beginPendingPlayback() {
        if (pendingPlayback == null) return;
        Runnable play = pendingPlayback;
        main.removeCallbacks(play);
        play.run();
    }

    // Parked-only barge-in. Keep the same recognizer until the complete new utterance.
    // Android STT owns its audio input: lexical echo rejection, not hardware AEC.
    private void stopInterruptionCapture() {
        VadMonitor oldVad = vadMonitor;
        vadMonitor = null;
        if (oldVad != null) {
            retiringVadMonitor = oldVad;
            vadReleaseDeadline = android.os.SystemClock.elapsedRealtime() + 2000L;
            oldVad.stop();
        }
        if (interruptionRetry != null) main.removeCallbacks(interruptionRetry);
        interruptionRetry = null;
        if (interruptionDeadline != null) main.removeCallbacks(interruptionDeadline);
        interruptionDeadline = null;
        bargeActive = false;
        interruptionReady = false;
        SpeechRecognizer old = interruptionRecognizer;
        interruptionRecognizer = null;
        boolean terminal = interruptionTerminal;
        interruptionTerminal = false;
        releaseRecognizer(old, terminal);
    }

    private boolean interruptionActive(int session, int token) {
        return valid(session) && utterance == token
                && (speechFallback != null || bargeActive);
    }

    private static String speechWords(String text) {
        return text.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private static boolean isSpokenAbort(String words) {
        return words.matches("(?:bitte )?(?:abbruch|abbrechen|abbrechen bitte|beenden|gespräch beenden|assistent beenden)");
    }

    static boolean isInterruption(String heard, String spoken) {
        String words = speechWords(heard);
        if (words.isEmpty()) return false;
        String output = " " + speechWords(spoken) + " ";
        if (output.contains(" " + words + " ")) return false;
        // Reject recognition composed mostly of our own TTS words (speaker echo).
        String[] heardWords = words.split(" ");
        int repeated = 0;
        for (String word : heardWords) if (output.contains(" " + word + " ")) repeated++;
        if (heardWords.length >= 3 && repeated * 4 >= heardWords.length * 3) return false;
        int choice = VoiceChoice.index(words);
        if (choice > 0) {
            // STT may transcribe spoken "eins" as "1". Reject a single-token
            // selection if the equivalent number is in the playback.
            if (heardWords.length == 1) {
                for (String word : speechWords(spoken).split(" "))
                    if (VoiceChoice.index(word) == choice) return false;
            }
            return true;
        }
        if (VoiceChoice.scroll(words) != 0) return true;
        if (isSpokenAbort(words) || words.matches("(stopp?|moment|warte|warte kurz|hör auf|halte kurz an|unterbrich dich)")) return true;
        // Also react to a new question, not only to a stop keyword.
        // Require two distinct words not found in TTS to reduce speaker echo.
        java.util.Set<String> novel = new java.util.HashSet<>();
        for (String word : words.split(" ")) {
            if (word.length() > 1 && !output.contains(" " + word + " ")) novel.add(word);
        }
        return novel.size() >= 2;
    }

    private void startVadMonitor(int session, int token) {
        if (!knowledgeAllowed || !interruptionActive(session, token)
                || speechFallback == null || vadMonitor != null) return;
        VadMonitor monitor = new VadMonitor(source -> main.post(() -> {
            if (vadMonitor != source || !knowledgeAllowed || !interruptionActive(session, token)
                    || speechFallback == null) return;
            android.util.Log.i("VisionHUD", "AEC/VAD: probable near-end speech");
            interruptSpeech();
        }));
        vadMonitor = monitor;
        monitor.start();
    }

    /**
     * Experimental on-device voice activity detector. This is not a speaker
     * classifier: AEC removes playback where supported; an adaptive level and
     * voiced-periodicity gate detects probable speech in the residual signal.
     * No PCM is stored or transmitted. Fail closed if AEC is unavailable.
     */
    private static final class VadMonitor implements Runnable {
        private static final int RATE = 16000, FRAME = 320;
        private final Consumer<VadMonitor> detected;
        private volatile boolean running = true, finished;
        private Thread thread;
        VadMonitor(Consumer<VadMonitor> detected) { this.detected = detected; }
        void start() {
            thread = new Thread(this, "VisionHUD-AEC-VAD");
            thread.start();
        }
        void stop() {
            running = false;
            if (thread != null) thread.interrupt();
        }
        boolean isFinished() { return finished; }

        @SuppressWarnings("MissingPermission")
        @Override public void run() {
            android.media.AudioRecord recorder = null;
            android.media.audiofx.AcousticEchoCanceler aec = null;
            android.media.audiofx.NoiseSuppressor ns = null;
            boolean found = false;
            try {
                if (!running || !android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                    android.util.Log.i("VisionHUD", "AEC/VAD unavailable; using normal turn taking");
                    return;
                }
                int min = android.media.AudioRecord.getMinBufferSize(RATE,
                        android.media.AudioFormat.CHANNEL_IN_MONO,
                        android.media.AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) return;
                recorder = new android.media.AudioRecord(
                        android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        RATE, android.media.AudioFormat.CHANNEL_IN_MONO,
                        android.media.AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 8));
                if (recorder.getState() != android.media.AudioRecord.STATE_INITIALIZED) return;
                aec = android.media.audiofx.AcousticEchoCanceler.create(recorder.getAudioSessionId());
                if (aec == null || !aec.hasControl()
                        || (!aec.getEnabled() && aec.setEnabled(true) != 0)
                        || !aec.getEnabled()) {
                    android.util.Log.i("VisionHUD", "AEC/VAD disabled: echo cancellation not controllable");
                    return;
                }
                if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                    try {
                        ns = android.media.audiofx.NoiseSuppressor.create(recorder.getAudioSessionId());
                        if (ns != null) ns.setEnabled(true);
                    } catch (RuntimeException ignored) {}
                }
                if (!running) return;
                recorder.startRecording();
                if (recorder.getRecordingState() != android.media.AudioRecord.RECORDSTATE_RECORDING) return;
                short[] frame = new short[FRAME];
                double[] down = new double[FRAME / 4];
                int filled = 0, frames = 0;
                VoiceActivityGate gate = new VoiceActivityGate();
                while (running) {
                    int n = recorder.read(frame, filled, FRAME - filled,
                            android.media.AudioRecord.READ_NON_BLOCKING);
                    if (n < 0) break;
                    if (n == 0) { Thread.sleep(8L); continue; }
                    filled += n;
                    if (filled < FRAME) continue;
                    filled = 0;
                    double db = level(frame, down);
                    // Stop listening if the platform disables the echo effect.
                    if (frames++ % 10 == 0 && (!aec.hasControl() || !aec.getEnabled())) break;
                    if (gate.accept(db, periodicity(down))) { found = true; break; }
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException failure) {
                android.util.Log.w("VisionHUD", "AEC/VAD unavailable", failure);
            } finally {
                if (recorder != null) {
                    try { recorder.stop(); } catch (RuntimeException ignored) {}
                }
                if (ns != null) try { ns.release(); } catch (RuntimeException ignored) {}
                if (aec != null) try { aec.release(); } catch (RuntimeException ignored) {}
                if (recorder != null) try { recorder.release(); } catch (RuntimeException ignored) {}
                finished = true;
            }
            if (found && running) detected.accept(this);
        }

        private static double level(short[] pcm, double[] down) {
            double mean = 0;
            for (int i = 0; i < down.length; i++) {
                int j = i * 4;
                down[i] = (pcm[j] + pcm[j+1] + pcm[j+2] + pcm[j+3]) / 4.0;
                mean += down[i];
            }
            mean /= down.length;
            double power = 0;
            for (int i = 0; i < down.length; i++) {
                down[i] -= mean;
                power += down[i] * down[i];
            }
            return 10.0 * Math.log10(Math.max(1e-10, power / down.length / (32768.0 * 32768.0)));
        }

        private static double periodicity(double[] signal) {
            double best = 0;
            // 4 kHz decimated signal, approximate 80–400 Hz voice pitch.
            for (int lag = 10; lag <= 50; lag++) {
                double xy = 0, xx = 0, yy = 0;
                for (int i = lag; i < signal.length; i++) {
                    double x = signal[i], y = signal[i - lag];
                    xy += x * y; xx += x * x; yy += y * y;
                }
                if (xx > 0 && yy > 0) best = Math.max(best, xy / Math.sqrt(xx * yy));
            }
            return best;
        }
    }

    void interruptSpeech() {
        if (!busy || (speechFallback == null && !bargeActive)) return;
        utterance++;
        clearPendingPlayback();
        if (speechFallback != null) main.removeCallbacks(speechFallback);
        speechFallback = null;
        stopInterruptionCapture();
        if (tts != null) tts.stop();
        final int session = generation;
        final int token = utterance;
        face.setState("idle");
        status.setText("Mikrofon wird vorbereitet …");
        main.postDelayed(() -> {
            if (valid(session) && utterance == token && speechFallback == null)
                startCapture(session);
        }, PLAYBACK_ECHO_TAIL_MS);
    }

    private void startCapture(int session) {
        if (!valid(session) || speechFallback != null) return;
        // Never start STT while the previous AudioRecord still owns the mic.
        if (retiringVadMonitor != null && !retiringVadMonitor.isFinished()) {
            if (android.os.SystemClock.elapsedRealtime() >= vadReleaseDeadline) {
                endWith("Mikrofon konnte nicht freigegeben werden. Bitte erneut versuchen.");
                return;
            }
            final int token = utterance;
            main.postDelayed(() -> {
                if (valid(session) && token == utterance) startCapture(session);
            }, 100L);
            return;
        }
        retiringVadMonitor = null;
        boolean localRecognition = knowledgeAllowed && android.os.Build.VERSION.SDK_INT >= 31
                && SpeechRecognizer.isOnDeviceRecognitionAvailable(context);
        if (!localRecognition && (knowledgeAllowed || !SpeechRecognizer.isRecognitionAvailable(context))) {
            endWith("Spracherkennung nicht verfügbar."); return;
        }
        stopCapture();
        final int token = capture;
        face.setState("idle"); status.setText("Mikrofon wird vorbereitet …");
        try {
            recognizer = localRecognition ? SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    : SpeechRecognizer.createSpeechRecognizer(context);
            android.util.Log.i("VisionHUD", "Assistant STT start local=" + localRecognition);
            recognizer.setRecognitionListener(new RecognitionListener() {
                private String latestPartial = "";
                private boolean current() { return valid(session) && token == capture; }

                private void armSilenceTimeout() {
                    clearCaptureTimeout();
                    captureTimeout = () -> {
                        if (!current()) return;
                        captureTimeout = null;
                        if (selectionPending || VoiceChoice.savedDestination(latestPartial) != null
                                || VoiceChoice.index(latestPartial) > 0) {
                            // Wait for a complete STT result before changing any route.
                            handleSilence(session);
                        } else if (!latestPartial.isEmpty()) handleTranscript(latestPartial);
                        else handleSilence(session);
                    };
                    main.postDelayed(captureTimeout, selectionPending ? SELECTION_SILENCE_MS : INPUT_SILENCE_MS);
                }
                @Override public void onReadyForSpeech(Bundle p) {
                    if (current()) {
                        face.setState("listening");
                        status.setText("Ich höre zu …");
                        android.util.Log.i("VisionHUD", "Assistant STT ready");
                        if (selectionPending || hadAnswer || awaitingFollowup) armSilenceTimeout();
                    }
                }
                @Override public void onBeginningOfSpeech() {
                    if (current()) {
                        clearCaptureTimeout();
                        android.util.Log.i("VisionHUD", "Assistant STT speech started");
                    }
                }
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {
                    if (current()) {
                        face.setState("thinking"); status.setText("Ich werte deine Aussage aus …");
                        if (captureTimeout == null) armSilenceTimeout();
                    }
                }
                @Override public void onError(int error) {
                    if (!current()) return;
                    captureTerminal = true;
                    android.util.Log.w("VisionHUD", "Assistant STT error=" + error);
                    if (knowledgeAllowed && (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                            || error == SpeechRecognizer.ERROR_CLIENT)
                            && microphoneRetries++ < 2) {
                        stopCapture();
                        status.setText("Mikrofon wird erneut vorbereitet …");
                        main.postDelayed(() -> { if (valid(session)) startCapture(session); }, 800);
                        return;
                    }
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        if (selectionPending || VoiceChoice.savedDestination(latestPartial) != null
                                || VoiceChoice.index(latestPartial) > 0) handleSilence(session);
                        else if (!latestPartial.isEmpty()) handleTranscript(latestPartial);
                        else handleSilence(session);
                    } else {
                        endWith("Spracherkennung nicht verfügbar. Bitte gib dein Ziel ein.");
                    }
                }
                @Override public void onPartialResults(Bundle b) {
                    if (!current()) return;
                    String partial = first(b);
                    if (!partial.isEmpty() && partial.length() <= 1000) {
                        status.setText(partial);
                        if (!partial.equals(latestPartial) || captureTimeout == null) {
                            latestPartial = partial;
                            armSilenceTimeout();
                        }
                    }
                }
                @Override public void onResults(Bundle b) {
                    if (!current()) return;
                    captureTerminal = true;
                    String heard = first(b);
                    if (heard.isEmpty() && !selectionPending
                            && VoiceChoice.savedDestination(latestPartial) == null
                            && VoiceChoice.index(latestPartial) < 0) heard = latestPartial;
                    if (heard.isEmpty() || heard.length() > 1000) {
                        handleSilence(session);
                        return;
                    }
                    handleTranscript(heard);
                }
                private void handleTranscript(String heard) {
                    if (current()) PersonalAssistant.this.handleTranscript(session, heard);
                }
                @Override public void onEvent(int t, Bundle b) {}
            });
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            long silence = selectionPending ? SELECTION_SILENCE_MS : INPUT_SILENCE_MS;
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silence);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silence);
            if (localRecognition) intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            recognizer.startListening(intent);
        } catch (RuntimeException e) {
            android.util.Log.e("VisionHUD", "Assistant microphone failed", e);
            endWith("Das Mikrofon konnte nicht gestartet werden. Bitte gib dein Ziel ein.");
        }
    }

    private void cancelInference() {
        inferenceToken++;
        if (inferenceDeadline != null) main.removeCallbacks(inferenceDeadline);
        inferenceDeadline = null;
        if (inferenceTask != null) inferenceTask.cancel(true);
        inferenceTask = null;
    }

    private boolean finishInference(int session, int token) {
        if (!valid(session) || token != inferenceToken) return false;
        if (inferenceDeadline != null) main.removeCallbacks(inferenceDeadline);
        inferenceDeadline = null;
        inferenceTask = null;
        inferenceToken++;
        return true;
    }

    private void handleTranscript(int session, String heard) {
        if (!valid(session)) return;
        stopCapture();
        awaitingFollowup = false;
        hadAnswer = false;
        lastAnswerWasKnowledge = false;
        microphoneRetries = 0;
        if (isCancelCommand(heard)) {
            endWith("Abgebrochen.");
            return;
        }
        android.util.Log.i("VisionHUD", "Assistant STT result received, length=" + heard.length());
        face.setState("thinking"); status.setText("Verstanden: " + heard);
        // Saved-address keywords always have priority over AI and other settings.
        String saved = VoiceChoice.savedDestination(heard);
        if (saved != null) {
            setSelectionContext(false);
            silenceCount = 0;
            remember("user", heard);
            android.util.Log.i("VisionHUD", "Saved address voice intent=" + saved);
            try {
                if (knowledgeAllowed && localSetting != null) {
                    String confirmation = localSetting.apply(VoiceChoice.savedDestinationAlias(saved));
                    // Navigation may change the UI and cancel this session.
                    if (!valid(session)) return;
                    if (confirmation != null) {
                        remember("assistant", confirmation);
                        hadAnswer = true;
                        speakThenListen(session, confirmation);
                        return;
                    }
                }
                if (valid(session) && result != null) result.accept(VoiceChoice.savedDestinationAlias(saved));
            } catch (RuntimeException | LinkageError failure) {
                android.util.Log.e("VisionHUD", "Saved address dispatch failed", failure);
                if (valid(session)) speakThenListen(session, "Die Navigation konnte nicht gestartet werden.");
            }
            return;
        }
        int choice = VoiceChoice.index(heard);
        int scroll = VoiceChoice.scroll(heard);
        if (choice > 0 || scroll != 0) {
            // Number/scroll commands are UI operations, never LLM requests.
            remember("user", heard);
            silenceCount = 0;
            selectionTimeouts = 0;
            if (knowledgeAllowed && localSetting != null) {
                String confirmation = localSetting.apply(heard);
                if (!valid(session)) return;
                if (confirmation == null) confirmation = "Es ist keine Zielliste geöffnet.";
                remember("assistant", confirmation);
                hadAnswer = true;
                speakThenListen(session, confirmation);
            } else if (result != null) result.accept(heard);
            return;
        }
        if (selectionPending && VoiceChoice.normalize(heard).matches("(?:bitte )?(?:nummer|nr|das ziel|der treffer|die option)")) {
            hadAnswer = true;
            speakThenListen(session, "Welche Nummer meinst du?");
            return;
        }
        if (knowledgeAllowed && isHowAreYou(heard)) {
            silenceCount = 0;
            remember("user", heard);
            String answer = "Danke der Nachfrage! Ich bin bereit und helfe dir gerne weiter.";
            remember("assistant", answer);
            hadAnswer = true;
            speakThenListen(session, answer);
            return;
        }
        if (localSetting != null) {
            String normalized = heard.toLowerCase(Locale.GERMAN).replaceAll("[.!?]+$", "").trim();
            if (normalized.matches("(hi|hey|hallo|servus|guten morgen|guten tag|guten abend)")) {
                silenceCount = 0;
                remember("user", heard);
                String greeting = "Hallo! Wie kann ich dir helfen?";
                remember("assistant", greeting);
                hadAnswer = true;
                speakThenListen(session, greeting);
                return;
            }
            if (normalized.matches("danke|danke schön|dankeschön|vielen dank|danke dir|super gemacht|gut gemacht|du bist super|ich hab dich lieb|ich habe dich lieb")) {
                silenceCount = 0;
                remember("user", heard);
                String acknowledgement = "Danke!";
                remember("assistant", acknowledgement);
                hadAnswer = true;
                face.playAcknowledgement();
                speakThenListen(session, acknowledgement);
                return;
            }
            String confirmation = localSetting.apply(heard);
            if (confirmation != null) {
                silenceCount = 0;
                remember("user", heard);
                remember("assistant", confirmation);
                hadAnswer = true;
                speakThenListen(session, confirmation);
                return;
            }
        }
        // Common explicit navigation phrases bypass the model. The activity
        // resolves the search with HERE and requires a parked result selection.
        if (knowledgeAllowed) {
            java.util.regex.Matcher destination = java.util.regex.Pattern.compile(
                    "^(?:(?:kannst du|könntest du|bitte)\\s+)*(?:fahr(?:e)? mich|bring(?:e)? mich|navigier(?:e)? mich|navigier(?:e)?|route(?:\\s+nach)?|ich (?:möchte|will)\\s+(?:nach|zu|zum|zur|in|ins))\\s+(?:bitte\\s+)?(?:(?:nach|zu|zum|zur|in|ins)\\s+)?(.+?)[.!?]*$",
                    java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE).matcher(heard.trim());
            if (destination.matches()) {
                String query = destination.group(1).trim();
                if (query.length() >= 3) {
                    remember("user", heard);
                    status.setText("Suche: " + query);
                    result.accept(query);
                    return;
                }
            }
        }
        if (knowledgeAllowed) {
            String fact = VerifiedKnowledge.answer(heard);
            if (fact != null) {
                remember("user", heard);
                remember("assistant", fact);
                knowledgeHistory.add(new AiProvider.Turn("user", heard));
                knowledgeHistory.add(new AiProvider.Turn("assistant", fact));
                while (knowledgeHistory.size() > 6) knowledgeHistory.remove(0);
                silenceCount = 0;
                hadAnswer = true;
                lastAnswerWasKnowledge = true;
                speakThenListen(session, fact);
                return;
            }
        }
        AiProvider.Request request = new AiProvider.Request(heard, knowledgeAllowed && provider instanceof OnlineAssistantProvider ? knowledgeHistory : history, knowledgeAllowed);
        remember("user", heard);
        cancelInference();
        final int requestToken = inferenceToken;
        final long started = android.os.SystemClock.elapsedRealtime();
        final String providerName = provider.getClass().getSimpleName();
        android.util.Log.i("VisionHUD", "Assistant provider=" + providerName);
        if (knowledgeAllowed) {
            inferenceDeadline = () -> {
                if (!valid(session) || requestToken != inferenceToken) return;
                cancelInference();
                android.util.Log.w("VisionHUD", "Assistant inference deadline");
                silenceCount = 0;
                hadAnswer = true;
                speakThenListen(session, "Die Antwort dauert gerade zu lange. Bitte versuche es erneut.");
            };
            main.postDelayed(inferenceDeadline, 25000);
        }
        inferenceTask = worker.submit(() -> {
            try {
                AiProvider.Reply reply = provider.respond(request);
                android.util.Log.i("VisionHUD", "Assistant AI action=" + reply.action
                        + " durationMs=" + (android.os.SystemClock.elapsedRealtime() - started));
                main.post(() -> {
                    if (!finishInference(session, requestToken)) return;
                    silenceCount = 0;
                    remember("assistant", reply.message);
                    switch (reply.action) {
                        case SEARCH_DESTINATION:
                            status.setText("Suche: " + reply.query);
                            result.accept(reply.query);
                            break;
                        case ANSWER:
                            if (!knowledgeAllowed) {
                                endWith("Wissensmodus nicht aktiv.");
                                break;
                            }
                            knowledgeHistory.add(new AiProvider.Turn("user", heard));
                            knowledgeHistory.add(new AiProvider.Turn("assistant", reply.message));
                            while (knowledgeHistory.size() > 6) knowledgeHistory.remove(0);
                            hadAnswer = true;
                            lastAnswerWasKnowledge = true;
                            speakThenListen(session, reply.message);
                            break;
                        case CLARIFY:
                            hadAnswer = true;
                            speakThenListen(session, reply.message.isEmpty()
                                    ? "Ich konnte keine Antwort ermitteln. Bitte formuliere die Frage erneut."
                                    : reply.message);
                            break;
                        case CANCEL:
                            endWith(reply.message);
                            break;
                    }
                });
            } catch (Exception | LinkageError e) {
                android.util.Log.e("VisionHUD", "Assistant inference failed", e);
                main.post(() -> {
                    if (finishInference(session, requestToken)) {
                        String message = e instanceof java.io.FileNotFoundException
                                ? "Das lokale KI-Modell fehlt."
                                : "Die KI konnte gerade keine Antwort liefern. Bitte versuche es erneut.";
                        hadAnswer = true;
                        speakThenListen(session, message);
                    }
                });
            }
        });
    }

    // Keep digits in the display; normalize years only for speech.
    static String spokenText(String text) {
        return SpeechNumbers.normalize(text);
    }

    private static String first(Bundle b) {
        ArrayList<String> values = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return values == null || values.isEmpty() || values.get(0) == null ? "" : values.get(0).trim();
    }
}
