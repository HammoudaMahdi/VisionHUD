package com.hammouda.visionhud;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.*;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.here.sdk.core.GeoCoordinates;
import com.here.sdk.core.LanguageCode;
import com.here.sdk.core.engine.SDKNativeEngine;
import com.here.sdk.routing.*;
import java.util.Arrays;

/** Isolated, stationary demonstration. Never writes device GPS or live navigation state. */
public final class HudRouteDemoActivity extends AppCompatActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean threeD, mirrored, resumed, playing, destroyed;
    private double at, metersPerSecond;
    private int rate = 1;
    private long previousTick;
    private RoutingEngine engine;
    private StaticMapPreview staticMap;
    private TextView limit;
    private Hud3dDemoView renderer;
    private HudRoutePreview geometry;
    private Route route;
    private TextView status, speed, maneuver, summary;
    private Button play, restart, rateButton, assistantButton;
    private LinearLayout assistantPanel, demoDisplay, demoNavigationBar;
    private Button mirrorButton;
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
        mirrored = state != null ? state.getBoolean("demoMirror", getIntent().getBooleanExtra("mirror", false))
                : getIntent().getBooleanExtra("mirror", false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(10), dp(6), dp(10), dp(6));
        root.setKeepScreenOn(true);
        if (!threeD) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
                androidx.core.graphics.Insets safe = insets.getInsets(
                        androidx.core.view.WindowInsetsCompat.Type.systemBars()
                        | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                v.setPadding(dp(6) + safe.left, dp(4) + safe.top,
                        dp(6) + safe.right, dp(4) + safe.bottom);
                return insets;
            });
        }
        TextView banner = text("VISIONHUD  /  DEMO · NUR IM STAND", 16, 0xff8fe9ff);
        root.addView(banner, new LinearLayout.LayoutParams(-1, -2));
        status = text(threeD ? "München · Beispielroute Richtung BMW Welt" : "2D · Standbild · Beispieldaten", 13, Color.WHITE);
        if (threeD) root.addView(status, new LinearLayout.LayoutParams(-1, -2));
        else { banner.setTextSize(12); banner.setPadding(0, dp(2), 0, dp(2)); }

        if (threeD) {
            renderer = new Hud3dDemoView(this, mirrored, true);
            renderer.setEmbeddedPreview(true);
            renderer.setRouteDemoPlayback(true);
            renderer.setPreviewStatus("HERE-Route wird berechnet …");
            root.addView(renderer, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            // Reserve a full-width instruction row before allocating the weighted
            // map/speed/assistant area. No maneuver text can be squeezed out by it.
            demoNavigationBar = new LinearLayout(this);
            demoNavigationBar.setOrientation(LinearLayout.HORIZONTAL);
            demoNavigationBar.setGravity(Gravity.CENTER_VERTICAL);
            maneuver = navigationText(18, true);
            summary = navigationText(15, false);
            demoNavigationBar.addView(maneuver, new LinearLayout.LayoutParams(0, -1, 3f));
            demoNavigationBar.addView(summary, new LinearLayout.LayoutParams(0, -1, 2f));
            demoNavigationBar.setScaleX(mirrored ? -1f : 1f);
            root.addView(demoNavigationBar, new LinearLayout.LayoutParams(-1, dp(34)));

            LinearLayout display = new LinearLayout(this);
            demoDisplay = display;
            display.setOrientation(LinearLayout.HORIZONTAL);
            display.setScaleX(mirrored ? -1f : 1f);
            staticMap = new StaticMapPreview(this);
            display.addView(staticMap, new LinearLayout.LayoutParams(0, -1, 5f));
            LinearLayout side = new LinearLayout(this);
            side.setOrientation(LinearLayout.VERTICAL);
            side.setGravity(Gravity.CENTER);
            limit = text("50", 19, Color.BLACK);
            android.graphics.drawable.GradientDrawable sign = new android.graphics.drawable.GradientDrawable();
            sign.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            sign.setColor(Color.WHITE);
            sign.setStroke(dp(4), 0xffe33a43);
            limit.setBackground(sign);
            side.addView(limit, new LinearLayout.LayoutParams(dp(43), dp(43)));
            speed = text("48", 64, Color.WHITE);
            speed.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            speed.setIncludeFontPadding(false);
            speed.setMaxLines(1);
            speed.setAutoSizeTextTypeUniformWithConfiguration(28, 64, 2, android.util.TypedValue.COMPLEX_UNIT_SP);
            side.addView(speed, new LinearLayout.LayoutParams(-1, -2));
            side.addView(text("km/h", 14, 0xff8fe9ff));
            display.addView(side, new LinearLayout.LayoutParams(0, -1, 2f));
            // PA is placed after the speed column, not between map and speed.
            assistantPanel = new LinearLayout(this);
            assistantPanel.setOrientation(LinearLayout.VERTICAL);
            assistantPanel.setGravity(Gravity.CENTER);
            assistantPanel.setBackgroundColor(Color.BLACK);
            assistantFace = new AssistantFaceView(this);
            assistantPanel.addView(assistantFace, new LinearLayout.LayoutParams(dp(100), dp(88)));
            assistantPanel.addView(text("Wie kann ich helfen?", 12, 0xffc7d2df),
                    new LinearLayout.LayoutParams(-1, -2));
            assistantPanel.setVisibility(View.GONE);
            display.addView(assistantPanel, new LinearLayout.LayoutParams(dp(120), -1));
            root.addView(display, new LinearLayout.LayoutParams(-1, 0, 1));

        }
        LinearLayout controls = new LinearLayout(this);
        if (threeD) {
            play = button(controls, "Start", () -> {
                if (geometry == null) return;
                if (playing) pausePlayback(); else startPlayback();
            });
            restart = button(controls, "Neustart", () -> {
                if (geometry == null) return;
                at = 0;
                startPlayback();
            });
            rateButton = button(controls, "1×", () -> {
                rate = rate == 1 ? 4 : 1;
                rateButton.setText(rate + "×");
                if (geometry != null) drawFrame();
            });
            play.setEnabled(false);
            restart.setEnabled(false);
        } else {
            button(controls, "Gerade", () -> setStaticScene(0));
            button(controls, "Links", () -> setStaticScene(1));
            button(controls, "Rechts", () -> setStaticScene(2));
            button(controls, "Kreis", () -> setStaticScene(3));
            button(controls, "Autobahn", () -> setStaticScene(4));
            assistantButton = button(controls, "PA", this::toggleAssistantPreview);
            assistantButton.setContentDescription("Personal Assistant einblenden");
            mirrorButton = button(controls, "Spiegeln", () -> {
                mirrored = !mirrored;
                applyDemoMirror();
            });
            applyDemoMirror();
        }
        button(controls, "Ende", this::finish);
        root.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        if (threeD) requestRoute();
        else {
            androidx.core.view.ViewCompat.requestApplyInsets(root);
            int scene = state == null ? 3 : state.getInt("demoScene", 3);
            setStaticScene(Math.max(0, Math.min(4, scene)));
            if (state != null && state.getBoolean("demoAssistant", false)) toggleAssistantPreview();
        }
    }

    private void applyDemoMirror() {
        if (threeD || demoDisplay == null || mirrorButton == null) return;
        float scale = mirrored ? -1f : 1f;
        demoDisplay.setScaleX(scale);
        if (demoNavigationBar != null) demoNavigationBar.setScaleX(scale);
        mirrorButton.setText(mirrored ? "Spiegel: an" : "Spiegel: aus");
        mirrorButton.setContentDescription(mirrored
                ? "Spiegelung ausschalten" : "Spiegelung einschalten");
        mirrorButton.setSelected(mirrored);
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("demoMirror", mirrored);
        if (!threeD && staticMap != null) {
            outState.putInt("demoScene", staticMap.scene);
            outState.putBoolean("demoAssistant", assistantVisible);
        }
    }

    private void setStaticScene(int scene) {
        staticMap.scene = scene;
        staticMap.invalidate();
        String[] speeds = {"52", "34", "41", "48", "103"};
        String[] limits = {"70", "50", "50", "50", "120"};
        String[] instructions = {"450 m\nGeradeaus", "120 m\nLinks abbiegen",
                "180 m\nRechts abbiegen", "220 m\n2. Ausfahrt", "800 m\nAusfahrt 12"};
        String[] summaries = {"2,4 km · 4 min", "900 m · 2 min", "1,3 km · 3 min",
                "1,6 km · 3 min", "6,8 km · 5 min"};
        speed.setText(speeds[scene]);
        limit.setText(limits[scene]);
        maneuver.setText(instructions[scene].replace("\n", "  ·  "));
        summary.setText(summaries[scene] + "  ·  DEMO");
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

    private TextView navigationText(int maximumSp, boolean primary) {
        TextView v = text("", maximumSp, Color.WHITE);
        v.setSingleLine(true);
        v.setHorizontallyScrolling(false);
        v.setIncludeFontPadding(false);
        v.setPadding(dp(4), 0, dp(4), 0);
        v.setTypeface(primary ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        v.setAutoSizeTextTypeUniformWithConfiguration(9, maximumSp, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        return v;
    }

    private Button button(LinearLayout row, String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title); b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        if (!threeD) {
            b.setMinWidth(0); b.setMinimumWidth(0);
            b.setMinHeight(0); b.setMinimumHeight(0);
            b.setSingleLine(true);
            b.setPadding(dp(2), 0, dp(2), 0);
            b.setIncludeFontPadding(false);
            b.setTextColor(Color.WHITE);
            b.setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            android.graphics.drawable.StateListDrawable background = new android.graphics.drawable.StateListDrawable();
            int[] colors = {0xff375b7e, 0xff244965, 0xff182635};
            int[][] states = {{android.R.attr.state_pressed}, {android.R.attr.state_selected}, {}};
            for (int i = 0; i < colors.length; i++) {
                android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
                shape.setColor(colors[i]);
                shape.setCornerRadius(dp(6));
                background.addState(states[i], shape);
            }
            b.setBackgroundTintList(null);
            b.setBackground(background);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            row.addView(b, lp);
        } else {
            row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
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
        if (destroyed || geometry == null || play == null) return;
        try {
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
        String simulated = String.valueOf(playing ? Math.round(metersPerSecond * 3.6) : 0);
        status.setText((arrived ? "Ziel erreicht" : playing ? "Simulation läuft" : "Simulation pausiert")
                + " · " + rate + "× · kein echtes GPS");
        play.setText(playing ? "Pause" : arrived ? "Start" : "Weiter");
        renderer.setPreviewReadouts(simulated, null);
        renderer.setRoutePreview(geometry, at);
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
        if (geometry != null && play != null && play.isEnabled()) drawFrame();
    }

    @Override protected void onPause() {
        resumed = false;
        pausePlayback();
        super.onPause();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (engine != null) engine.dispose();
        super.onDestroy();
    }
}

/** Synthetic map artwork only: no positioning, map SDK calls or live traffic. */
final class StaticMapPreview extends View {
    int scene = 3;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    StaticMapPreview(android.content.Context context) { super(context); }
    private void stroke(Canvas c, Path path, int color, float width) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND); p.setColor(color); p.setStrokeWidth(width);
        c.drawPath(path,p);
    }
    private Path path(float... xy) {
        Path q = new Path(); q.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2) q.lineTo(xy[i],xy[i+1]);
        return q;
    }
    private void road(Canvas c, Path q, float width) {
        stroke(c,q,0xff354252,width+3); stroke(c,q,0xff24313f,width);
    }
    private void fill(Canvas c, Path q, int color) {
        p.setStyle(Paint.Style.FILL); p.setColor(color); c.drawPath(q,p);
    }
    private void label(Canvas c,String text,float x,float y,float size,int color) {
        p.setStyle(Paint.Style.FILL); p.setColor(color); p.setTextSize(size);
        p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        p.setTextAlign(Paint.Align.CENTER); c.drawText(text,x,y,p);
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if(getWidth()<=0||getHeight()<=0)return;
        c.drawColor(0xff0d151e);
        c.save(); c.scale(getWidth()/480f,getHeight()/260f);
        // Flat, top-down map blocks and minor roads, independent of any real location.
        fill(c,path(0,0,124,0,142,54,93,105,0,88,0,0),0xff192a29);
        fill(c,path(351,157,480,134,480,260,373,260,351,157),0xff182b2a);
        for(int i=0;i<5;i++){
            float x=17+i*96;
            road(c,path(x,-10,x+23,63,x-12,130,x+19,271),7);
        }
        road(c,path(-10,36,98,51,172,40,307,58,490,30),7);
        road(c,path(-10,93,117,112,250,92,370,108,490,92),9);
        road(c,path(-10,210,110,183,300,207,490,182),8);
        Path north=path(242,260,242,0);
        Path cross=path(0,115,480,115);
        Path route;
        float ax=242,ay=208;
        if(scene==3){
            Path ring=new Path(); ring.addCircle(242,115,43,Path.Direction.CW);
            road(c,path(242,260,242,158),18); road(c,path(242,72,242,0),18);
            road(c,path(0,115,199,115),18); road(c,path(285,115,480,115),18);
            road(c,ring,18);
            p.setStyle(Paint.Style.FILL); p.setColor(0xff233a35); c.drawCircle(242,115,29,p);
            route=path(242,244,242,158);
            route.arcTo(new RectF(199,72,285,158),90,-180);
            route.lineTo(242,12);
        } else if(scene==4){
            road(c,path(224,270,224,0),21); road(c,path(259,270,259,0),21);
            Path exit=new Path(); exit.moveTo(259,185); exit.cubicTo(265,139,308,105,370,77); exit.lineTo(470,77);
            road(c,exit,16);
            route=path(259,244,259,185);route.cubicTo(265,139,308,105,370,77);route.lineTo(468,77);
            ax=259;
            label(c,"A8",202,51,15,0xffb6d9fc);
        } else {
            road(c,north,19);road(c,cross,19);
            route=path(242,244,242,115);
            if(scene==1){route.quadTo(242,115,220,115);route.lineTo(15,115);}
            else if(scene==2){route.quadTo(242,115,264,115);route.lineTo(465,115);}
            else route.lineTo(242,12);
        }
        // Blue guidance remains distinct from red/orange simulated traffic.
        stroke(c,route,0xff123951,13);stroke(c,route,0xff42baff,8);
        Path congestion=scene==4?path(259,168,259,135,259,105):scene==3?path(285,115,345,115,396,115):path(242,181,242,145);
        stroke(c,congestion,0xfff2a43c,6);
        Path jam=scene==4?path(224,62,224,19):scene==3?path(242,212,242,174):path(242,145,242,128);
        stroke(c,jam,0xffff525b,6);
        // Vehicle marker remains at a fixed point in every example.
        p.setStyle(Paint.Style.FILL);p.setColor(0xff10263a);c.drawCircle(ax,ay,14,p);
        fill(c,path(ax,ay-12,ax+9,ay+9,ax,ay+5,ax-9,ay+9,ax,ay-12),Color.WHITE);
        label(c,"Beispielkarte",65,18,11,0xffa4b7c9);
        label(c,"Verkehr (Demo)",411,247,11,0xffa4b7c9);
        stroke(c,path(345,231,361,231),0xffff525b,4);
        stroke(c,path(373,231,389,231),0xfff2a43c,4);
        stroke(c,path(401,231,417,231),0xff42baff,4);
        c.restore();
    }
}
