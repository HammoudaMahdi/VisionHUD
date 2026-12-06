package com.hammouda.visionhud;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.widget.TextView;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class PersonalAssistant {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SpeechRecognizer recognizer;
    private android.speech.tts.TextToSpeech tts;
    private boolean speechReady;
    private int generation;
    private boolean busy, closed;
    PersonalAssistant(Context context) {
        this.context = context;
        tts = new android.speech.tts.TextToSpeech(context.getApplicationContext(), status -> main.post(() -> {
            if (closed || tts == null || status != android.speech.tts.TextToSpeech.SUCCESS) return;
            int language = tts.setLanguage(java.util.Locale.GERMANY);
            speechReady = language >= android.speech.tts.TextToSpeech.LANG_AVAILABLE;
        }));
    }
    private void speak(String text, AssistantFaceView face) {
        if (!speechReady || tts == null || closed) return;
        int session = generation;
        String id = "assistant-" + session;
        tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
            @Override public void onStart(String utterance) {
                main.post(() -> { if (generation == session && !closed) face.setState("speaking"); });
            }
            @Override public void onDone(String utterance) { finish(); }
            @Override public void onError(String utterance) { finish(); }
            private void finish() {
                main.post(() -> { if (generation == session && !closed) face.setState("idle"); });
            }
        });
        tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, id);
    }
    private void report(String message, AssistantFaceView face, TextView status) {
        cancel();
        face.setState("idle");
        status.setText(message);
        speak(message, face);
    }

    private static final class BackendException extends java.io.IOException {
        BackendException(String message) { super(message); }
    }

    private static String errorMessage(String code) {
        switch (code) {
            case "provider_auth": return "Der KI-Zugang konnte nicht authentifiziert werden.";
            case "provider_access": return "Der KI-Anbieter hat den Zugriff verweigert.";
            case "provider_billing": return "Der KI-Anbieter meldet ein Zahlungsproblem.";
            case "provider_limit": return "Das Anfragelimit der KI wurde erreicht.";
            case "provider_model": return "Das ausgewählte KI-Modell ist nicht verfügbar.";
            case "provider_request": return "Der KI-Anbieter hat die Anfrage abgelehnt.";
            case "provider_network": return "Der KI-Server kann den KI-Anbieter nicht erreichen.";
            case "provider_response": return "Die KI hat keine gültige Antwort geliefert.";
            default: return "Der KI-Server hat einen Fehler gemeldet.";
        }
    }

    boolean isBusy() { return busy; }
    void cancel() {
        generation++;
        busy = false;
        if (tts != null) tts.stop();
        if (recognizer != null) {
            recognizer.cancel();
            recognizer.destroy();
            recognizer = null;
        }
    }
    void close() {
        closed = true; cancel(); worker.shutdownNow();
        if (tts != null) { tts.shutdown(); tts = null; }
    }

    void listen(AssistantFaceView face, TextView status, Consumer<String> result) {
        cancel();
        if (closed) return;
        int session = generation;
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            report("Spracherkennung nicht verfügbar.", face, status);
            return;
        }
        busy = true;
        face.setState("listening");
        status.setText("Ich höre zu …");
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context);
            recognizer.setRecognitionListener(new RecognitionListener() {
                private boolean valid() { return !closed && generation == session && busy; }
                @Override public void onReadyForSpeech(Bundle p) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {
                    if (valid()) { face.setState("thinking"); status.setText("Ich werte deine Aussage aus …"); }
                }
                @Override public void onError(int error) {
                    if (!valid()) return;
                    report("Ich habe dich nicht verstanden. Bitte versuche es erneut.", face, status);
                }
                @Override public void onPartialResults(Bundle b) {
                    if (!valid()) return;
                    String heard = first(b);
                    if (!heard.isEmpty()) status.setText(heard);
                }
                @Override public void onResults(Bundle b) {
                    if (!valid()) return;
                    String heard = first(b);
                    if (heard.isEmpty()) { onError(SpeechRecognizer.ERROR_NO_MATCH); return; }
                    if (heard.length() > 1000) { onError(SpeechRecognizer.ERROR_NO_MATCH); return; }
                    face.setState("thinking"); status.setText("Verstanden: " + heard);
                    worker.submit(() -> {
                        try {
                            JSONObject response = extract(heard);
                            main.post(() -> {
                                if (!valid()) return;
                                cancel(); face.setState("idle");
                                String kind = response.optString("status");
                                String query = response.optString("query").trim();
                                if ("destination".equals(kind) && !query.isEmpty() && query.length() <= 250) {
                                    status.setText("Verstanden: " + query);
                                    result.accept(query);
                                    speak("Verstanden. " + query, face);
                                } else if ("clarify".equals(kind)) {
                                    status.setText("Welches Ziel meinst du? Bitte nenne es eindeutig.");
                                    speak("Welches Ziel meinst du?", face);
                                } else {
                                    status.setText("Kein Ziel erkannt. Keine Suche gestartet.");
                                    speak("Ich habe kein Ziel erkannt.", face);
                                }
                            });
                        } catch (Exception e) {
                            main.post(() -> {
                                if (!valid()) return;
                                String message = e instanceof BackendException ? e.getMessage()
                                        : e instanceof java.net.SocketTimeoutException
                                        ? "Der KI-Server antwortet nicht rechtzeitig."
                                        : e instanceof org.json.JSONException
                                        ? "Der KI-Server hat keine gültige Antwort geliefert."
                                        : "Ich kann den KI-Server nicht erreichen.";
                                android.util.Log.w("VisionHUD", "Assistant request failed: " + e.getClass().getSimpleName());
                                report(message + " Bitte versuche es erneut oder gib dein Ziel ein.", face, status);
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
            report("Das Mikrofon konnte nicht gestartet werden.", face, status);
        }
    }
    private static String first(Bundle b) {
        ArrayList<String> values = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return values == null || values.isEmpty() || values.get(0) == null ? "" : values.get(0).trim();
    }
    private JSONObject extract(String transcript) throws Exception {
        ApplicationInfo info = context.getApplicationInfo();
        if ((info.flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0)
            throw new IllegalStateException("Private development backend only");
        URL url = new URL("http://127.0.0.1:8765/extract");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setRequestMethod("POST");
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(5000);
        c.setReadTimeout(30000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type","application/json; charset=utf-8");
        try {
            byte[] data = new JSONObject().put("transcript", transcript).toString().getBytes(StandardCharsets.UTF_8);
            try (java.io.OutputStream out = c.getOutputStream()) { out.write(data); }
            int httpStatus = c.getResponseCode();
            if (httpStatus != 200) {
                try (InputStream in = c.getErrorStream()) {
                    if (in == null) throw new BackendException("Der KI-Server hat einen Fehler gemeldet.");
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buffer = new byte[1024];
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        if (bytes.size() + n > 8192) break;
                        bytes.write(buffer, 0, n);
                    }
                    JSONObject error = new JSONObject(bytes.toString("UTF-8"));
                    throw new BackendException(errorMessage(error.optString("error")));
                }
            }
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[1024]; int n;
                while ((n = in.read(buffer)) != -1) {
                    if (bytes.size()+n > 8192) throw new java.io.IOException("Response too large");
                    bytes.write(buffer,0,n);
                }
                JSONObject result = new JSONObject(bytes.toString("UTF-8"));
                if (!result.has("status") || !result.has("query")) throw new java.io.IOException("Invalid response");
                return result;
            }
        } finally { c.disconnect(); }
    }
}
