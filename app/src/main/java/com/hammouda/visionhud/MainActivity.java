/*
 * Copyright (c) 2026 Mahdi Hammouda. All rights reserved.
 * This VisionHUD source code is the property of Mahdi Hammouda.
 */
package com.hammouda.visionhud;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.Gravity;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class MainActivity extends AppCompatActivity {
    private static final String PREFS = "visionhud_preferences";
    private static final String BRIGHTNESS = "max_brightness";
    private static final String ALWAYS_MIRROR = "always_mirror";
    private static final int REQUEST_LOCATION = 100;
    private static final int MAP = 0, MAP_SPEED = 1, SPEED = 2;
    private static final int ASK_BRIGHTNESS = 0, ASK_DEFAULT_MIRROR = 1,
            ASK_SESSION_MIRROR = 2, CHOOSE_MODE = 3, HUD = 4, ASK_ORIENTATION = 5;
    private static final long FIX_TIMEOUT_MS = 5000;

    private SharedPreferences prefs;
    private int stage, mode = SPEED;
    private boolean mirrored, requestingPermission, listening, restartSession;
    private AlertDialog dialog;
    private View welcome, hud, mapPanel, speedPanel;
    private TextView speedValue, speedStatus;
    private LocationManager locationManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expireFix = () -> showUnavailable("Warte auf GPS-Signal");

    private final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            if (!listening || stage != HUD || !showsSpeed()) return;
            long ageMs = (SystemClock.elapsedRealtimeNanos()
                    - location.getElapsedRealtimeNanos()) / 1000000L;
            if (!location.hasSpeed() || ageMs < 0 || ageMs >= FIX_TIMEOUT_MS
                    || !Float.isFinite(location.getSpeed()) || location.getSpeed() < 0) {
                showUnavailable("Keine aktuellen GPS-Daten");
                return;
            }
            speedValue.setText(String.valueOf(Math.round(location.getSpeed() * 3.6f)));
            speedStatus.setText("GPS");
            handler.removeCallbacks(expireFix);
            handler.postDelayed(expireFix, FIX_TIMEOUT_MS - ageMs);
        }
        @Override public void onProviderDisabled(String provider) {
            showUnavailable("GPS deaktiviert");
        }
        @Override public void onProviderEnabled(String provider) {
            showUnavailable("Warte auf GPS-Signal");
        }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        androidx.core.view.WindowInsetsControllerCompat barsController =
                new androidx.core.view.WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        barsController.setAppearanceLightStatusBars(false);
        barsController.setAppearanceLightNavigationBars(false);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        welcome = findViewById(R.id.welcome);
        hud = findViewById(R.id.hud);
        mapPanel = findViewById(R.id.map_panel);
        speedPanel = findViewById(R.id.speed_panel);
        speedValue = findViewById(R.id.speed_value);
        speedStatus = findViewById(R.id.speed_status);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        findViewById(R.id.change_mode).setOnClickListener(v -> beginSession());
        applyBrightness();
        if (state == null) {
            beginSession();
        } else {
            stage = state.getInt("stage");
            mode = state.getInt("mode", SPEED);
            mirrored = state.getBoolean("mirrored");
            requestingPermission = state.getBoolean("requestingPermission");
            renderStage();
        }
    }

    private void beginSession() {
        stopLocation();
        mirrored = prefs.getBoolean(ALWAYS_MIRROR, false);
        if (!prefs.contains(BRIGHTNESS)) stage = ASK_BRIGHTNESS;
        else if (!prefs.contains(ALWAYS_MIRROR)) stage = ASK_DEFAULT_MIRROR;
        else stage = mirrored ? ASK_ORIENTATION : ASK_SESSION_MIRROR;
        renderStage();
    }

    private void renderStage() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
        if (stage == HUD) {
            renderHud();
            return;
        }
        hud.setVisibility(View.GONE);
        welcome.setVisibility(View.VISIBLE);
        findViewById(R.id.change_mode).setVisibility(View.GONE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        switch (stage) {
            case ASK_BRIGHTNESS:
                ask("Automatische Helligkeit",
                        "Darf VisionHUD die Displayhelligkeit innerhalb der App automatisch auf die höchste Stufe stellen?",
                        () -> saveBrightness(true), () -> saveBrightness(false));
                break;
            case ASK_DEFAULT_MIRROR:
                ask("HUD-Modus", "Soll VisionHUD bei jedem Start automatisch spiegelverkehrt angezeigt werden?",
                        () -> saveMirrorDefault(true), () -> saveMirrorDefault(false));
                break;
            case ASK_SESSION_MIRROR:
                ask("HUD-Modus", "Soll das HUD für diesen Start spiegelverkehrt angezeigt werden?",
                        () -> selectMirror(true), () -> selectMirror(false));
                break;
            case ASK_ORIENTATION:
                ask("Querformat", "Möchtest du für das volle VisionHUD-Erlebnis das Querformat aktivieren?",
                        () -> selectOrientation(true), () -> selectOrientation(false));
                break;
            case CHOOSE_MODE:
                showModePicker();
                break;
            default:
                beginSession();
        }
    }

    private void ask(String title, String message, Runnable yes, Runnable no) {
        LinearLayout content = newDialogContent("DISPLAY / KONFIGURATION", title, message);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, -2);
        row.topMargin = dp(20);
        content.addView(actions, row);
        addAction(actions, "Nein", false, no);
        addAction(actions, "Ja", true, yes);
        showCustomDialog(content);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable panel(int color, int radius, int stroke) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        if (stroke != 0) bg.setStroke(dp(1), stroke);
        return bg;
    }

    private TextView label(String value, int size, int color, String font) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setTypeface(Typeface.create(font, Typeface.NORMAL));
        return text;
    }

    private LinearLayout newDialogContent(String section, String title, String message) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(20), dp(24), dp(20));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff202c39, 0xff10151e});
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), 0xff40536b);
        content.setBackground(bg);
        View line = new View(this);
        line.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xff62b9ff, 0xff2667d8, 0x002667d8}));
        content.addView(line, new LinearLayout.LayoutParams(-1, dp(3)));
        TextView eyebrow = label("VISIONHUD  /  " + section, 11, 0xff9bc9ff, "sans-serif-medium");
        eyebrow.setLetterSpacing(0.10f);
        LinearLayout.LayoutParams eyebrowParams = new LinearLayout.LayoutParams(-1, -2);
        eyebrowParams.topMargin = dp(15);
        content.addView(eyebrow, eyebrowParams);
        TextView heading = label(title, 26, Color.WHITE, "sans-serif-medium");
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = dp(9);
        content.addView(heading, headingParams);
        TextView detail = label(message, 15, 0xffc7d2df, "sans-serif");
        detail.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.topMargin = dp(9);
        content.addView(detail, detailParams);
        return content;
    }

    private void addAction(LinearLayout parent, String title, boolean primary, Runnable action) {
        android.widget.Button button = new android.widget.Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        button.setTextSize(15);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),
                panel(primary ? 0xff205cc5 : 0xff263446, 9, primary ? 0xff79b8ff : 0xff52647a), null));
        button.setBackgroundTintList(null);
        button.setMinHeight(dp(48));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.leftMargin = primary ? dp(10) : 0;
        parent.addView(button, params);
        button.setOnClickListener(v -> action.run());
    }

    private void showCustomDialog(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        dialog = new AlertDialog.Builder(this).setView(scroll).setCancelable(false).create();
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.72f);
            int width = Math.min(dp(560), getResources().getDisplayMetrics().widthPixels - dp(32));
            window.setLayout(Math.max(dp(240), width), -2);
        }
    }

    private void selectOrientation(boolean landscape) {
        stage = CHOOSE_MODE;
        setRequestedOrientation(landscape ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        renderStage();
    }

    private void saveBrightness(boolean enabled) {
        prefs.edit().putBoolean(BRIGHTNESS, enabled).apply();
        applyBrightness();
        stage = ASK_DEFAULT_MIRROR;
        renderStage();
    }

    private void applyBrightness() {
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.screenBrightness = prefs.getBoolean(BRIGHTNESS, false)
                ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
                : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(params);
    }

    private void saveMirrorDefault(boolean enabled) {
        prefs.edit().putBoolean(ALWAYS_MIRROR, enabled).apply();
        // The first answer also decides the current session.
        selectMirror(enabled);
    }

    private void selectMirror(boolean enabled) {
        mirrored = enabled;
        stage = ASK_ORIENTATION;
        renderStage();
    }

    private void showModePicker() {
        LinearLayout content = newDialogContent("DISPLAY / INHALTE",
                "Dein VisionHUD", "Wähle die Informationen für diese Sitzung.");
        String[] titles = {"Google Maps", "Maps + Geschwindigkeit", "Geschwindigkeit", "OBD-II"};
        String[] subtitles = {"Kartenvorschau – noch ohne Navigation",
                "Kartenvorschau mit GPS-Geschwindigkeit",
                "GPS-basierte Geschwindigkeitsanzeige",
                "Wird demnächst verfügbar sein"};
        String[] numbers = {"01", "02", "03", "04"};
        for (int i = 0; i < titles.length; i++) {
            final int choice = i;
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.HORIZONTAL);
            tile.setGravity(Gravity.CENTER_VERTICAL);
            tile.setPadding(dp(14), dp(10), dp(14), dp(10));
            tile.setMinimumHeight(dp(58));
            tile.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),
                    panel(0xff202d3d, 10, 0xff3d5168), null));
            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(-1, -2);
            tileParams.topMargin = dp(9);
            content.addView(tile, tileParams);
            TextView index = label(numbers[i], 14, 0xff8fc7ff, "sans-serif-medium");
            tile.addView(index, new LinearLayout.LayoutParams(dp(40), -2));
            LinearLayout textGroup = new LinearLayout(this);
            textGroup.setOrientation(LinearLayout.VERTICAL);
            tile.addView(textGroup, new LinearLayout.LayoutParams(0, -2, 1f));
            textGroup.addView(label(titles[i], 17, Color.WHITE, "sans-serif-medium"));
            textGroup.addView(label(subtitles[i], 12, 0xffc1cbd9, "sans-serif"));
            if (i == 3) {
                tile.setAlpha(0.42f);
                tile.setEnabled(false);
            } else {
                tile.addView(label("›", 24, 0xff8fc7ff, "sans-serif"));
                tile.setFocusable(true);
                tile.setOnClickListener(v -> {
                    mode = choice;
                    stage = HUD;
                    renderStage();
                    if (showsSpeed()) requestSpeedAccess();
                });
            }
        }
        showCustomDialog(content);
    }

    private boolean showsSpeed() { return mode == SPEED || mode == MAP_SPEED; }

    private void renderHud() {
        welcome.setVisibility(View.GONE);
        hud.setVisibility(View.VISIBLE);
        hud.setScaleX(mirrored ? -1f : 1f);
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        ((LinearLayout) hud).setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        for (View panel : new View[]{mapPanel, speedPanel}) {
            panel.setLayoutParams(new LinearLayout.LayoutParams(landscape ? 0 : -1,
                    landscape ? -1 : 0, 1f));
        }
        mapPanel.setVisibility(mode == SPEED ? View.GONE : View.VISIBLE);
        speedPanel.setVisibility(showsSpeed() ? View.VISIBLE : View.GONE);
        findViewById(R.id.change_mode).setVisibility(View.VISIBLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showUnavailable("Warte auf GPS-Signal");
        if (showsSpeed()) startLocation();
    }

    private boolean hasFineLocation() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestSpeedAccess() {
        if (hasFineLocation()) {
            startLocation();
        } else {
            requestingPermission = true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_LOCATION);
        }
    }

    @SuppressWarnings("MissingPermission")
    private void startLocation() {
        if (listening || stage != HUD || !showsSpeed()) return;
        if (!hasFineLocation()) {
            showUnavailable("Genauer Standort erforderlich");
            return;
        }
        if (locationManager == null) {
            showUnavailable("GPS nicht verfügbar");
            return;
        }
        try {
            if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                showUnavailable("GPS deaktiviert");
                // Register anyway to receive updates if GPS is enabled later.
            }
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                    1000L, 0f, listener, Looper.getMainLooper());
            listening = true;
        } catch (SecurityException | IllegalArgumentException e) {
            showUnavailable("GPS nicht verfügbar");
        }
    }

    private void showUnavailable(String message) {
        handler.removeCallbacks(expireFix);
        speedValue.setText("—");
        speedStatus.setText(message);
    }

    private void stopLocation() {
        handler.removeCallbacks(expireFix);
        if (listening && locationManager != null) locationManager.removeUpdates(listener);
        listening = false;
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions,
                                                      int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != REQUEST_LOCATION) return;
        requestingPermission = false;
        restartSession = false;
        if (stage != HUD || !showsSpeed()) return;
        if (hasFineLocation()) startLocation();
        else showUnavailable("Standortfreigabe fehlt");
    }

    @Override protected void onStart() {
        super.onStart();
        if (restartSession && !requestingPermission) {
            restartSession = false;
            beginSession();
        } else if (stage == HUD && showsSpeed()) {
            startLocation();
        }
    }

    @Override protected void onStop() {
        restartSession = stage == HUD && !isChangingConfigurations() && !requestingPermission;
        stopLocation();
        if (stage == HUD && showsSpeed()) showUnavailable("Warte auf GPS-Signal");
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("stage", stage);
        out.putInt("mode", mode);
        out.putBoolean("mirrored", mirrored);
        out.putBoolean("requestingPermission", requestingPermission);
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        stopLocation();
        super.onDestroy();
    }
}
