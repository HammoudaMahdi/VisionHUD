package com.hammouda.visionhud;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.here.sdk.core.GeoCoordinates;
import com.here.sdk.core.GeoOrientationUpdate;
import com.here.sdk.core.LanguageCode;
import com.here.sdk.core.engine.SDKNativeEngine;
import com.here.sdk.mapview.*;
import com.here.sdk.routing.*;
import java.util.Arrays;
import java.util.Locale;

/** Isolated, stationary demonstration. Never writes device GPS or live navigation state. */
public final class HudRouteDemoActivity extends AppCompatActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean threeD, mirrored, resumed, playing, destroyed, sceneReady;
    private double at, metersPerSecond;
    private int rate = 1;
    private long previousTick;
    private RoutingEngine engine;
    private MapView map;
    private LocationIndicator marker;
    private Hud3dDemoView renderer;
    private HudRoutePreview geometry;
    private Route route;
    private TextView status, speed, maneuver, summary;
    private Button play, restart, rateButton, assistantButton;
    private LinearLayout assistantPanel;
    private AssistantFaceView assistantFace;
    private boolean assistantVisible;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!resumed || !playing || destroyed || geometry == null) return;
            long now = SystemClock.elapsedRealtime();
            double elapsed = Math.min(.25, Math.max(0, now - previousTick) / 1000.0);
            previousTick = now;
            at = Math.min(geometry.length, at + metersPerSecond * rate * elapsed);
            if (at >= geometry.length) playing = false;
            drawFrame();
            if (playing) handler.postDelayed(this, 50);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        threeD = getIntent().getBooleanExtra("3d", false);
        mirrored = getIntent().getBooleanExtra("mirror", false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(10), dp(6), dp(10), dp(6));
        root.setKeepScreenOn(true);
        TextView banner = text("VISIONHUD  /  DEMO · NUR IM STAND", 16, 0xff8fe9ff);
        root.addView(banner, new LinearLayout.LayoutParams(-1, -2));
        status = text("München · Beispielroute Richtung BMW Welt", 13, Color.WHITE);
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));

        if (threeD) {
            renderer = new Hud3dDemoView(this, mirrored, true);
            renderer.setEmbeddedPreview(true);
            renderer.setRouteDemoPlayback(true);
            renderer.setPreviewStatus("HERE-Route wird berechnet …");
            root.addView(renderer, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            LinearLayout display = new LinearLayout(this);
            display.setOrientation(LinearLayout.HORIZONTAL);
            display.setScaleX(mirrored ? -1f : 1f);
            MapViewOptions options = new MapViewOptions();
            options.renderMode = MapRenderMode.TEXTURE;
            map = new MapView(this, options);
            display.addView(map, new LinearLayout.LayoutParams(0, -1, 4));
            LinearLayout side = new LinearLayout(this);
            side.setOrientation(LinearLayout.VERTICAL);
            side.setGravity(Gravity.CENTER);
            speed = text("—", 72, Color.WHITE);
            speed.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
            speed.setIncludeFontPadding(false);
            speed.setMaxLines(1);
            side.addView(speed, new LinearLayout.LayoutParams(-1, -2));
            side.addView(text("km/h · simuliert", 14, 0xff8fe9ff));
            maneuver = text("HERE-Route wird berechnet …", 16, Color.WHITE);
            side.addView(maneuver, new LinearLayout.LayoutParams(-1, -2));
            // Same HUD-row placement as the live assistant: between map and speed.
            // Presentation only; never opens the microphone or a live assistant session.
            assistantPanel = new LinearLayout(this);
            assistantPanel.setOrientation(LinearLayout.VERTICAL);
            assistantPanel.setGravity(Gravity.CENTER);
            assistantPanel.setBackgroundColor(Color.BLACK);
            assistantFace = new AssistantFaceView(this);
            assistantPanel.addView(assistantFace, new LinearLayout.LayoutParams(dp(110), dp(95)));
            TextView assistantCaption = text("Wie kann ich helfen?", 12, 0xffc7d2df);
            assistantPanel.addView(assistantCaption, new LinearLayout.LayoutParams(-1, -2));
            assistantPanel.setVisibility(View.GONE);
            display.addView(assistantPanel, new LinearLayout.LayoutParams(dp(130), -1));
            display.addView(side, new LinearLayout.LayoutParams(0, -1, 2));
            root.addView(display, new LinearLayout.LayoutParams(-1, 0, 1));
            summary = text("", 15, Color.WHITE);
            summary.setScaleX(mirrored ? -1f : 1f);
            root.addView(summary, new LinearLayout.LayoutParams(-1, -2));
            map.onCreate(null);
            map.getMapScene().loadScene(getIntent().getBooleanExtra("detail", false)
                    ? MapScheme.NORMAL_NIGHT : MapScheme.LITE_NIGHT, error -> {
                if (destroyed || isFinishing()) return;
                if (error != null) { fail("HERE-Karte nicht verfügbar: " + error.name()); return; }
                sceneReady = true;
                preparePlayback();
            });
        }
        LinearLayout controls = new LinearLayout(this);
        play = button(controls, "Start", () -> {
            if (geometry == null || (!threeD && !sceneReady)) return;
            if (playing) pausePlayback(); else startPlayback();
        });
        restart = button(controls, "Neustart", () -> {
            if (geometry == null || (!threeD && !sceneReady)) return;
            at = 0;
            startPlayback();
        });
        rateButton = button(controls, "1×", () -> {
            rate = rate == 1 ? 4 : 1;
            rateButton.setText(rate + "×");
            if (geometry != null) drawFrame();
        });
        if (!threeD) {
            assistantButton = button(controls, "PA", this::toggleAssistantPreview);
            assistantButton.setContentDescription("Personal Assistant einblenden");
        }
        button(controls, "Ende", this::finish);
        play.setEnabled(false);
        restart.setEnabled(false);
        root.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        requestRoute();
    }

    private void toggleAssistantPreview() {
        if (threeD || assistantPanel == null || destroyed) return;
        assistantVisible = !assistantVisible;
        assistantFace.resetExitAnimation();
        assistantFace.clearAcknowledgement();
        assistantPanel.setVisibility(assistantVisible ? View.VISIBLE : View.GONE);
        assistantButton.setText(assistantVisible ? "PA aus" : "PA");
        assistantButton.setContentDescription(assistantVisible
                ? "Personal Assistant ausblenden" : "Personal Assistant einblenden");
        if (assistantVisible) {
            assistantFace.setState("listening");
            assistantFace.setAlpha(0f);
            assistantFace.animate().alpha(1f).setDuration(180L).start();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value); view.setTextSize(size); view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(4), dp(4), dp(4), dp(4));
        return view;
    }

    private Button button(LinearLayout row, String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title); b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        return b;
    }

    private void requestRoute() {
        try {
            // MainActivity initializes the shared HERE engine before opening this screen.
            if (SDKNativeEngine.getSharedInstance() == null) {
                fail("HERE nicht initialisiert. Bitte Demo erneut aus den Einstellungen öffnen.");
                return;
            }
            engine = new RoutingEngine();
            RoutingOptions options = new RoutingOptions();
            options.textOptions.language = LanguageCode.DE_DE;
            // Public sample endpoints, deliberately independent of the user's location.
            GeoCoordinates start = new GeoCoordinates(48.1374, 11.5755);
            GeoCoordinates end = new GeoCoordinates(48.1768, 11.5562);
            engine.calculateRoute(Arrays.asList(new Waypoint(start), new Waypoint(end)),
                    options, (error, routes) -> {
                if (destroyed || isFinishing()) return;
                if (error != null || routes == null || routes.isEmpty()) {
                    fail("HERE-Route nicht verfügbar" + (error == null ? "" : ": " + error.name()));
                    return;
                }
                try {
                    route = routes.get(0);
                    geometry = new HudRoutePreview(route);
                    if (!geometry.valid()) { geometry = null; fail("Keine nutzbare Routengeometrie"); return; }
                    // Route-average simulated speed, not a measured speed or speed limit.
                    metersPerSecond = geometry.length / Math.max(1, geometry.durationSeconds);
                    preparePlayback();
                } catch (RuntimeException e) { fail("HERE-Routengeometrie konnte nicht geladen werden"); }
            });
        } catch (Exception e) { fail("HERE-Routing konnte nicht gestartet werden"); }
    }

    private void preparePlayback() {
        if (destroyed || geometry == null || (!threeD && !sceneReady) || play == null) return;
        try {
            if (!threeD) {
                MapPolyline line = new MapPolyline(route.getGeometry(),
                        new MapPolyline.SolidRepresentation(
                                new MapMeasureDependentRenderSize(RenderSize.Unit.PIXELS, 11),
                                com.here.sdk.core.Color.valueOf(.21f, .73f, 1f, 1f), LineCap.ROUND));
                map.getMapScene().addMapPolyline(line);
            }
            play.setEnabled(true);
            restart.setEnabled(true);
            if (resumed) startPlayback(); else drawFrame();
        } catch (Exception e) { fail("HERE-Routendarstellung fehlgeschlagen"); }
    }

    private void startPlayback() {
        if (!resumed || destroyed || geometry == null) return;
        if (at >= geometry.length) at = 0;
        playing = true;
        previousTick = SystemClock.elapsedRealtime();
        handler.removeCallbacks(tick);
        drawFrame();
        if (playing) handler.post(tick);
    }

    private void pausePlayback() {
        playing = false;
        handler.removeCallbacks(tick);
        if (!destroyed && geometry != null) drawFrame();
    }

    private void drawFrame() {
        if (geometry == null || destroyed) return;
        boolean arrived = at >= geometry.length;
        // Paused 2D presentation retains its simulated readout for screenshots.
        String simulated = String.valueOf(!arrived && (playing || (!threeD && at > 0))
                ? Math.round(metersPerSecond * 3.6) : 0);
        status.setText((arrived ? "Ziel erreicht" : playing ? "Simulation läuft" : "Simulation pausiert")
                + " · " + rate + "× · kein echtes GPS");
        play.setText(playing ? "Pause" : arrived ? "Start" : "Weiter");
        if (threeD) {
            renderer.setPreviewReadouts(simulated, null);
            renderer.setRoutePreview(geometry, at);
            return;
        }
        if (!sceneReady) return;
        try {
            GeoCoordinates position = geometry.coordinateAt(at);
            double bearing = geometry.bearingAt(at);
            com.here.sdk.core.Location displayPosition = new com.here.sdk.core.Location(position);
            displayPosition.bearingInDegrees = bearing;
            // This local marker is solely a visual object on the demo map.
            if (marker == null) {
                marker = new LocationIndicator();
                marker.setLocationIndicatorStyle(LocationIndicator.IndicatorStyle.NAVIGATION);
                marker.updateLocation(displayPosition);
                marker.enable(map);
            } else marker.updateLocation(displayPosition);
            marker.setActive(true);
            map.getCamera().lookAt(position, new GeoOrientationUpdate(bearing, 0.0),
                    new MapMeasure(MapMeasure.Kind.DISTANCE_IN_METERS, 650));
            speed.setText(simulated);
            HudRoutePreview.Instruction next = geometry.next(at);
            maneuver.setText(arrived ? "Ziel erreicht" : next == null ? "Route folgen"
                    : HudRoutePreview.distanceText(Math.max(0, next.at - at)) + "\n" + next.text);
            double remaining = Math.max(0, geometry.length - at);
            long minutes = Math.round(remaining / Math.max(0.01, metersPerSecond) / 60);
            summary.setText(HudRoutePreview.distanceText(remaining) + "   ·   ca. " + minutes + " min");
        } catch (RuntimeException e) { fail("HERE-Demodarstellung unterbrochen"); }
    }

    private void fail(String message) {
        playing = false;
        handler.removeCallbacks(tick);
        status.setText(message);
        if (renderer != null) renderer.setPreviewStatus(message);
        if (play != null) play.setEnabled(false);
        if (restart != null) restart.setEnabled(false);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (map != null) map.onResume();
        if (geometry != null && play.isEnabled()) drawFrame();
    }

    @Override protected void onPause() {
        resumed = false;
        pausePlayback();
        if (map != null) map.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (marker != null) marker.disable();
        if (map != null) map.onDestroy();
        if (engine != null) engine.dispose();
        super.onDestroy();
    }
}
