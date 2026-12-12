/*
 * Copyright (c) 2026 Mahdi Hammouda. All rights reserved.
 * This VisionHUD source code is the property of Mahdi Hammouda.
 */
package com.hammouda.visionhud;

import android.content.Context;
import android.location.Location;
import android.media.AudioAttributes;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import com.here.sdk.core.GeoCoordinates;
import com.here.sdk.core.LanguageCode;
import com.here.sdk.routing.Maneuver;
import com.here.sdk.routing.Route;
import com.here.sdk.routing.Section;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Experimental route-preview speech for passenger observation; not a validated
 * navigation engine. Uses live GPS, but is deliberately silent on ambiguous
 * geometry, uncertain fixes, or route deviation. No automatic rerouting.
 */
final class VoiceGuidanceManager {
    private static final double METERS = 111195.0;
    private static final long MAX_FIX_AGE_MS = 3000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private boolean ready, enabled = true, closed;
    private final List<Segment> segments = new ArrayList<>();
    private final List<Instruction> instructions = new ArrayList<>();
    private int next;
    private double progress = Double.NaN;
    private long previousFix, lastSpeech;
    private int confirmed;
    private boolean spoken;

    VoiceGuidanceManager(Context context) {
        tts = new TextToSpeech(context.getApplicationContext(), status -> main.post(() -> {
            if (closed || tts == null || status != TextToSpeech.SUCCESS) return;
            int language = tts.setLanguage(Locale.GERMANY);
            ready = language != TextToSpeech.LANG_MISSING_DATA
                    && language != TextToSpeech.LANG_NOT_SUPPORTED;
            if (ready) {
                tts.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            } else {
                android.util.Log.w("VisionHUD", "German TTS voice unavailable");
            }
        }));
    }

    private static final class Segment {
        final GeoCoordinates a, b;
        final double start, length;
        Segment(GeoCoordinates a, GeoCoordinates b, double start, double length) {
            this.a = a; this.b = b; this.start = start; this.length = length;
        }
    }

