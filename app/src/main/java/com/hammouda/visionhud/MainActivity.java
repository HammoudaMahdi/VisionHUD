/*
 * Copyright (c) 2026 Mahdi Hammouda. All rights reserved.
 * This VisionHUD source code is the property of Mahdi Hammouda.
 */
package com.hammouda.visionhud;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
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
            ASK_SESSION_MIRROR = 2, CHOOSE_MODE = 3, HUD = 4;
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
        else stage = mirrored ? CHOOSE_MODE : ASK_SESSION_MIRROR;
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
            case CHOOSE_MODE:
                showModePicker();
                break;
            default:
                beginSession();
        }
    }

    private void ask(String title, String message, Runnable yes, Runnable no) {
        dialog = new AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setPositiveButton("Ja", (d, w) -> yes.run())
                .setNegativeButton("Nein", (d, w) -> no.run())
                .setCancelable(false).create();
        dialog.show();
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
        stage = CHOOSE_MODE;
        renderStage();
    }

    private void showModePicker() {
        final String[] items = {"Nur Google Maps (Vorschau)",
                "Google Maps + Geschwindigkeit (Vorschau)",
                "Nur Geschwindigkeit", "OBD-II – wird demnächst verfügbar sein"};
        android.widget.ArrayAdapter<String> adapter =
                new android.widget.ArrayAdapter<String>(this,
                        android.R.layout.simple_list_item_1, items) {
                    @Override public boolean areAllItemsEnabled() { return false; }
                    @Override public boolean isEnabled(int position) { return position != 3; }
                    @Override public View getView(int position, View convertView,
                                                 android.view.ViewGroup parent) {
                        View v = super.getView(position, convertView, parent);
                        v.setEnabled(isEnabled(position));
                        v.setAlpha(isEnabled(position) ? 1f : 0.4f);
                        return v;
                    }
                };
        dialog = new AlertDialog.Builder(this).setTitle("HUD-Inhalte auswählen")
                .setAdapter(adapter, (d, which) -> {
                    if (which == 3) return;
                    mode = which;
                    stage = HUD;
                    renderStage();
                    if (showsSpeed()) requestSpeedAccess();
                }).setCancelable(false).create();
        dialog.show();
    }

    private boolean showsSpeed() { return mode == SPEED || mode == MAP_SPEED; }

    private void renderHud() {
        welcome.setVisibility(View.GONE);
        hud.setVisibility(View.VISIBLE);
        hud.setScaleX(mirrored ? -1f : 1f);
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
