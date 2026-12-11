package com.hammouda.visionhud;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Private, opt-in debug bridge. API credentials never enter the APK. */
final class OnlineAssistantProvider implements AiProvider {
    private final AiProvider local;
    private static final String ENDPOINT = "http://127.0.0.1:8765/chat";

    private OnlineAssistantProvider(Context context) {
        local = new GemmaLocalProvider(context);
    }

    static AiProvider create(Context context) {
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(
                    context.getPackageName(), PackageManager.GET_META_DATA);
            if ((info.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && info.metaData != null
                    && info.metaData.getBoolean("visionhud.ONLINE_AI_DEBUG", false))
                return new OnlineAssistantProvider(context);
        } catch (PackageManager.NameNotFoundException e) {
            android.util.Log.w("VisionHUD", "Online AI configuration unavailable", e);
        }
        return new GemmaLocalProvider(context);
    }

    @Override public Reply respond(Request request) throws Exception {
        if (!request.knowledgeAllowed) return local.respond(request);
        HttpURLConnection connection = null;
        try {
            JSONObject body = new JSONObject();
            body.put("transcript", request.transcript);
            JSONArray history = new JSONArray();
            for (int i = Math.max(0, request.history.size() - 6); i < request.history.size(); i++) {
                Turn turn = request.history.get(i);
                if (!"user".equals(turn.role) && !"assistant".equals(turn.role)) continue;
                JSONObject item = new JSONObject();
                item.put("role", turn.role);
                item.put("text", turn.text.substring(0, Math.min(500, turn.text.length())));
                history.put(item);
            }
            body.put("history", history);
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            connection = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(2500);
            connection.setReadTimeout(70000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(data.length);
            try (java.io.OutputStream out = connection.getOutputStream()) { out.write(data); }
            int code = connection.getResponseCode();
            if (code != 200) {
                android.util.Log.w("VisionHUD", "Online AI HTTP " + code);
                return unavailable();
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (bytes.size() + count > 8192) return unavailable();
                    bytes.write(buffer, 0, count);
                }
            }
            Object value = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8)).opt("answer");
            if (!(value instanceof String)) return unavailable();
            String answer = ((String) value).trim();
            if (answer.isEmpty() || answer.length() > 500) return unavailable();
            android.util.Log.i("VisionHUD", "Online AI answer received");
            return new Reply(Action.ANSWER, "", answer);
        } catch (Exception e) {
            android.util.Log.w("VisionHUD", "Online AI unavailable: " + e.getClass().getSimpleName());
            return unavailable();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static Reply unavailable() {
        return new Reply(Action.CLARIFY, "", "Die Online-KI ist gerade nicht erreichbar. Lokale Navigationsbefehle bleiben verfügbar.");
    }
}
