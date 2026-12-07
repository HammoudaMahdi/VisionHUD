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
    private SpeechRecognizer recognizer, interruptionRecognizer;
    private Runnable interruptionRetry;
    private TextToSpeech tts;
    private boolean speechReady, busy, closed, knowledgeAllowed;
    private int generation, capture, silenceCount, utterance;
    private AssistantFaceView face;
    private TextView status;
    private Consumer<String> result;
    private Runnable speechFallback;
    private int microphoneRetries;
    private boolean hadAnswer, awaitingFollowup;
    private Runnable sessionEnded;
    private java.util.function.Function<String, String> localSetting;

    PersonalAssistant(Context context) { this(context, new GemmaLocalProvider(context)); }
    PersonalAssistant(Context context, AiProvider provider) {
        this.context = context; this.provider = provider;
        tts = new TextToSpeech(context.getApplicationContext(), code -> main.post(() -> {
            if (!closed && tts != null && code == TextToSpeech.SUCCESS)
                speechReady = tts.setLanguage(Locale.GERMANY) >= TextToSpeech.LANG_AVAILABLE;
        }));
    }

    boolean isBusy() { return busy; }
    private boolean valid(int session) { return !closed && busy && generation == session; }

    private void stopCapture() {
        capture++;
        if (recognizer != null) {
            recognizer.cancel(); recognizer.destroy(); recognizer = null;
        }
    }
    void cancel() {
        generation++; busy = false; stopCapture(); stopInterruptionCapture();
        if (speechFallback != null) main.removeCallbacks(speechFallback);
        speechFallback = null;
        if (tts != null) tts.stop();
        if (face != null) {
            face.setState("idle");
            face.clearAcknowledgement();
        }
        history.clear();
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
        cancel();
        if (closed) return;
        this.knowledgeAllowed = knowledgeAllowed;
        this.sessionEnded = sessionEnded;
        this.localSetting = localSetting;
        this.face = face; this.status = status; this.result = result;
        busy = true; silenceCount = 0; microphoneRetries = 0;
        hadAnswer = false; awaitingFollowup = false;
        startCapture(generation);
    }

    private void remember(String role, String text) {
        history.add(new AiProvider.Turn(role, text));
        while (history.size() > 12) history.remove(0);
    }

    /** Called only after the actual search callback; keeps the same session alive. */
    void continueAfterSearch(String message) {
        if (!busy || closed) return;
        remember("tool", message);
        hadAnswer = true;
        speakThenListen(generation, message);
    }

    private void endWith(String message) {
        TextView old = status;
        Runnable ended = sessionEnded;
        cancel();
        if (old != null) old.setText(message);
        if (ended != null) {
            android.util.Log.i("VisionHUD", "Assistant session ended");
            ended.run();
        }
    }

    private void speakThenListen(int session, String message) {
        if (!valid(session)) return;
        stopCapture();
        stopInterruptionCapture();
        status.setText(message);
        face.setState("speaking");
        if (speechFallback != null) main.removeCallbacks(speechFallback);
        final int token = ++utterance;
        final String id = "assistant-" + session + "-" + token;
        Runnable next = () -> {
            if (!valid(session) || utterance != token) return;
            utterance++;
            if (speechFallback != null) main.removeCallbacks(speechFallback);
            speechFallback = null;
            stopInterruptionCapture();
            if (tts != null) tts.stop();
            main.postDelayed(() -> { if (valid(session)) startCapture(session); }, 250);
        };
        if (!speechReady || tts == null) {
            speechFallback = next; main.postDelayed(next, 800); return;
        }
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String value) {
                if (id.equals(value)) main.post(() -> {
                    if (valid(session) && utterance == token && knowledgeAllowed)
                        startInterruptionCapture(session, token, spokenText(message));
                });
            }
            @Override public void onDone(String value) { if (id.equals(value)) main.post(next); }
            @Override public void onError(String value) { if (id.equals(value)) main.post(next); }
        });
        speechFallback = next;
        main.postDelayed(next, 20000);
        if (tts.speak(spokenText(message), TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR)
            main.post(next);
    }

    // Experimental parked-only barge-in. The second recognizer can only
    // stop speech; its results are never sent to Gemma or used as app commands.
    private void stopInterruptionCapture() {
        if (interruptionRetry != null) main.removeCallbacks(interruptionRetry);
        interruptionRetry = null;
        SpeechRecognizer old = interruptionRecognizer;
        interruptionRecognizer = null;
        if (old != null) {
            old.cancel();
            old.destroy();
        }
    }

    private boolean interruptionActive(int session, int token) {
        return knowledgeAllowed && valid(session) && utterance == token
                && speechFallback != null;
    }

    private static String speechWords(String text) {
        return text.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    static boolean isInterruption(String heard, String spoken) {
        String words = speechWords(heard);
        if (!words.matches("(stopp?|moment|warte|warte kurz|hör auf|halte kurz an|unterbrich dich)"))
            return false;
        // Reject words that are also in the current TTS output.
        return !(" " + speechWords(spoken) + " ").contains(" " + words + " ");
    }

    private void retryInterruption(int session, int token, String spoken) {
        if (!interruptionActive(session, token) || interruptionRetry != null) return;
        interruptionRetry = () -> {
            interruptionRetry = null;
            startInterruptionCapture(session, token, spoken);
        };
        main.postDelayed(interruptionRetry, 500);
    }

    @SuppressWarnings("MissingPermission")
    private void startInterruptionCapture(int session, int token, String spoken) {
        if (!interruptionActive(session, token) || interruptionRecognizer != null
                || android.os.Build.VERSION.SDK_INT < 31
                || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return;
        try {
            SpeechRecognizer active = SpeechRecognizer.createOnDeviceSpeechRecognizer(context);
            interruptionRecognizer = active;
            active.setRecognitionListener(new RecognitionListener() {
                private boolean current() {
                    return interruptionRecognizer == active && interruptionActive(session, token);
                }
                private boolean handle(Bundle b) {
                    if (!current() || !isInterruption(first(b), spoken)) return false;
                    android.util.Log.i("VisionHUD", "Assistant voice interruption");
                    interruptSpeech();
                    return true;
                }
                @Override public void onReadyForSpeech(Bundle p) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onPartialResults(Bundle b) { handle(b); }
                @Override public void onResults(Bundle b) {
                    if (!current() || handle(b)) return;
                    stopInterruptionCapture();
                    retryInterruption(session, token, spoken);
                }
                @Override public void onError(int error) {
                    if (!current()) return;
                    stopInterruptionCapture();
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        retryInterruption(session, token, spoken);
                    else android.util.Log.w("VisionHUD", "Voice interruption unavailable, error=" + error);
                }
                @Override public void onEvent(int type, Bundle b) {}
            });
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            active.startListening(intent);
        } catch (RuntimeException error) {
            stopInterruptionCapture();
            android.util.Log.w("VisionHUD", "Voice interruption unavailable", error);
        }
    }

    void interruptSpeech() {
        if (!knowledgeAllowed || !busy || speechFallback == null) return;
        utterance++;
        main.removeCallbacks(speechFallback);
        speechFallback = null;
        stopInterruptionCapture();
        if (tts != null) tts.stop();
        final int session = generation;
        main.postDelayed(() -> { if (valid(session)) startCapture(session); }, 200);
    }

    private void startCapture(int session) {
        if (!valid(session)) return;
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
                private boolean speechStarted;
                private boolean current() { return valid(session) && token == capture; }
                @Override public void onReadyForSpeech(Bundle p) {
                    if (current()) {
                        face.setState("listening");
                        status.setText("Ich höre zu …");
                        android.util.Log.i("VisionHUD", "Assistant STT ready");
                    }
                }
                @Override public void onBeginningOfSpeech() {
                    if (current()) {
                        speechStarted = true;
                        android.util.Log.i("VisionHUD", "Assistant STT speech started");
                    }
                }
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {
                    if (current()) { face.setState("thinking"); status.setText("Ich werte deine Aussage aus …"); }
                }
                @Override public void onError(int error) {
                    if (!current()) return;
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
                        if (knowledgeAllowed && hadAnswer
                                && (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || !speechStarted)) {
                            if (awaitingFollowup) {
                                endWith("Sprachsitzung beendet.");
                            } else {
                                awaitingFollowup = true;
                                speakThenListen(session, "Gibt es noch etwas?");
                            }
                            return;
                        }
                        if (knowledgeAllowed && awaitingFollowup) {
                            endWith("Sprachsitzung beendet.");
                            return;
                        }
                        if (++silenceCount >= (knowledgeAllowed ? 2 : 3)) {
                            endWith(knowledgeAllowed ? "Sprachsitzung beendet." :
                                    "Sprachsitzung pausiert. Mikrofon erneut antippen oder Ziel eingeben."); return;
                        }
                        speakThenListen(session, knowledgeAllowed
                                ? "Ich habe dich nicht verstanden. Bitte wiederhole deine Frage."
                                : "Ich habe dich nicht verstanden. Bitte wiederhole dein Ziel.");
                    } else {
                        endWith("Spracherkennung nicht verfügbar. Bitte gib dein Ziel ein.");
                    }
                }
                @Override public void onPartialResults(Bundle b) {
                    if (current() && !first(b).isEmpty()) {
                        speechStarted = true;
                        status.setText(first(b));
                    }
                }
                @Override public void onResults(Bundle b) {
                    if (!current()) return;
                    String heard = first(b);
                    if (heard.isEmpty() || heard.length() > 1000) { onError(SpeechRecognizer.ERROR_NO_MATCH); return; }
                    stopCapture();
                    awaitingFollowup = false;
                    microphoneRetries = 0;
                    android.util.Log.i("VisionHUD", "Assistant STT result received, length=" + heard.length());
                    face.setState("thinking"); status.setText("Verstanden: " + heard);
                    if (localSetting != null) {
                        String normalized = heard.toLowerCase(Locale.GERMAN).replaceAll("[.!?]+$", "").trim();
                        if (normalized.equals("abbrechen") || normalized.equals("stopp")
                                || normalized.equals("beenden") || normalized.equals("danke das war alles")
                                || normalized.matches("nein(,? danke)?|das war alles|nichts mehr")) {
                            endWith("Abgebrochen.");
                            return;
                        }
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
                    AiProvider.Request request = new AiProvider.Request(heard, history, knowledgeAllowed);
                    remember("user", heard);
                    worker.submit(() -> {
                        try {
                            AiProvider.Reply reply = provider.respond(request);
                            android.util.Log.i("VisionHUD", "Assistant AI action=" + reply.action);
                            main.post(() -> {
                                if (!valid(session)) return;
                                if (knowledgeAllowed && reply.action == AiProvider.Action.CLARIFY) {
                                    if (++silenceCount >= 2) {
                                        endWith("Sprachsitzung beendet.");
                                        return;
                                    }
                                } else silenceCount = 0;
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
                                        hadAnswer = true;
                                        speakThenListen(session, reply.message);
                                        break;
                                    case CLARIFY:
                                        speakThenListen(session, reply.message);
                                        break;
                                    case CANCEL:
                                        endWith(reply.message);
                                        break;
                                }
                            });
                        } catch (Exception | LinkageError e) {
                            android.util.Log.e("VisionHUD", "Assistant inference failed", e);
                            main.post(() -> {
                                if (valid(session)) {
                                    if (e instanceof java.io.FileNotFoundException)
                                        endWith("Gemma-Modell fehlt. Bitte Modell installieren oder Ziel manuell eingeben.");
                                    else endWith("Lokale KI nicht verfügbar. Bitte erneut versuchen oder Ziel manuell eingeben.");
                                }
                            });
                        }
                    });
                }
                @Override public void onEvent(int t, Bundle b) {}
            });
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            if (localRecognition) intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            recognizer.startListening(intent);
        } catch (RuntimeException e) {
            android.util.Log.e("VisionHUD", "Assistant microphone failed", e);
            endWith("Das Mikrofon konnte nicht gestartet werden. Bitte gib dein Ziel ein.");
        }
    }

    // Keep digits in the display; use natural German year pronunciation in TTS.
    static String spokenText(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(?<![\\p{L}\\d.,])(?:1[1-9]\\d{2})(?![\\p{L}\\d]|[.,]\\d)").matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            int value = Integer.parseInt(m.group());
            // Four-digit values in this historical range are pronounced as hundreds.
            // German TTS reads the remaining two digits as a separate number.
            String[] small = {"", "ein", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun",
                    "zehn", "elf", "zwölf", "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn", "neunzehn"};
            String[] tens = {"", "", "zwanzig", "dreißig", "vierzig", "fünfzig", "sechzig", "siebzig", "achtzig", "neunzig"};
            int tail = value % 100;
            String suffix = tail < 20 ? (tail == 1 ? "eins" : small[tail])
                    : (tail % 10 == 0 ? "" : small[tail % 10] + "und") + tens[tail / 10];
            m.appendReplacement(out, small[value / 100] + "hundert" + suffix);
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String first(Bundle b) {
        ArrayList<String> values = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return values == null || values.isEmpty() || values.get(0) == null ? "" : values.get(0).trim();
    }
}
