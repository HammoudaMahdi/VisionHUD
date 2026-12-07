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
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean speechReady, busy, closed, knowledgeAllowed;
    private int generation, capture, silenceCount, utterance;
    private AssistantFaceView face;
    private TextView status;
    private Consumer<String> result;
    private Runnable speechFallback;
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
        generation++; busy = false; stopCapture();
        if (speechFallback != null) main.removeCallbacks(speechFallback);
        speechFallback = null;
        if (tts != null) tts.stop();
        if (face != null) face.setState("idle");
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
        busy = true; silenceCount = 0;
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
            if (tts != null) tts.stop();
            startCapture(session);
        };
        if (!speechReady || tts == null) {
            speechFallback = next; main.postDelayed(next, 800); return;
        }
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String value) {}
            @Override public void onDone(String value) { if (id.equals(value)) main.post(next); }
            @Override public void onError(String value) { if (id.equals(value)) main.post(next); }
        });
        speechFallback = next;
        main.postDelayed(next, 20000);
        if (tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR)
            main.post(next);
    }

    private void startCapture(int session) {
        if (!valid(session)) return;
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            endWith("Spracherkennung nicht verfügbar. Bitte gib dein Ziel ein."); return;
        }
        stopCapture();
        final int token = capture;
        face.setState("listening"); status.setText("Ich höre zu …");
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context);
            recognizer.setRecognitionListener(new RecognitionListener() {
                private boolean current() { return valid(session) && token == capture; }
                @Override public void onReadyForSpeech(Bundle p) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {
                    if (current()) { face.setState("thinking"); status.setText("Ich werte deine Aussage aus …"); }
                }
                @Override public void onError(int error) {
                    if (!current()) return;
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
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
                    if (current() && !first(b).isEmpty()) status.setText(first(b));
                }
                @Override public void onResults(Bundle b) {
                    if (!current()) return;
                    String heard = first(b);
                    if (heard.isEmpty() || heard.length() > 1000) { onError(SpeechRecognizer.ERROR_NO_MATCH); return; }
                    stopCapture();
                    face.setState("thinking"); status.setText("Verstanden: " + heard);
                    if (localSetting != null) {
                        String normalized = heard.toLowerCase(Locale.GERMAN).replaceAll("[.!?]+$", "").trim();
                        if (normalized.equals("abbrechen") || normalized.equals("stopp")
                                || normalized.equals("beenden") || normalized.equals("danke das war alles")) {
                            endWith("Abgebrochen.");
                            return;
                        }
                        String confirmation = localSetting.apply(heard);
                        if (confirmation != null) {
                            silenceCount = 0;
                            remember("user", heard);
                            remember("assistant", confirmation);
                            speakThenListen(session, confirmation);
                            return;
                        }
                    }
                    AiProvider.Request request = new AiProvider.Request(heard, history, knowledgeAllowed);
                    remember("user", heard);
                    worker.submit(() -> {
                        try {
                            AiProvider.Reply reply = provider.respond(request);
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
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            recognizer.startListening(intent);
        } catch (RuntimeException e) {
            android.util.Log.e("VisionHUD", "Assistant microphone failed", e);
            endWith("Das Mikrofon konnte nicht gestartet werden. Bitte gib dein Ziel ein.");
        }
    }

    private static String first(Bundle b) {
        ArrayList<String> values = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return values == null || values.isEmpty() || values.get(0) == null ? "" : values.get(0).trim();
    }
}