    private static final class Instruction {
        final double at;
        final String text;
        final boolean arrival;
        final String action;
        int phase;
        Instruction(double at, String text, boolean arrival, String action) {
            this.at = at; this.text = text; this.arrival = arrival; this.action = action;
        }
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) suspend();
    }

    void setRoute(Route route) {
        clearRoute();
        if (route == null) return;
        try {
            if (route.getLanguage() != LanguageCode.DE_DE) return;
            double offset = 0;
            for (Section section : route.getSections()) {
                List<GeoCoordinates> points = section.getGeometry().vertices;
                if (points.size() < 2) { clearRoute(); return; }
                double[] distances = new double[points.size()];
                distances[0] = offset;
                for (int i = 1; i < points.size(); i++) {
                    GeoCoordinates a = points.get(i - 1), b = points.get(i);
                    double length = distance(a.latitude, a.longitude, b.latitude, b.longitude);
                    if (length > 0.1) segments.add(new Segment(a, b, offset, length));
                    offset += length;
                    distances[i] = offset;
                }
                for (Maneuver maneuver : section.getManeuvers()) {
                    String action = maneuver.getAction().name();
                    if ("DEPART".equals(action) || "CONTINUE_ON".equals(action)) continue;
                    int index = maneuver.getOffset();
                    String text = maneuver.getText();
                    if (index < 0 || index >= distances.length || text == null || text.trim().isEmpty()) continue;
                    instructions.add(new Instruction(distances[index], text.trim(), "ARRIVE".equals(action), action));
                }
            }
            instructions.sort((a,b) -> Double.compare(a.at,b.at));
        } catch (RuntimeException | LinkageError error) {
            clearRoute();
            android.util.Log.w("VisionHUD", "Route instructions unavailable", error);
        }
    }

    static double distance(double latA, double lonA, double latB, double lonB) {
        return Math.hypot((latB-latA)*METERS,
                (lonB-lonA)*METERS*Math.cos(Math.toRadians((latA+latB)/2)));
    }

    private double match(Location fix) {
        double lat = fix.getLatitude(), lon = fix.getLongitude();
        double scale = METERS * Math.cos(Math.toRadians(lat));
        double best = Double.POSITIVE_INFINITY, at = Double.NaN;
        double ambiguity = Math.max(4, fix.getAccuracy());
        List<double[]> candidates = new ArrayList<>();
        for (Segment s : segments) {
            double ax=(s.a.longitude-lon)*scale, ay=(s.a.latitude-lat)*METERS;
            double bx=(s.b.longitude-lon)*scale, by=(s.b.latitude-lat)*METERS;
            double dx=bx-ax, dy=by-ay, squared=dx*dx+dy*dy;
            if (squared < 0.01) continue;
            double t=Math.max(0, Math.min(1,-(ax*dx+ay*dy)/squared));
            double error=Math.hypot(ax+t*dx,ay+t*dy);
            if (error > Math.max(8, fix.getAccuracy()+3)) continue;
            if (fix.getSpeed() > 2f && fix.hasBearing()) {
                double heading=(Math.toDegrees(Math.atan2(dx,dy))+360)%360;
                double diff=Math.abs((heading-fix.getBearing()+540)%360-180);
                if (diff > 65) continue;
            }
            double pos=s.start+t*s.length;
            candidates.add(new double[]{error,pos});
            if (error < best) { best=error; at=pos; }
        }
        if (!Double.isFinite(at)) return Double.NaN;
        for (double[] c : candidates) {
            if (c[0] <= best+ambiguity && Math.abs(c[1]-at)>35) return Double.NaN;
        }
        return at;
    }

    // Read-only route preview, independent of whether turn announcements are enabled.
    double remainingFraction(Location fix) {
        if (closed || segments.isEmpty() || fix == null || !fix.hasAccuracy()
                || !Float.isFinite(fix.getAccuracy()) || fix.getAccuracy() <= 0
                || fix.getAccuracy() > 15 || !fix.hasSpeed()) return Double.NaN;
        long age = (SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos()) / 1000000L;
        if (age < 0 || age > MAX_FIX_AGE_MS) return Double.NaN;
        double at = match(fix);
        Segment last = segments.get(segments.size() - 1);
        double total = last.start + last.length;
        if (!Double.isFinite(at) || total <= 0) return Double.NaN;
        return Math.max(0, Math.min(1, (total - at) / total));
    }

    String nextManeuverPreview(Location fix) {
        double fraction = remainingFraction(fix);
        if (!Double.isFinite(fraction) || segments.isEmpty()) return "Manöver · GPS wird geprüft";
        Segment last = segments.get(segments.size() - 1);
        double at = (last.start + last.length) * (1 - fraction);
        for (Instruction instruction : instructions) {
            if (instruction.at < at - 5) continue;
            String action = instruction.action;
            String arrow = action.contains("ROUNDABOUT") ? "⟳" : action.contains("LEFT") ? "↰" : action.contains("RIGHT") ? "↱" : instruction.arrival ? "◎" : "↑";
            double meters = Math.max(0, instruction.at - at);
            String distance = meters >= 1000 ? String.format(Locale.GERMANY, "%.1f km", meters / 1000) : Math.round(meters / 10) * 10 + " m";
            return arrow + "  " + distance + "\n" + instruction.text;
        }
        return "Ziel in der Nähe";
    }

    void onLocation(Location fix) {
        if (!enabled || !ready || closed || instructions.isEmpty() || next >= instructions.size()) return;
        long age=(SystemClock.elapsedRealtimeNanos()-fix.getElapsedRealtimeNanos())/1000000L;
        if (age<0 || age>MAX_FIX_AGE_MS || !fix.hasAccuracy() || !Float.isFinite(fix.getAccuracy())
                || fix.getAccuracy()<=0 || fix.getAccuracy()>10 || !fix.hasSpeed()
                || !Float.isFinite(fix.getSpeed()) || fix.getSpeed()<0
                || (fix.getSpeed()>2 && !fix.hasBearing())) { suspend(); return; }
        double at=match(fix);
        if (!Double.isFinite(at)) { suspend(); return; }
        long now=fix.getElapsedRealtimeNanos()/1000000L;
        if (previousFix != 0 && now <= previousFix) return;
        if (Double.isFinite(progress) && previousFix != 0) {
            double dt=(now-previousFix)/1000.0;
            if (dt>4 || at<progress-15 || at-progress>Math.max(30,fix.getSpeed()*dt+25)) {
                suspend(); return;
            }
        }
        progress=at;
        previousFix=now;
        if (++confirmed<2) return;
        while (next<instructions.size() && instructions.get(next).at < at-15) next++;
        if (next>=instructions.size()) return;
        Instruction instruction=instructions.get(next);
        double remaining=instruction.at-at;
        if (instruction.arrival) {
            if (Math.abs(remaining)<=15 && fix.getSpeed()<2 && instruction.phase==0) {
                if (speak("Sie haben Ihr Ziel erreicht.")) { instruction.phase=2; next++; }
            }
            return;
        }
        // Two advance notices at most; no last-second command when already at the turn.
        double early=Math.max(120,Math.min(800,fix.getSpeed()*22));
        double near=Math.max(45,Math.min(180,fix.getSpeed()*8));
        if (remaining<20 || fix.getSpeed()<0.5) return;
        int phase=remaining<=near?2:remaining<=early?1:0;
        if (phase<=instruction.phase) return;
        int meters=(int)Math.max(20,Math.round(remaining/10)*10);
        if (speak("In etwa "+meters+" Metern: "+instruction.text)) instruction.phase=phase;
    }

    // Explicit, stationary playback only; does not inject synthetic fixes into live matching.
    boolean speakPreview(String text) {
        return enabled && ready && !closed && speak("Vorschau: " + text);
    }

    // One-shot status speech, not a turn-by-turn instruction.
    boolean speakPositionStatus(String text) {
        return enabled && ready && !closed && speak(text);
    }

    private boolean speak(String text) {
        long now=SystemClock.elapsedRealtime();
        if (spoken && now-lastSpeech<5000) return false;
        if (tts.isSpeaking()) return false;
        if (tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,"visionhud-"+now)!=TextToSpeech.SUCCESS) return false;
        spoken=true; lastSpeech=now;
        return true;
    }

    void suspend() {
        if (tts!=null) tts.stop();
        progress=Double.NaN; previousFix=0; confirmed=0;
    }

    void clearRoute() {
        suspend();
        segments.clear(); instructions.clear(); next=0; spoken=false; lastSpeech=0;
    }

    void close() {
        closed=true; ready=false; clearRoute();
        if (tts!=null) { tts.shutdown(); tts=null; }
    }
}
