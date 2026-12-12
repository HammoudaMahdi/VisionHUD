/*
 * Copyright (c) 2026 Mahdi Hammouda. All rights reserved.
 * This VisionHUD source code is the property of Mahdi Hammouda.
 */
package com.hammouda.visionhud;

import android.Manifest;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.text.InputType;
import com.here.sdk.core.GeoCoordinates;
import com.here.sdk.core.LanguageCode;
import com.here.sdk.core.GeoOrientationUpdate;
import com.here.sdk.core.engine.AuthenticationMode;
import com.here.sdk.core.engine.SDKOptions;
import com.here.sdk.core.engine.SDKNativeEngine;
import com.here.sdk.core.errors.InstantiationErrorException;
import com.here.sdk.mapview.*;
import com.here.sdk.search.*;
import com.here.sdk.routing.*;
import java.util.Arrays;
import android.content.pm.ApplicationInfo;
import android.widget.Toast;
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
import android.location.GnssStatus;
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
    private static final String DND_OPT_IN = "dnd_opt_in";
    private static final String MAP_DETAIL_MODE = "map_detail_mode";
    private static final String NAV_DISPLAY = "navigation_display";
    private static final String NAV_CLASSIC = "classic", NAV_3D = "3d";

    private final java.util.List<Place> parkedResults = new java.util.ArrayList<>();
    private int parkedResultPage;
    private int parkedSearchGeneration;

    private boolean cleanMap() {
        return !prefs.getBoolean(MAP_DETAIL_MODE, false);
    }
    private boolean dndApplied;
    private boolean dndPromptShowing;
    private static final int REQUEST_LOCATION = 100;
    private static final int MAP = 0, MAP_SPEED = 1, SPEED = 2;
    private static final int ASK_BRIGHTNESS = 0, ASK_DEFAULT_MIRROR = 1,
            ASK_SESSION_MIRROR = 2, CHOOSE_MODE = 3, HUD = 4, ASK_ORIENTATION = 5, SEARCH_DESTINATION = 6,
            ASK_SPEED_LIMIT = 7, CHOOSE_MAP_STYLE = 8, CHOOSE_NAV_DISPLAY = 9, HUD_3D_DEMO = 10, HUD_3D_ROUTE = 11;
    private Hud3dDemoView embedded3d;
    private Route embedded3dSource;
    private HudRoutePreview embedded3dGeometry;
    private static final long FIX_TIMEOUT_MS = 5000;
    private static final long FUSED_REQUEST_MS = 15000L;
    private static final long NETWORK_RETRY_MS = 2000L;
    private static final long NETWORK_FIX_TIMEOUT_MS = 120000L;
    private static final String POSITION_PENDING = "Standort wird ermittelt …";
    private static final String NETWORK_POSITION = "Ungefährer Standort · Netzwerk";

    private SharedPreferences prefs;
    private static final String VOICE_GUIDANCE = "voice_guidance";
    private VoiceGuidanceManager voiceGuidance;
    private PersonalAssistant assistant;
    private Runnable pendingMicrophoneRequest;
    private Runnable destinationAssistantHide;
    private static final int REQUEST_MICROPHONE = 101;
    private static final int REQUEST_WAKE_TEST = 102;
    private boolean wakeOptIn, wakePermissionAsked, wakePermissionPending;
    private int wakeTransientErrors;
    private int wakeCloseGeneration;
    private boolean wakeClosing;
    private static final long WAKE_DIALOGUE_REARM_MS = 400L;
    private long wakeCloseStarted = -1L;
    private static final long WAKE_NORMAL_RETRY_MS = 100L;
    private static final long WAKE_ERROR_RETRY_MS = 1800L;
    private Runnable wakeRetry;
    private android.media.MediaPlayer wakePlayer;
    private android.speech.SpeechRecognizer wakeRecognizer;
    private LinearLayout wakeAssistantPanel;
    private AssistantFaceView wakeAssistantFace;
    private boolean wakeInMapArea;
    private String lastWakeStartupState = "";
    private TextView wakeAssistantStatus;
    private Runnable wakeHandoff;
    private Runnable wakeTestTimeout;
    private long lastZeroFix = -1;
    private int zeroSamples;
    private static final double DEMO_LATITUDE = 48.1374;
    private static final double DEMO_LONGITUDE = 11.5755;

    // Create native HERE objects only after initializeHere() succeeds.
    private Location warmFix, networkFix;
    private boolean foregroundStarted, warmGpsRegistered, warmNetworkRegistered;
    private boolean networkSearchComplete, gpsSearchAnnounced;
    private com.google.android.gms.tasks.CancellationTokenSource fusedCancellation;
    // EGNOS is an SBAS service. The device GNSS firmware applies corrections
    // when supported; Android's public API cannot enable EGNOS or prove that
    // a particular correction was applied. Satellite status is diagnostic only.
    private boolean sbasMonitorRegistered;
    private long sbasStatusAt = -1L;
    private int sbasVisible, sbasUsed;
    private String sbasPrns = "";
    private final GnssStatus.Callback sbasMonitor = new GnssStatus.Callback() {
        @Override public void onSatelliteStatusChanged(GnssStatus status) {
            if (!foregroundStarted || !warmGpsRegistered || !hasFineLocation()) return;
            int visible = 0, used = 0;
            java.util.TreeSet<Integer> prns = new java.util.TreeSet<>();
            for (int i = 0; i < status.getSatelliteCount(); i++) {
                if (status.getConstellationType(i) != GnssStatus.CONSTELLATION_SBAS) continue;
                visible++;
                prns.add(status.getSvid(i));
                if (status.usedInFix(i)) used++;
            }
            String ids = prns.toString();
            boolean changed = sbasStatusAt < 0 || visible != sbasVisible
                    || used != sbasUsed || !ids.equals(sbasPrns);
            sbasVisible = visible;
            sbasUsed = used;
            sbasPrns = ids;
            sbasStatusAt = SystemClock.elapsedRealtime();
            if (changed) android.util.Log.i("VisionHUD", "SBAS visible=" + visible
                    + " usedInFix=" + used + " SVIDs=" + ids
                    + " (correction source/application not verified)");
            refreshGnssStatusLabel();
        }
        @Override public void onStopped() {
            resetSbasStatus();
            refreshGnssStatusLabel();
        }
    };

    private boolean freshSbasStatus() {
        long age = SystemClock.elapsedRealtime() - sbasStatusAt;
        return sbasStatusAt >= 0L && age >= 0L && age < 10000L;
    }

    private String gnssStatusLabel() {
        // Never promote an inaccurate fix based on SBAS reception.
        return freshSbasStatus() && sbasUsed > 0 ? "GNSS · SBAS im Fix" : "GNSS";
    }

    private void refreshGnssStatusLabel() {
        if (!foregroundStarted || !resumed || !listening || stage != HUD
                || !usableGpsFix(latestFix) || speedStatus == null) return;
        String next = gnssStatusLabel();
        if (!next.contentEquals(speedStatus.getText())) speedStatus.setText(next);
    }

    private void resetSbasStatus() {
        sbasStatusAt = -1L;
        sbasVisible = sbasUsed = 0;
        sbasPrns = "";
    }

    @SuppressWarnings("MissingPermission")
    private void startSbasMonitoring() {
        if (sbasMonitorRegistered || locationManager == null || !hasFineLocation()) return;
        try {
            sbasMonitorRegistered = locationManager.registerGnssStatusCallback(sbasMonitor, handler);
        } catch (RuntimeException failure) {
            android.util.Log.w("VisionHUD", "SBAS diagnostics unavailable", failure);
        }
    }

    private void stopSbasMonitoring() {
        if (sbasMonitorRegistered && locationManager != null) {
            try { locationManager.unregisterGnssStatusCallback(sbasMonitor); }
            catch (RuntimeException ignored) {}
        }
        sbasMonitorRegistered = false;
        resetSbasStatus();
    }

    private String sbasDiagnosticSummary() {
        if (!hasFineLocation()) return "EGNOS / SBAS: Genauer Standort nicht freigegeben.";
        if (!freshSbasStatus()) return "EGNOS / SBAS: Noch keine aktuellen Satellitendaten.";
        if (sbasVisible == 0) return "EGNOS / SBAS: Keine SBAS-Satelliten gemeldet.";
        return "EGNOS / SBAS: " + sbasVisible + " gemeldet, " + sbasUsed
                + " im Fix gemeldet. SVIDs: " + sbasPrns
                + ". Korrekturanwendung nicht verifizierbar.";
    }
    private long renderedNetworkFix = -1L;
    private final Runnable networkRetry = this::retryNetworkPositioning;
    private final Runnable expireNetworkFix = this::expireNetworkPosition;

    private void expireNetworkPosition() {
        // Keep the already calculated route as a labelled planning preview.
        // Expired coordinates may not be used for a new route or live position.
        networkSearchComplete = false;
        if (foregroundStarted && !usableGpsFix(warmFix)) warmLocation();
        if (foregroundStarted && resumed && listening && stage == HUD && !usableGpsFix(latestFix))
            showUnavailable(POSITION_PENDING);
    }
    private boolean resetBrightnessOnStart;

    private static boolean freshWarmFix(Location fix, long maxAgeMs) {
        if (fix == null || !fix.hasAccuracy() || !Float.isFinite(fix.getAccuracy())
                || fix.getAccuracy() <= 0 || !Double.isFinite(fix.getLatitude())
                || !Double.isFinite(fix.getLongitude())) return false;
        long ageMs = (SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos()) / 1000000L;
        return ageMs >= 0 && ageMs < maxAgeMs;
    }

    private boolean usableGpsFix(Location fix) {
        return freshWarmFix(fix, FIX_TIMEOUT_MS)
                && LocationManager.GPS_PROVIDER.equals(fix.getProvider())
                && fix.getAccuracy() <= 35f;
    }

    private void rememberNetworkFix(Location fix) {
        if (!foregroundStarted || !hasLocationAccess()
                || !freshWarmFix(fix, NETWORK_FIX_TIMEOUT_MS)) {
            if (fix == null) android.util.Log.i("VisionHUD", "Positioning: provider returned no fix");
            return;
        }
        if (networkFix != null && freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS)
                && fix.getAccuracy() > networkFix.getAccuracy()
                && networkSearchComplete) return;
        networkFix = new Location(fix);
        networkFix.removeSpeed();
        networkFix.removeBearing();
        android.util.Log.i("VisionHUD", "Positioning: approximate fix accuracy=" + fix.getAccuracy());
        handler.removeCallbacks(expireNetworkFix);
        long ageMs = (SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos()) / 1000000L;
        handler.postDelayed(expireNetworkFix, Math.max(0L, NETWORK_FIX_TIMEOUT_MS - ageMs));
        if (fix.getAccuracy() <= MAX_NETWORK_PLANNING_ACCURACY) finishNetworkSearch();
        if (resumed && listening && stage == HUD && !usableGpsFix(latestFix)) {
            if (latestFix != null) showUnavailable(POSITION_PENDING);
            speedStatus.setText(NETWORK_POSITION);
            requestRouteIfReady();
            renderNetworkPosition();
            updateHudChrome();
        }
    }

    private final LocationListener warmListener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            if (!foregroundStarted || stage == HUD_3D_DEMO || !hasLocationAccess()) return;
            rememberNetworkFix(location);
        }
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onProviderDisabled(String provider) {
            // Keep a recent network or fused fix until its validity expires.
        }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    };

    @SuppressWarnings("MissingPermission")
    private void warmLocation() {
        if (!foregroundStarted || stage == HUD_3D_DEMO || locationManager == null) return;
        if (!hasLocationAccess()) {
            stopWarmLocation();
            return;
        }
        startGpsPositioning();
        if (usableGpsFix(warmFix)) return;
        if (networkSearchComplete && freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS)) return;
        networkSearchComplete = false;
        if (!warmNetworkRegistered) {
            try {
                if (locationManager.getAllProviders().contains(LocationManager.NETWORK_PROVIDER)) {
                    locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,
                            1000L, 0f, warmListener, Looper.getMainLooper());
                    warmNetworkRegistered = true;
                    if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                        rememberNetworkFix(locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER));
                }
            } catch (RuntimeException failure) {
                android.util.Log.w("VisionHUD", "Network provider unavailable", failure);
            }
        }
        if (!networkSearchComplete && fusedCancellation == null) requestFusedPosition();
    }

    private void retryNetworkPositioning() {
        if (!foregroundStarted || stage == HUD_3D_DEMO || !hasLocationAccess()
                || usableGpsFix(warmFix) || networkSearchComplete) return;
        warmLocation();
    }

    private void scheduleNetworkRetry() {
        handler.removeCallbacks(networkRetry);
        if (foregroundStarted && !networkSearchComplete && !usableGpsFix(warmFix))
            handler.postDelayed(networkRetry, NETWORK_RETRY_MS);
    }

    @SuppressWarnings("MissingPermission")
    private void requestFusedPosition() {
        if (fusedCancellation != null || networkSearchComplete) return;
        try {
            com.google.android.gms.tasks.CancellationTokenSource token =
                    new com.google.android.gms.tasks.CancellationTokenSource();
            fusedCancellation = token;
            com.google.android.gms.location.CurrentLocationRequest request =
                    new com.google.android.gms.location.CurrentLocationRequest.Builder()
                            .setPriority(com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                            .setGranularity(com.google.android.gms.location.Granularity.GRANULARITY_PERMISSION_LEVEL)
                            .setMaxUpdateAgeMillis(30000L)
                            .setDurationMillis(FUSED_REQUEST_MS).build();
            com.google.android.gms.location.FusedLocationProviderClient fused =
                    com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(this);
            fused.getLastLocation().addOnSuccessListener(fix -> {
                if (fusedCancellation == token) rememberNetworkFix(fix);
            });
            fused.getCurrentLocation(request, token.getToken())
                    .addOnCompleteListener(task -> {
                        if (fusedCancellation != token) return;
                        fusedCancellation = null;
                        if (task.isSuccessful()) rememberNetworkFix(task.getResult());
                        else android.util.Log.w("VisionHUD", "Fused positioning request failed");
                        scheduleNetworkRetry();
                    });
        } catch (RuntimeException | LinkageError failure) {
            fusedCancellation = null;
            android.util.Log.w("VisionHUD", "Google location services unavailable", failure);
            scheduleNetworkRetry();
        }
    }

    private void finishNetworkSearch() {
        networkSearchComplete = true;
        handler.removeCallbacks(networkRetry);
        if (fusedCancellation != null) {
            fusedCancellation.cancel();
            fusedCancellation = null;
        }
        if (warmNetworkRegistered && locationManager != null) {
            try { locationManager.removeUpdates(warmListener); }
            catch (RuntimeException ignored) {}
        }
        warmNetworkRegistered = false;
        android.util.Log.i("VisionHUD", "Positioning: network acquisition complete");
    }

    @SuppressWarnings("MissingPermission")
    private void startGpsPositioning() {
        if (!foregroundStarted || stage == HUD_3D_DEMO || locationManager == null
                || !hasFineLocation() || warmGpsRegistered) return;
        try {
            // One GPS listener for startup and live HUD tracking; keep network as fallback.
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                    1000L, 0f, listener, Looper.getMainLooper());
            warmGpsRegistered = true;
            startSbasMonitoring();
            android.util.Log.i("VisionHUD", "Positioning: GNSS registered");
        } catch (SecurityException | IllegalArgumentException failure) {
            android.util.Log.w("VisionHUD", "GPS positioning unavailable");
        }
    }

    private String positioningMessage() {
        if (!hasLocationAccess()) return "Standortfreigabe fehlt";
        if (freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS)) return NETWORK_POSITION;
        return "Netzwerk und GNSS werden gesucht …";
    }

    private void stopWarmLocation() {
        stopSbasMonitoring();
        handler.removeCallbacks(networkRetry);
        if (fusedCancellation != null) { fusedCancellation.cancel(); fusedCancellation = null; }
        handler.removeCallbacks(expireNetworkFix);
        if (locationManager != null) {
            try {
                if (warmNetworkRegistered) locationManager.removeUpdates(warmListener);
                if (warmGpsRegistered) locationManager.removeUpdates(listener);
            } catch (SecurityException | IllegalArgumentException ignored) {}
        }
        warmGpsRegistered = false;
        warmNetworkRegistered = false;
        networkSearchComplete = false;
        warmFix = null;
        networkFix = null;
        renderedNetworkFix = -1L;
    }

    private GeoCoordinates demoOrigin() {
        Location fix = usableGpsFix(latestFix) ? latestFix : usableGpsFix(warmFix) ? warmFix : networkFix;
        if (fix != null && SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos() < 60000000000L)
            return new GeoCoordinates(fix.getLatitude(), fix.getLongitude());
        return new GeoCoordinates(DEMO_LATITUDE, DEMO_LONGITUDE);
    }
    private GeoCoordinates destination;
    private String destinationName = "";
    private SearchEngine searchEngine;
    private RoutingEngine routingEngine;
    private MapView hereMap;
    private boolean mapSceneReady;
    private LocationIndicator positionIndicator;
    private MapMarker destinationMarker;
    private Location latestFix;
    private long overviewUntil;
    private double cameraDistanceMeters = 650.0;
    private android.animation.ObjectAnimator limitPulse;
    private View brandHeader, headerDivider;
    private boolean navigationBarHidden;
    private TextView routeSummary;
    private final Runnable finishOverview = () -> {
        endRouteOverview();
        followPosition();
    };
    private Route route;
    private boolean routePending;
    private boolean approximateRoute, pendingApproximateRoute;
    private final Runnable retryRoute = this::retryRouteWhenReady;
    private int approximateRouteAccuracy;
    private static final float MAX_NETWORK_PLANNING_ACCURACY = 5000f;
    private MapPolyline routeLine;
    private java.util.List<GeoCoordinates> routeVertices = java.util.Collections.emptyList();
    private boolean offRoute;
    private int offRouteSamples;
    private long lastRouteCheckFix = -1;
    private long nextRouteRequestAt;
    private static final long ROUTE_RETRY_MS = 3000;
    private Integer lastKnownLimit;
    private android.animation.ValueAnimator positionAnimation;
    private double displayedLat, displayedLon;
    private Double displayedBearing;
    private boolean hasDisplayedPosition;
    private long displayedFixTime = -1;
    private boolean routeAttempted;
    private boolean resumed;
    private int searchGeneration;
    private int routeGeneration;
    private int stage, mode = SPEED;
    private boolean mirrored, requestingPermission, listening, restartSession;
    private AlertDialog dialog;
    private View welcome, hud, mapPanel, speedPanel;
    private TextView speedValue, speedStatus, speedLimitValue;
    private View speedLimitPanel, speedReadout, speedLimitDivider;
    private TextView speedLimitLabel;
    private boolean standaloneSpeedLimit;
    private final RouteSpeedLimitProvider speedLimitProvider = new RouteSpeedLimitProvider();
    private LocationManager locationManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expireFix = () -> showUnavailable(POSITION_PENDING);

    private final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            if (!foregroundStarted || stage == HUD_3D_DEMO || !hasFineLocation()) return;
            if (!usableGpsFix(location)) return; // A poor fix must not replace a valid one.
            warmFix = new Location(location);
            if (!networkSearchComplete) finishNetworkSearch();
            if (!listening || stage != HUD || !resumed) return;
            long ageMs = (SystemClock.elapsedRealtimeNanos()
                    - location.getElapsedRealtimeNanos()) / 1000000L;
            boolean switchingToGps = !usableGpsFix(latestFix);
            latestFix = new Location(location);
            if (switchingToGps) {
                prepareGpsRouteUpgrade();
                android.util.Log.i("VisionHUD", "Positioning: GPS acquired");
                clearPositionMessage();
                speedStatus.setText(gnssStatusLabel());
            }
            if (!location.hasSpeed() || !Float.isFinite(location.getSpeed()) || location.getSpeed() < 0) {
                lastZeroFix = -1;
                zeroSamples = 0;
                speedValue.setText("—");
                updateModeButton();
                if (mode != SPEED) { requestRouteIfReady(); followPosition(); }
                handler.removeCallbacks(expireFix);
                handler.postDelayed(expireFix, FIX_TIMEOUT_MS - ageMs);
                return;
            }
            boolean zero = location.getSpeed() == 0f;
            if (zero && LocationManager.GPS_PROVIDER.equals(location.getProvider())
                    && location.hasAccuracy() && Float.isFinite(location.getAccuracy())
                    && location.getAccuracy() > 0 && location.getAccuracy() <= 15) {
                long fix = location.getElapsedRealtimeNanos() / 1000000L;
                if (lastZeroFix < 0 || fix - lastZeroFix > FIX_TIMEOUT_MS) zeroSamples = 0;
                if (fix > lastZeroFix) zeroSamples++;
                lastZeroFix = fix;
            } else {
                lastZeroFix = -1;
                zeroSamples = 0;
            }
            if (!zero && overviewUntil != 0) endRouteOverview();
            updateModeButton();
            speedValue.setText(String.valueOf(Math.round(location.getSpeed() * 3.6f)));
            speedStatus.setText(gnssStatusLabel());
            if (mode != SPEED) requestRouteIfReady();
            updateSpeedLimit(location);
            if (mode != SPEED && voiceGuidance != null) {
                if (offRoute || (routePending && route != null)) voiceGuidance.suspend();
                else voiceGuidance.onLocation(location);
            }
            updateHudChrome();
            if (mode != SPEED) followPosition();
            handler.removeCallbacks(expireFix);
            handler.postDelayed(expireFix, FIX_TIMEOUT_MS - ageMs);
        }
        @Override public void onProviderDisabled(String provider) {
            resetSbasStatus();
            warmFix = null;
            if (foregroundStarted && resumed && listening && stage == HUD)
                showUnavailable(POSITION_PENDING);
        }
        @Override public void onProviderEnabled(String provider) {
            // Continue listening. Keep the network position until a usable GPS fix arrives.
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
        // Full brightness applies to this Activity window only.
        if (state == null) prefs.edit().putBoolean(BRIGHTNESS, true).apply();
        applyBrightness();
        voiceGuidance = new VoiceGuidanceManager(this);
        assistant = new PersonalAssistant(this);
        voiceGuidance.setEnabled(prefs.getBoolean(VOICE_GUIDANCE, true));
        welcome = findViewById(R.id.welcome);
        hud = findViewById(R.id.hud);
        mapPanel = findViewById(R.id.map_panel);
        speedPanel = findViewById(R.id.speed_panel);
        speedValue = findViewById(R.id.speed_value);
        speedStatus = findViewById(R.id.speed_status);
        speedLimitValue = findViewById(R.id.speed_limit_value);
        speedLimitPanel = findViewById(R.id.speed_limit_panel);
        speedReadout = findViewById(R.id.speed_readout);
        speedLimitDivider = findViewById(R.id.speed_limit_divider);
        speedLimitPanel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r-l != or-ol || b-t != ob-ot) resizeSpeedLimitSign();
        });
        speedLimitLabel = findViewById(R.id.speed_limit_label);
        brandHeader = findViewById(R.id.brand_header);
        headerDivider = findViewById(R.id.header_divider);
        routeSummary = findViewById(R.id.route_summary);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        findViewById(R.id.change_mode).setOnClickListener(v -> {
            if (canChangeMode()) beginSession();
        });
        wakeAssistantPanel = new LinearLayout(this);
        wakeAssistantPanel.setOrientation(LinearLayout.VERTICAL);
        wakeAssistantPanel.setGravity(Gravity.CENTER);
        wakeAssistantPanel.setVisibility(View.GONE);
        wakeAssistantFace = new AssistantFaceView(this);
        wakeAssistantFace.setOnClickListener(view -> {
            if (canTestWake() && wakePanelVisible()) assistant.interruptSpeech();
        });
        wakeAssistantPanel.addView(wakeAssistantFace, new LinearLayout.LayoutParams(dp(110), dp(95)));
        wakeAssistantStatus = label("", 13, 0xffc7d2df, "sans-serif");
        wakeAssistantStatus.setGravity(Gravity.CENTER);
        wakeAssistantStatus.setMaxLines(3);
        wakeAssistantStatus.setPadding(dp(8), 0, dp(8), dp(4));
        wakeAssistantPanel.addView(wakeAssistantStatus, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout hudRow = (LinearLayout) hud;
        hudRow.addView(wakeAssistantPanel, hudRow.indexOfChild(speedPanel),
                new LinearLayout.LayoutParams(-1, -2));
        if (state == null) {
            beginSession();
        } else {
            stage = state.getInt("stage");
            mode = state.getInt("mode", SPEED);
            standaloneSpeedLimit = state.getBoolean("standaloneSpeedLimit", false);
            mirrored = state.getBoolean("mirrored");
            requestingPermission = state.getBoolean("requestingPermission");
            Location restoredNetwork = state.getParcelable("networkFix");
            if (hasLocationAccess() && freshWarmFix(restoredNetwork, NETWORK_FIX_TIMEOUT_MS)) {
                networkFix = new Location(restoredNetwork);
                long ageMs = (SystemClock.elapsedRealtimeNanos() - networkFix.getElapsedRealtimeNanos()) / 1000000L;
                handler.postDelayed(expireNetworkFix, Math.max(0L, NETWORK_FIX_TIMEOUT_MS - ageMs));
            }
            wakeOptIn = state.getBoolean("wakeOptIn", false);
            wakePermissionAsked = state.getBoolean("wakePermissionAsked", false);
            wakePermissionPending = state.getBoolean("wakePermissionPending", false);
            destinationName = state.getString("destinationName", "");
            if (state.containsKey("destinationLat")) {
                if (initializeHere()) {
                    destination = new GeoCoordinates(state.getDouble("destinationLat"),
                            state.getDouble("destinationLng"));
                } else {
                    stage = SEARCH_DESTINATION;
                    destinationName = "";
                }
            }
            renderStage();
        }
    }

    private void beginSession() {
        gpsSearchAnnounced = false;
        visualDriving = false;
        visualMotionSamples = visualStillSamples = 0;
        visualLastSample = -1;
        lastChromeStopped = null;
        cameraDistanceMeters = 650.0;
        wakeOptIn = prefs.getBoolean("wake_enabled", false);
        wakePermissionAsked = false;
        wakePermissionPending = false;
        wakeTransientErrors = 0;
        stopLocation();
        routeSummary.setText("");
        standaloneSpeedLimit = false;
        if (voiceGuidance != null) voiceGuidance.clearRoute();
        destination = null;
        destinationName = "";
        route = null;
        resetNavigationTracking();
        speedLimitProvider.clear();
        routePending = false;
        routeAttempted = false;
        searchGeneration++;
        routeGeneration++;
        destroyMap();
        mirrored = prefs.getBoolean(ALWAYS_MIRROR, false);
        if (!prefs.contains(ALWAYS_MIRROR)) stage = ASK_DEFAULT_MIRROR;
        else if (!prefs.contains(NAV_DISPLAY)) stage = CHOOSE_NAV_DISPLAY;
        else stage = CHOOSE_MODE;
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        renderStage();
    }

    private void renderStage() {
        stopWakeTest();
        finishDestinationAssistant(resumed && stage != HUD);
        pendingMicrophoneRequest = null;
        if (assistant != null) assistant.cancel();
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
        if (stage == HUD) {
            renderHud();
            return;
        }
        hud.setVisibility(View.GONE);
        updateHudChrome();
        welcome.setVisibility(View.VISIBLE);
        findViewById(R.id.change_mode).setVisibility(View.GONE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        switch (stage) {
            case ASK_BRIGHTNESS:
                // Migrate a restored stage from the previous onboarding flow.
                stage = !prefs.contains(ALWAYS_MIRROR) ? ASK_DEFAULT_MIRROR
                        : !prefs.contains(NAV_DISPLAY) ? CHOOSE_NAV_DISPLAY : CHOOSE_MODE;
                renderStage();
                break;
            case ASK_DEFAULT_MIRROR:
                ask("HUD-Modus", "Soll VisionHUD bei jedem Start automatisch spiegelverkehrt angezeigt werden?",
                        () -> saveMirrorDefault(true), () -> saveMirrorDefault(false));
                break;
            case ASK_SESSION_MIRROR:
                ask("HUD-Modus", "Soll das HUD für diesen Start spiegelverkehrt angezeigt werden?",
                        () -> selectMirror(true), () -> selectMirror(false));
                break;
            case ASK_SPEED_LIMIT:
                ask("Tempolimit", "Soll zusätzlich zur aktuellen Geschwindigkeit das Tempolimit angezeigt werden? Ohne Routendaten ist das Kartenlimit derzeit nicht verfügbar.",
                        () -> selectStandaloneSpeedLimit(true), () -> selectStandaloneSpeedLimit(false));
                break;
            case ASK_ORIENTATION:
                ask("Querformat", "Möchtest du für das volle VisionHUD-Erlebnis das Querformat aktivieren?",
                        () -> selectOrientation(true), () -> selectOrientation(false));
                break;
            case CHOOSE_NAV_DISPLAY:
                showNavigationDisplayPicker(true);
                break;
            case HUD_3D_DEMO:
                show3dDemo();
                break;
            case HUD_3D_ROUTE: // Migrate saved state from the previous fullscreen preview.
                stage = HUD;
                renderHud();
                break;
            case CHOOSE_MAP_STYLE:
                showMapStylePicker();
                break;
            case SEARCH_DESTINATION:
                showDestinationPrompt();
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
        dialog = createStyledDialog(content, false);
        showStyledDialog(dialog);
    }

    private AlertDialog createStyledDialog(LinearLayout content, boolean cancelable) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        return new AlertDialog.Builder(this).setView(scroll).setCancelable(cancelable).create();
    }

    private void showStyledDialog(AlertDialog popup) {
        popup.show();
        Window window = popup.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.72f);
            int width = Math.min(dp(560), getResources().getDisplayMetrics().widthPixels - dp(32));
            window.setLayout(Math.max(dp(240), width), -2);
        }
    }

    private void selectStandaloneSpeedLimit(boolean enabled) {
        standaloneSpeedLimit = enabled;
        stage = ASK_ORIENTATION;
        renderStage();
    }

    private void selectOrientation(boolean landscape) {
        prefs.edit().putBoolean("last_landscape", landscape).apply();
        stage = HUD;
        setRequestedOrientation(landscape ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        openHud();
    }

    private void applyBrightness() {
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.screenBrightness = prefs.getBoolean(BRIGHTNESS, true)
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
        stage = prefs.contains(NAV_DISPLAY) ? CHOOSE_MODE : CHOOSE_NAV_DISPLAY;
        renderStage();
    }

    private void showModePicker() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), dp(16));
        content.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xff192b40, 0xff080d16, 0xff05080e}));
        TextView brand = label("VISIONHUD", 12, 0xff8fc7ff, "sans-serif-medium");
        brand.setLetterSpacing(.24f);
        content.addView(brand);
        content.addView(label("Dein Fahrerlebnis", 30, Color.WHITE, "sans-serif-light"));
        content.addView(label("Anzeigemodus auswählen", 14, 0xffa4b5c9, "sans-serif"));
        String[] titles = {"Nur Karte", "Karte + Geschwindigkeit", "Nur Geschwindigkeit", "OBD-spezifisch"};
        for (int row = 0; row < 3; row++) {
            LinearLayout tiles = new LinearLayout(this);
            content.addView(tiles, new LinearLayout.LayoutParams(-1, 0, 1f));
            for (int col = 0; col < 2; col++) {
                final int slot = row * 2 + col;
                final int choice = slot == 5 ? 5 : prefs.getInt("home_tile_" + slot, slot);
                if (choice == 5) { tiles.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1f)); continue; }
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setPadding(dp(10), dp(10), dp(10), dp(10));
                GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        new int[]{0xff25384e, 0xff121c2a, 0xff0d1520});
                surface.setCornerRadius(dp(18));
                surface.setStroke(dp(1), 0xff40556e);
                tile.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33a4d5ff), surface, null));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
                p.setMargins(dp(4), dp(8), dp(4), 0);
                tiles.addView(tile, p);
                TextView title = label(choice == 4 ? "Einstellungen" : titles[choice], 15, Color.WHITE, "sans-serif-medium");
                title.setMinHeight(dp(38));
                title.setLetterSpacing(.015f);
                tile.addView(title);
                View preview = choice < 2 && NAV_3D.equals(prefs.getString(NAV_DISPLAY, NAV_CLASSIC))
                        ? new Hud3dDemoView(this, false, choice == MAP_SPEED) : new View(this) {
                    final android.graphics.Paint paint = new android.graphics.Paint(3);
                    @Override protected void onDraw(android.graphics.Canvas c) {
                        super.onDraw(c);
                        c.save();
                        c.scale(getWidth()/160f, getHeight()/100f);
                        paint.setShader(new android.graphics.LinearGradient(0,0,160,100,0xff192b40,0xff0b111a,android.graphics.Shader.TileMode.CLAMP));
                        c.drawRoundRect(0,0,160,100,10,10,paint);
                        paint.setShader(null);
                        if (choice < 2) {
                            paint.setColor(0xff354b61); paint.setStrokeWidth(4);
                            c.drawLine(0,20,100,75,paint); c.drawLine(20,100,90,0,paint);
                            c.drawLine(0,75,100,40,paint);
                            paint.setColor(0xff53baff); paint.setStrokeWidth(5);
                            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                            c.drawLine(30,100,45,55,paint); c.drawLine(45,55,80,20,paint);
                            android.graphics.Path arrow = new android.graphics.Path();
                            arrow.moveTo(45,45); arrow.lineTo(38,62); arrow.lineTo(45,58); arrow.lineTo(52,62); arrow.close();
                            paint.setColor(Color.WHITE); c.drawPath(arrow,paint);
                        }
                        if (choice == 1 || choice == 2) {
                            float x = choice == 1 ? 126 : 100;
                            paint.setColor(Color.WHITE); paint.setTextSize(choice == 1 ? 30 : 48);
                            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
                            c.drawText("72",x,62,paint); paint.setTextSize(11);
                            c.drawText("km/h",x,78,paint);
                            if (choice == 2) {
                                paint.setColor(0xffe94a4a); c.drawCircle(30,48,20,paint);
                                paint.setColor(Color.WHITE); c.drawCircle(30,48,15,paint);
                                paint.setColor(Color.BLACK); paint.setTextSize(15); c.drawText("80",30,53,paint);
                            }
                        }
                        if (choice == 3) {
                            paint.setColor(0xff687686); paint.setTextSize(15);
                            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
                            c.drawText("OBD-II",80,48,paint); c.drawText("In Entwicklung",80,70,paint);
                        }
                        if (choice == 4) {
                            paint.setColor(0xffa8c9ef); paint.setTextSize(48);
                            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
                            c.drawText("⚙",80,66,paint);
                        }
                        c.restore();
                    }
                };
                tile.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1f));
                TextView footer = label(choice == 3 ? "Demnächst" : choice == 4 ? "System personalisieren  ›" : "Auswählen  ›", 11, 0xff9bbfe5, "sans-serif");
                footer.setPadding(0, dp(5), 0, 0);
                tile.addView(footer);
                tile.setAlpha(0f);
                tile.setTranslationY(dp(12));
                tile.animate().alpha(choice == 3 ? .45f : 1f).translationY(0).setStartDelay(choice * 45L).setDuration(280).start();
                tile.setOnLongClickListener(v -> {
                    String[] names = {"Nur Karte", "Karte + Geschwindigkeit", "Nur Geschwindigkeit", "OBD-spezifisch", "Einstellungen"};
                    String[] slots = new String[5];
                    for (int i = 0; i < 5; i++) slots[i] = (i + 1) + ". " + names[prefs.getInt("home_tile_" + i, i)];
                    new AlertDialog.Builder(this).setTitle("Kachel tauschen mit …").setItems(slots, (d, target) -> {
                        int other = prefs.getInt("home_tile_" + target, target);
                        prefs.edit().putInt("home_tile_" + slot, other).putInt("home_tile_" + target, choice).apply();
                        renderStage();
                    }).show();
                    return true;
                });
                if (choice == 3) { tile.setClickable(false); }
                else if (choice == 4) { tile.setFocusable(true); tile.setOnClickListener(v -> showHomeSettings()); }
                else {
                    tile.setFocusable(true);
                    tile.setOnClickListener(v -> {
                        mode = choice;
                        standaloneSpeedLimit = false;
                        if (mode != SPEED && NAV_3D.equals(prefs.getString(NAV_DISPLAY, NAV_CLASSIC))) {
                            stage = SEARCH_DESTINATION;
                            renderStage();
                        } else {
                            stage = mode == SPEED ? ASK_SPEED_LIMIT : CHOOSE_MAP_STYLE;
                            renderStage();
                        }
                    });
                }
            }
        }
        dialog = new AlertDialog.Builder(this).setView(content, 0, 0, 0, 0).setCancelable(false).create();
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0xff090d13));
            window.setLayout(-1, -1);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
    }

    private void showAddressSetup(String key, Runnable done) {
        if (dialog != null) dialog.dismiss();
        String title = key.equals("home") ? "Heimatadresse" : "Arbeitsadresse";
        LinearLayout content = newDialogContent("NAVIGATION / EINRICHTUNG", title,
                "Optionalen Ort speichern. Es wird keine Route gestartet.");
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Adresse suchen");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xff9aa9bc);
        content.addView(input);
        LinearLayout actions = new LinearLayout(this);
        content.addView(actions);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        content.addView(results);
        Runnable finish = () -> {
            searchGeneration++;
            prefs.edit().putBoolean("setup_" + key, true).apply();
            done.run();
        };
        addAction(actions, "Überspringen", false, finish);
        addAction(actions, "Suchen", true, () -> {
            results.removeAllViews();
            String query = input.getText().toString().trim();
            int request = ++searchGeneration;
            if (query.length() < 3 || !initializeHere()) {
                results.addView(label("Adresse prüfen oder HERE-Verbindung prüfen.", 14, Color.WHITE, "sans-serif"));
                return;
            }
            SearchOptions options = new SearchOptions();
            options.languageCode = LanguageCode.DE_DE;
            options.maxItems = 6;
            results.addView(label("Suche läuft …", 14, Color.WHITE, "sans-serif"));
            searchEngine.searchByText(new TextQuery(query, new TextQuery.Area(demoOrigin())), options, (error, places) -> {
                if (isFinishing() || isDestroyed() || request != searchGeneration) return;
                results.removeAllViews();
                if (error != null || places == null || places.isEmpty()) {
                    results.addView(label("Keine Treffer oder Suche fehlgeschlagen.", 14, Color.WHITE, "sans-serif"));
                    return;
                }
                for (Place place : places) {
                    GeoCoordinates coordinates = place.getGeoCoordinates();
                    if (coordinates == null) continue;
                    LinearLayout row = new LinearLayout(this);
                    results.addView(row);
                    addAction(row, place.getAddress().addressText, false, () -> {
                        prefs.edit().putLong("saved_" + key + "_lat", Double.doubleToRawLongBits(coordinates.latitude))
                            .putLong("saved_" + key + "_lon", Double.doubleToRawLongBits(coordinates.longitude))
                            .putString("saved_" + key + "_name", place.getAddress().addressText).apply();
                        finish.run();
                    });
                }
            });
        });
        showCustomDialog(content);
    }

    private void showHomeSettings() {
        if (dialog != null) dialog.dismiss();
        LinearLayout content = newDialogContent("SYSTEM", "Einstellungen", "VisionHUD personalisieren");
        TextView positioning = label(sbasDiagnosticSummary(), 13, 0xffc7d2df, "sans-serif");
        positioning.setPadding(dp(8), dp(6), dp(8), dp(6));
        content.addView(positioning);
        LinearLayout nav = new LinearLayout(this);
        content.addView(nav);
        addAction(nav, "Navigationsdarstellung: " + (NAV_3D.equals(prefs.getString(NAV_DISPLAY, NAV_CLASSIC)) ? "3D (Standvorschau)" : "Klassisch"), false, () -> showNavigationDisplayPicker(false));
        LinearLayout demo = new LinearLayout(this);
        content.addView(demo);
        addAction(demo, "3D-HUD im Stand ansehen", false, this::open3dDemo);
        LinearLayout routeDemo = new LinearLayout(this);
        content.addView(routeDemo);
        addAction(routeDemo, "2D-HUD · Standbild-Demo", false, () -> openRealRouteDemo(false));
        LinearLayout routeDemo3d = new LinearLayout(this);
        content.addView(routeDemo3d);
        addAction(routeDemo3d, "3D-Navigationsdemo · HERE", false, () -> openRealRouteDemo(true));
        for (String key : new String[]{"home", "work"}) {
            LinearLayout row = new LinearLayout(this);
            content.addView(row);
            addAction(row, (key.equals("home") ? "Heimatadresse" : "Arbeitsadresse")
                            + (hasSavedDestination(key) ? " · gespeichert" : " · nicht gespeichert") + " · ändern",
                    false, () -> showAddressSetup(key, this::showHomeSettings));
        }
        String[] keys = {BRIGHTNESS, ALWAYS_MIRROR, MAP_DETAIL_MODE, VOICE_GUIDANCE, "wake_enabled", DND_OPT_IN};
        String[] names = {"Maximale Helligkeit (diese Sitzung)", "HUD-Spiegelung", "Detaillierte Karte", "Sprachhinweise", "Hey BMW im Stand", "Nicht stören"};
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            android.widget.CheckBox check = new android.widget.CheckBox(this);
            check.setText(names[i]); check.setTextColor(Color.WHITE);
            check.setChecked(prefs.getBoolean(key, key.equals(VOICE_GUIDANCE) || key.equals(BRIGHTNESS)));
            check.setOnCheckedChangeListener((b, enabled) -> {
                if (key.equals(DND_OPT_IN)) setDndPreference(enabled);
                else prefs.edit().putBoolean(key, enabled).apply();
                if (key.equals(BRIGHTNESS)) applyBrightness();
                if (key.equals(ALWAYS_MIRROR)) mirrored = enabled;
                if (key.equals(VOICE_GUIDANCE)) voiceGuidance.setEnabled(enabled);
                if (key.equals("wake_enabled")) wakeOptIn = enabled;
            });
            content.addView(check);
        }
        LinearLayout actions = new LinearLayout(this);
        content.addView(actions);
        addAction(actions, "Zurück", true, this::renderStage);
        showCustomDialog(content);
    }

    private void showNavigationDisplayPicker(boolean firstRun) {
        if (dialog != null) dialog.dismiss();
        LinearLayout content = newDialogContent("DISPLAY / NAVIGATION", "Navigationsdarstellung",
                "Wähle deine bevorzugte Ansicht. Die Auswahl bleibt gespeichert und ist in den Einstellungen änderbar. 3D erscheint im normalen HUD im Stand. Bei Bewegung oder unsicherem GPS pausiert die 3D-Vorschau, ohne zur 2D-Karte zu wechseln.");
        for (String value : new String[]{NAV_CLASSIC, NAV_3D}) {
            boolean three = NAV_3D.equals(value);
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(dp(12), dp(10), dp(12), dp(10));
            tile.setBackground(panel(0xff111a26, 12, 0xff4a779e));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(12);
            content.addView(tile, lp);
            TextView title = label((value.equals(prefs.getString(NAV_DISPLAY, NAV_CLASSIC)) ? "✓  " : "")
                    + (three ? "3D HUD · Standvorschau" : "2D · Klassische HERE-Karte"), 18, Color.WHITE, "sans-serif-medium");
            tile.addView(title);
            if (three) {
                Hud3dDemoView preview = new Hud3dDemoView(this, false, false);
                tile.addView(preview, new LinearLayout.LayoutParams(-1, dp(115)));
            }
            tile.addView(label(three ? "Perspektivische HERE-Route im normalen HUD, im Stand"
                    : "Bisherige Live-Karte mit Clean- und Detailprofil", 13, 0xffc7d2df, "sans-serif"));
            tile.setFocusable(true);
            tile.setOnClickListener(v -> {
                prefs.edit().putString(NAV_DISPLAY, value).apply();
                if (firstRun) { stage = CHOOSE_MODE; renderStage(); }
                else showHomeSettings();
            });
        }
        if (!firstRun) {
            LinearLayout actions = new LinearLayout(this);
            content.addView(actions);
            addAction(actions, "Zurück", false, this::showHomeSettings);
        }
        showCustomDialog(content);
    }

    private void openRealRouteDemo(boolean threeD) {
        if (threeD && !initializeHere()) {
            Toast.makeText(this, "HERE nicht verfügbar", Toast.LENGTH_LONG).show();
            return;
        }
        // Separate activity: does not replace live routing or write synthetic GPS.
        android.content.Intent intent = new android.content.Intent(this, HudRouteDemoActivity.class);
        intent.putExtra("3d", threeD);
        intent.putExtra("mirror", prefs.getBoolean(ALWAYS_MIRROR, false));
        intent.putExtra("detail", !cleanMap());
        startActivity(intent);
    }

    private void open3dDemo() {
        stopLocation();
        stopWarmLocation();
        stage = HUD_3D_DEMO;
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        renderStage();
    }

    private void close3dDemo() {
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        stage = CHOOSE_MODE;
        warmLocation();
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        renderStage();
    }

    private void show3dDemo() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(Color.BLACK);
        TextView notice = label("VISIONHUD 3D  /  SIMULATION – NUR IM STAND", 12, Color.WHITE, "sans-serif-medium");
        notice.setGravity(Gravity.CENTER);
        notice.setPadding(dp(8), dp(5), dp(8), dp(5));
        content.addView(notice);
        Hud3dDemoView renderer = new Hud3dDemoView(this, mirrored, true);
        content.addView(renderer, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout actions = new LinearLayout(this);
        content.addView(actions);
        addAction(actions, "Gerade", false, () -> renderer.setScene(0));
        addAction(actions, "Links", false, () -> renderer.setScene(1));
        addAction(actions, "Rechts", false, () -> renderer.setScene(2));
        addAction(actions, "Kreis", false, () -> renderer.setScene(3));
        addAction(actions, "Autobahn", false, () -> renderer.setScene(4));
        addAction(actions, "Spiegeln", false, () -> renderer.setMirrored(!renderer.isMirrored()));
        addAction(actions, "Ende", true, this::close3dDemo);
        dialog = new AlertDialog.Builder(this).setView(content, 0, 0, 0, 0).setCancelable(false).create();
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            window.setLayout(-1, -1);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
    }

    // The existing HUD, route engine, speed panel and assistant remain the
    // owners of the session. 3D is a passive, parked-only visualization layer.
    private boolean selected3d() {
        return prefs != null && NAV_3D.equals(prefs.getString(NAV_DISPLAY, NAV_CLASSIC))
                && mode != SPEED;
    }

    private void updateEmbedded3d() {
        if (!selected3d() || stage != HUD) {
            if (embedded3d != null) embedded3d.setVisibility(View.GONE);
            return;
        }
        if (embedded3d == null) {
            embedded3d = new Hud3dDemoView(this, false, mode == MAP_SPEED);
            embedded3d.setEmbeddedPreview(true);
            ((FrameLayout) mapPanel).addView(embedded3d, new FrameLayout.LayoutParams(-1, -1));
        }
        embedded3d.setVisibility(View.VISIBLE);
        if (!wakePanelVisible() || !wakeInMapArea) embedded3d.bringToFront();
        else wakeAssistantPanel.bringToFront();
        if (approximateRoute && route != null) {
            if (ensureEmbeddedRouteGeometry()) {
                embedded3d.setPlanningRoutePreview(embedded3dGeometry, "Routenvorschau");
                maybeAnnounceGpsSearch();
            } else {
                embedded3d.setPreviewStatus("HERE-Geometrie nicht verfügbar");
            }
            return;
        }
        if (route == null && !usableGpsFix(latestFix) && freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS)) {
            embedded3d.setPreviewStatus(routePending ? "3D-Route wird berechnet …"
                    : networkFix.getAccuracy() > MAX_NETWORK_PLANNING_ACCURACY
                    ? "Netzwerkposition zu ungenau für Route"
                    : routeAttempted ? "HERE-Route nicht verfügbar"
                    : "Netzwerkposition gefunden · Route wird vorbereitet");
            return;
        }
        boolean parked = resumed && canChangeMode() && latestFix != null && latestFix.hasSpeed()
                && latestFix.getSpeed() == 0f && latestFix.hasAccuracy()
                && Float.isFinite(latestFix.getAccuracy()) && latestFix.getAccuracy() > 0
                && latestFix.getAccuracy() <= 15;
        if (!parked) {
            if (latestFix != null && latestFix.hasSpeed() && latestFix.getSpeed() > 0f) {
                embedded3d.setPreviewStatus("3D-Vorschau nur im Stand");
            } else if (route != null && ensureEmbeddedRouteGeometry()) {
                embedded3d.setPlanningRoutePreview(embedded3dGeometry, "Routenvorschau");
            } else {
                embedded3d.setPreviewStatus(routePending ? "3D-Route wird berechnet …" : positioningMessage());
            }
            return;
        }
        if (route == null || routePending || offRoute || voiceGuidance == null) {
            if (route != null && ensureEmbeddedRouteGeometry()) {
                embedded3d.setPlanningRoutePreview(embedded3dGeometry, "Route wird geprüft");
            } else embedded3d.setPreviewStatus("HERE-Route wird geprüft …");
            return;
        }
        double fraction = voiceGuidance.remainingFraction(latestFix);
        if (!Double.isFinite(fraction)) {
            if (ensureEmbeddedRouteGeometry())
                embedded3d.setPlanningRoutePreview(embedded3dGeometry, "GNSS-Position wird geprüft");
            else embedded3d.setPreviewStatus("GPS-Position auf Route wird geprüft …");
            return;
        }
        if (!ensureEmbeddedRouteGeometry()) {
            embedded3d.setPreviewStatus("HERE-Geometrie nicht verfügbar");
            return;
        }
        Integer limit = mode == MAP_SPEED ? speedLimitProvider.findLimit(latestFix) : null;
        embedded3d.setPreviewReadouts("0", limit);
        embedded3d.setRoutePreview(embedded3dGeometry,
                embedded3dGeometry.length * Math.max(0, Math.min(1, 1 - fraction)));
    }

    private void maybeAnnounceGpsSearch() {
        if (gpsSearchAnnounced || !foregroundStarted || !resumed || !listening
                || stage != HUD || usableGpsFix(latestFix)
                || !freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS)
                || voiceGuidance == null || assistant == null || assistant.isBusy()
                || wakeRecognizer != null || wakePanelVisible()) return;
        if (voiceGuidance.speakPositionStatus("Suche nach einem GNSS-Signal."))
            gpsSearchAnnounced = true;
    }

    private boolean ensureEmbeddedRouteGeometry() {
        if (route == null) return false;
        if (embedded3dSource != route) {
            embedded3dSource = route;
            embedded3dGeometry = null;
            try {
                HudRoutePreview candidate = new HudRoutePreview(route);
                if (candidate.valid()) embedded3dGeometry = candidate;
            } catch (RuntimeException | LinkageError error) {
                android.util.Log.w("VisionHUD", "3D preview geometry unavailable", error);
            }
        }
        return embedded3dGeometry != null;
    }

    private void showMapStylePicker() {
        LinearLayout content = newDialogContent("DISPLAY / KARTE", "Kartendarstellung",
                "Wähle Clean oder Detail. Live-Verkehr bleibt in beiden Varianten sichtbar.");
        for (boolean detail : new boolean[]{false, true}) {
            android.widget.Button button = new android.widget.Button(this);
            button.setAllCaps(false);
            button.setText((detail != cleanMap() ? "✓  " : "") +
                    (detail ? "Detail – mehr Straßen und Verkehrsmeldungen" : "Clean – reduzierte Karte und kräftige Route"));
            button.setTextColor(Color.WHITE);
            button.setBackground(panel(0xff202d3d, 9, 0xff52647a));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = dp(12);
            content.addView(button, p);
            button.setOnClickListener(v -> {
                prefs.edit().putBoolean(MAP_DETAIL_MODE, detail).apply();
                stage = SEARCH_DESTINATION;
                renderStage();
            });
        }
        LinearLayout actions = new LinearLayout(this);
        content.addView(actions);
        addAction(actions, "Zurück", false, () -> { stage = CHOOSE_MODE; renderStage(); });
        showCustomDialog(content);
    }

    private void showDestinationPrompt() {
        for (String key : new String[]{"home", "work"}) {
            if (!prefs.getBoolean("setup_" + key, false)) {
                if (prefs.contains("saved_" + key + "_lat")) {
                    prefs.edit().putBoolean("setup_" + key, true).apply();
                } else {
                    showAddressSetup(key, this::renderStage);
                    return;
                }
            }
        }

        LinearLayout content = newDialogContent("NAVIGATION",
                "Wohin?", "Adresse, Ort, Zuhause oder Arbeit. Start: beste verfügbare Position.");
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setHint("Adresse, Ort oder POI");
        input.setHintTextColor(0xff9aa9bc);
        input.setTextColor(Color.WHITE);
        input.setTextSize(17);
        input.setPadding(dp(12), dp(12), dp(12), dp(12));
        input.setBackground(panel(0xff202d3d, 8, 0xff52647a));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, -2);
        inputParams.topMargin = dp(14);
        content.addView(input, inputParams);
        LinearLayout voiceActions = new LinearLayout(this);
        voiceActions.setOrientation(LinearLayout.HORIZONTAL);
        content.addView(voiceActions);
        AssistantFaceView face = new AssistantFaceView(this);
        face.setVisibility(View.GONE);
        face.setOnClickListener(v -> {
            if (stage == SEARCH_DESTINATION && resumed && destinationAssistantHide != null)
                assistant.interruptSpeech();
        });
        content.addView(face, new LinearLayout.LayoutParams(-1, dp(115)));
        TextView voiceStatus = label("", 13, 0xffc7d2df, "sans-serif");
        voiceStatus.setGravity(Gravity.CENTER);
        voiceStatus.setVisibility(View.GONE);
        content.addView(voiceStatus, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout cancelRow = new LinearLayout(this);
        cancelRow.setVisibility(View.GONE);
        content.addView(cancelRow);
        Runnable hideDestinationAssistant = () -> {
            voiceStatus.setVisibility(View.GONE);
            cancelRow.setVisibility(View.GONE);
            if (resumed && stage == SEARCH_DESTINATION && face.isShown()) {
                face.animateExit(() -> {
                    face.setVisibility(View.GONE);
                    face.resetExitAnimation();
                });
            } else {
                face.setVisibility(View.GONE);
                face.resetExitAnimation();
            }
        };
        addAction(cancelRow, "Abbrechen", false, () -> finishDestinationAssistant(true));
        android.widget.CheckBox voice = new android.widget.CheckBox(this);
        voice.setText("Sprachhinweise (Deutsch, experimentell)");
        voice.setTextColor(Color.WHITE);
        voice.setChecked(prefs.getBoolean(VOICE_GUIDANCE, true));
        voice.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(VOICE_GUIDANCE, checked).apply();
            voiceGuidance.setEnabled(checked);
        });
        content.addView(voice, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        content.addView(actions);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        addAction(actions, "Zurück", false, () -> {
            searchGeneration++;
            stage = CHOOSE_MODE;
            renderStage();
        });
        Runnable search = () -> searchDestinations(input.getText().toString().trim(), results);
        addAction(voiceActions, "Mikrofon · Ziel sprechen", false, () -> {
            if (assistant.isBusy() || destinationAssistantHide != null) return;
            LinearLayout consent = newDialogContent("PERSONAL ASSISTANT", "Spracheingabe",
                    "Sprich einfach den Namen einer Stadt, eines Ortes oder eine Adresse.\n\n"
                    + "Android kann für die Spracherkennung einen Online-Dienst verwenden. Der erkannte Zieltext wird an HERE gesendet. Du bestätigst das Ziel selbst.");
            LinearLayout consentActions = new LinearLayout(this);
            consentActions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams consentParams = new LinearLayout.LayoutParams(-1, -2);
            consentParams.topMargin = dp(20);
            consent.addView(consentActions, consentParams);
            AlertDialog consentPopup = createStyledDialog(consent, true);
            addAction(consentActions, "Abbrechen", false, consentPopup::dismiss);
            addAction(consentActions, "Sprechen", true, () -> {
                consentPopup.dismiss();
                requestMicrophone(() -> {
                        if (stage != SEARCH_DESTINATION || !resumed || isFinishing()
                                || destinationAssistantHide != null) return;
                        destinationAssistantHide = hideDestinationAssistant;
                        face.resetExitAnimation();
                        face.setVisibility(View.VISIBLE);
                        voiceStatus.setVisibility(View.VISIBLE);
                        voiceStatus.setText("Mikrofon wird vorbereitet …");
                        cancelRow.setVisibility(View.VISIBLE);
                        // Wait for the opening tone before enabling the microphone.
                        playAssistantSoundResource(() -> {
                            if (destinationAssistantHide != hideDestinationAssistant
                                    || stage != SEARCH_DESTINATION || !resumed || isFinishing()) return;
                            assistant.listen(face, voiceStatus, query -> {
                                if (destinationAssistantHide != hideDestinationAssistant
                                        || stage != SEARCH_DESTINATION || !resumed || isFinishing()) return;
                                if (VoiceChoice.index(query) < 0 && VoiceChoice.scroll(query) == 0) {
                                    input.setText(query);
                                    input.setSelection(input.length());
                                }
                                searchDestinations(query, results, assistant::continueAfterSearch);
                            }, false, () -> finishDestinationAssistant(true), null);
                            assistant.setSelectionContext(results.getChildCount() > 0
                                    && results.getChildAt(0).isClickable());
                        });
                });
            });
            showStyledDialog(consentPopup);
        });
        addAction(actions, "Suchen", true, () -> {
            finishDestinationAssistant(true);
            search.run();
        });
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        input.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            finishDestinationAssistant(true);
            search.run();
            return true;
        });
        content.addView(results);
        showCustomDialog(content);
    }

    private boolean initializeHere() {
        if (searchEngine != null && routingEngine != null) return true;
        try {
            ApplicationInfo info = getPackageManager().getApplicationInfo(
                    getPackageName(), PackageManager.GET_META_DATA);
            String id = info.metaData.getString("visionhud.HERE_ACCESS_KEY_ID", "");
            String secret = info.metaData.getString("visionhud.HERE_ACCESS_KEY_SECRET", "");
            if (id.trim().isEmpty() || secret.trim().isEmpty()) return false;
            if (SDKNativeEngine.getSharedInstance() == null) {
                SDKNativeEngine.makeSharedInstance(getApplicationContext(),
                        new SDKOptions(AuthenticationMode.withKeySecret(id, secret)));
            }
            if (searchEngine == null) searchEngine = new SearchEngine();
            if (routingEngine == null) routingEngine = new RoutingEngine();
            return true;
        } catch (PackageManager.NameNotFoundException | InstantiationErrorException | RuntimeException e) {
            return false;
        }
    }

    private boolean hasSavedDestination(String key) {
        return prefs.contains("saved_" + key + "_lat") && prefs.contains("saved_" + key + "_lon");
    }

    private GeoCoordinates savedCoordinates(String key) {
        return new GeoCoordinates(
                Double.longBitsToDouble(prefs.getLong("saved_" + key + "_lat", 0)),
                Double.longBitsToDouble(prefs.getLong("saved_" + key + "_lon", 0)));
    }

    private void savePlace(String key, Place place) {
        GeoCoordinates coordinates = place.getGeoCoordinates();
        if (coordinates == null) return;
        prefs.edit().putLong("saved_" + key + "_lat", Double.doubleToRawLongBits(coordinates.latitude))
                .putLong("saved_" + key + "_lon", Double.doubleToRawLongBits(coordinates.longitude))
                .putString("saved_" + key + "_name", place.getAddress().addressText).apply();
        Toast.makeText(this, "Adresse gespeichert", Toast.LENGTH_SHORT).show();
        renderStage();
    }

    private void selectInitialDestination(GeoCoordinates coordinates, String name) {
        searchGeneration++;
        destination = coordinates;
        destinationName = name;
        route = null;
        resetNavigationTracking();
        routeGeneration++;
        speedLimitProvider.clear();
        routeAttempted = false;
        routePending = false;
        stage = ASK_ORIENTATION;
        renderStage();
    }

    private void searchDestinations(String query, LinearLayout results) {
        searchDestinations(query, results, null);
    }

    private void searchDestinations(String query, LinearLayout results, java.util.function.Consumer<String> feedback) {
        String command = query.toLowerCase(java.util.Locale.GERMAN).trim().replaceAll("[.!?]+$", "");
        if (feedback != null) {
            int number = VoiceChoice.index(query);
            if (number > 0) {
                View item = results.getChildAt(number - 1);
                if (item != null && item.isClickable()) item.performClick();
                else feedback.accept("Dieser Treffer ist nicht verfügbar. Nenne eine angezeigte Nummer oder ein Ziel.");
                return;
            }
            int scrollDirection = VoiceChoice.scroll(query);
            if (scrollDirection != 0) {
                android.view.ViewParent parent = results.getParent();
                while (parent != null && !(parent instanceof android.widget.ScrollView)) parent = parent.getParent();
                if (parent instanceof android.widget.ScrollView) {
                    android.widget.ScrollView scroll = (android.widget.ScrollView) parent;
                    scroll.smoothScrollBy(0, scrollDirection * dp(240));
                }
                feedback.accept("Sage eine Nummer, um einen Treffer auszuwählen.");
                return;
            }
        }
        String key = VoiceChoice.savedDestination(query);
        if (key != null) {
            android.util.Log.i("VisionHUD", "Saved destination initial: " + key + ", stored=" + hasSavedDestination(key));
            if (hasSavedDestination(key) && initializeHere()) {
                GeoCoordinates coordinates = savedCoordinates(key);
                // Commit the destination once; avoid rendering an intermediate
                // orientation dialog that immediately destroys the assistant UI.
                finishDestinationAssistant(false);
                searchGeneration++;
                destination = coordinates;
                destinationName = VoiceChoice.savedDestinationAlias(key);
                routeGeneration++;
                route = null;
                routePending = false;
                routeAttempted = false;
                resetNavigationTracking();
                speedLimitProvider.clear();
                selectOrientation(true);
            } else {
                results.removeAllViews();
                results.addView(label("Adresse nicht verfügbar. Bitte in den Einstellungen festlegen.", 14, Color.WHITE, "sans-serif"));
                if (feedback != null) feedback.accept(!hasSavedDestination(key)
                        ? "Bitte hinterlege zuerst die Adresse in den Einstellungen."
                        : "Die HERE-Navigation ist gerade nicht verfügbar.");
            }
            return;
        }
        assistant.setSelectionContext(false);
        results.removeAllViews();
        int request = ++searchGeneration;
        if (query.length() < 3) {
            results.addView(label("Bitte mindestens drei Zeichen eingeben.", 14, 0xffc7d2df, "sans-serif"));
            if (feedback != null) feedback.accept("Bitte nenne ein genaueres Ziel.");
            return;
        }
        if (!initializeHere()) {
            results.addView(label("HERE SDK oder Zugangsdaten fehlen.", 14, 0xffc7d2df, "sans-serif"));
            if (feedback != null) feedback.accept("Die Kartensuche ist nicht verfügbar. Du kannst abbrechen oder ein anderes Ziel versuchen.");
            return;
        }
        results.addView(label("Suche läuft …", 14, 0xffc7d2df, "sans-serif"));
        SearchOptions options = new SearchOptions();
        options.languageCode = LanguageCode.DE_DE;
        options.maxItems = 6;
        TextQuery textQuery = new TextQuery(query, new TextQuery.Area(demoOrigin()));
        searchEngine.searchByText(textQuery, options, (error, places) -> {
            if (isFinishing() || isDestroyed() || stage != SEARCH_DESTINATION || request != searchGeneration) return;
            results.removeAllViews();
            if (error != null || places == null || places.isEmpty()) {
                results.addView(label(error == null ? "Keine Treffer." : "Suche fehlgeschlagen: " + error.name(),
                        14, 0xffc7d2df, "sans-serif"));
                if (feedback != null) feedback.accept(error == null ? "Ich habe keinen Treffer gefunden. Welches andere Ziel meinst du?" : "Die Suche ist fehlgeschlagen. Möchtest du es erneut versuchen?");
                return;
            }
            int validPlaces = 0;
            for (Place place : places) {
                if (place.getGeoCoordinates() == null) continue;
                validPlaces++;
                TextView item = label(validPlaces + ". " + place.getTitle() + "\n" + place.getAddress().addressText,
                        16, Color.WHITE, "sans-serif");
                item.setPadding(dp(12), dp(12), dp(12), dp(12));
                item.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),
                        panel(0xff202d3d, 8, 0xff3d5168), null));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                params.topMargin = dp(8);
                results.addView(item, params);
                item.setFocusable(true);
                item.setOnClickListener(v -> selectInitialDestination(place.getGeoCoordinates(), place.getTitle()));

            }
            if (feedback != null) {
                assistant.setSelectionContext(validPlaces > 0);
                feedback.accept(validPlaces == 0 ? "Kein nutzbares Ziel gefunden. Nenne bitte ein anderes Ziel."
                        : "Welche Nummer soll ich auswählen?");
            }
        });
    }

    private void openHud() {
        stage = HUD;
        renderStage();
        requestSpeedAccess();
    }

    private boolean canChangeMode() {
        long age = SystemClock.elapsedRealtime() - lastZeroFix;
        return stage == HUD && listening && lastZeroFix >= 0 && age >= 0
                && age < FIX_TIMEOUT_MS && zeroSamples >= 2;
    }

    private void updateModeButton() {
        View button = findViewById(R.id.change_mode);
        button.setScaleX(stage == HUD && mirrored ? -1f : 1f);
        boolean enabled = canChangeMode() && !isRouteOverview();
        button.setEnabled(enabled);
        button.setVisibility(enabled ? View.VISIBLE : View.GONE);
        if (!canTestWake()) {
            // Suspend recognition during movement or uncertain positioning.
            // Retain the user's opt-in so fresh stationary fixes can rearm it.
            stopWakeTest();
        }
        prepareWakeAssistant();
        updateEmbedded3d();
    }

    private void logWakeStartupState(String state) {
        if (state.equals(lastWakeStartupState)) return;
        lastWakeStartupState = state;
        android.util.Log.i("VisionHUD", "Wake startup: " + state);
    }

    private void prepareWakeAssistant() {
        if (stage != HUD || !resumed || isFinishing()) return;
        if (!wakeOptIn) {
            logWakeStartupState("disabled for this session");
            return;
        }
        if (requestingPermission || dndPromptShowing || !hasFineLocation()) {
            logWakeStartupState("waiting for permission or dialog");
            return;
        }
        // Prepare the permission as soon as the HUD opens, without opening the
        // microphone before fresh stationary GPS fixes confirm the test is safe.
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            logWakeStartupState("waiting for microphone permission");
            if (!wakePermissionAsked && !wakePermissionPending) {
                wakePermissionAsked = true;
                wakePermissionPending = true;
                android.util.Log.i("VisionHUD", "Preparing wake microphone permission at HUD startup");
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_WAKE_TEST);
            }
            return;
        }
        if (!canTestWake()) {
            logWakeStartupState("waiting for confirmed stationary GPS fixes");
            return;
        }
        logWakeStartupState("stationary; wake recognition eligible");
        if (!wakePanelVisible() && wakeRecognizer == null
                && wakeHandoff == null && wakeRetry == null && wakePlayer == null && !wakeClosing)
            startWakeTest();
    }

    private boolean canTestWake() {
        // The map overview is a visual mode, not a movement exemption.
        return resumed && canChangeMode() && !isFinishing();
    }

    private void stopWakeRecognition() {
        if (wakeTestTimeout != null) handler.removeCallbacks(wakeTestTimeout);
        wakeTestTimeout = null;
        android.speech.SpeechRecognizer old = wakeRecognizer;
        wakeRecognizer = null;
        if (old != null) {
            old.cancel();
            old.destroy();
        }
    }

    private boolean wakePanelVisible() {
        return wakeAssistantPanel != null && wakeAssistantPanel.getVisibility() == View.VISIBLE;
    }

    private void placeWakePanel(boolean inMapArea) {
        if (wakeAssistantPanel == null) return;
        android.view.ViewGroup target = inMapArea ? (FrameLayout) mapPanel : (LinearLayout) hud;
        if (wakeAssistantPanel.getParent() != target) {
            android.view.ViewParent parent = wakeAssistantPanel.getParent();
            if (parent instanceof android.view.ViewGroup)
                ((android.view.ViewGroup) parent).removeView(wakeAssistantPanel);
            if (inMapArea) {
                target.addView(wakeAssistantPanel, new FrameLayout.LayoutParams(-1, -1));
            } else {
                boolean landscape = getResources().getConfiguration().orientation
                        == Configuration.ORIENTATION_LANDSCAPE;
                target.addView(wakeAssistantPanel, target.indexOfChild(speedPanel),
                        new LinearLayout.LayoutParams(landscape ? dp(130) : -1,
                                landscape ? -1 : -2));
            }
        }
        wakeInMapArea = inMapArea;
        wakeAssistantPanel.setBackgroundColor(inMapArea ? Color.BLACK : Color.TRANSPARENT);
        // mapPanel already mirrors its children, so do not mirror twice.
        wakeAssistantPanel.setScaleX(inMapArea ? 1f : mirrored ? -1f : 1f);
        if (inMapArea) wakeAssistantPanel.bringToFront();
    }

    private void hideWakePanel() {
        if (wakeAssistantFace != null) wakeAssistantFace.resetExitAnimation();
        if (wakeAssistantPanel != null) {
            wakeAssistantPanel.setVisibility(View.GONE);
            if (wakeInMapArea) placeWakePanel(false);
        }
        if (wakeAssistantStatus != null) wakeAssistantStatus.setText("");
        parkedResults.clear();
        parkedSearchGeneration++;
    }

    private void stopWakeTest() {
        wakeCloseGeneration++;
        wakeClosing = false;
        wakeCloseStarted = -1L;
        stopWakeRecognition();
        if (wakeRetry != null) handler.removeCallbacks(wakeRetry);
        wakeRetry = null;
        releaseWakePlayer();
        if (wakeHandoff != null) handler.removeCallbacks(wakeHandoff);
        wakeHandoff = null;
        if (wakePanelVisible() && assistant != null) assistant.cancel();
        hideWakePanel();
    }

    private void scheduleWakeRetry() {
        scheduleWakeRetry(wakeTransientErrors == 0 ? WAKE_NORMAL_RETRY_MS : WAKE_ERROR_RETRY_MS);
    }

    private void scheduleWakeRetry(long delayMs) {
        if (!wakeOptIn || !canTestWake() || wakeRetry != null || wakeClosing) return;
        wakeRetry = () -> {
            wakeRetry = null;
            startWakeTest();
        };
        handler.postDelayed(wakeRetry, delayMs);
    }

    // Foreground opt-in parked prototype using discrete local recognition sessions.
    @SuppressWarnings("MissingPermission")
    private void startWakeTest() {
        if (!wakeOptIn || !canTestWake() || wakeRecognizer != null
                || wakePanelVisible() || wakeHandoff != null || wakePlayer != null || wakeClosing
                || assistant.isBusy()
                || ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                   != PackageManager.PERMISSION_GRANTED) return;
        if (android.os.Build.VERSION.SDK_INT < 31
                || !android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            wakeOptIn = false;
            Toast.makeText(this, "Lokale Wake-Word-Spracherkennung nicht verfügbar", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            final android.speech.SpeechRecognizer active =
                    android.speech.SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            wakeRecognizer = active;
            active.setRecognitionListener(new android.speech.RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle p) {
                    if (wakeRecognizer == active) {
                        android.util.Log.i("VisionHUD", "Wake recognition ready (parked)");
                        if (wakeCloseStarted >= 0L) {
                            android.util.Log.i("VisionHUD", "Wake rearm after close: "
                                    + (SystemClock.elapsedRealtime() - wakeCloseStarted) + " ms");
                            wakeCloseStarted = -1L;
                        }
                    }
                }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onPartialResults(Bundle b) {
                    // Wait for the final utterance: activating on "Hey BMW" alone
                    // can discard the saved-destination command that follows it.
                }
                @Override public void onEvent(int t, Bundle b) {}
                @Override public void onError(int error) {
                    if (wakeRecognizer != active) return;
                    stopWakeRecognition();
                    android.util.Log.w("VisionHUD", "Wake recognition error " + error);
                    if (error == android.speech.SpeechRecognizer.ERROR_NO_MATCH
                            || error == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        wakeTransientErrors = 0;
                        scheduleWakeRetry();
                    } else if ((error == android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                            || error == android.speech.SpeechRecognizer.ERROR_CLIENT
                            || error == android.speech.SpeechRecognizer.ERROR_SERVER)
                            && ++wakeTransientErrors <= 3) {
                        scheduleWakeRetry();
                    } else {
                        wakeOptIn = false;
                        android.util.Log.w("VisionHUD", "Wake recognition disabled after error");
                    }
                }
                @Override public void onResults(Bundle b) {
                    if (wakeRecognizer != active) return;
                    String saved = wakeSavedDestination(b);
                    if (saved != null || wakeWordMatches(b, false)) {
                        acceptWake(active, saved);
                    } else {
                        wakeTransientErrors = 0;
                        stopWakeRecognition();
                        scheduleWakeRetry();
                    }
                }
            });
            android.content.Intent intent = new android.content.Intent(
                    android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            wakeTestTimeout = () -> {
                if (wakeRecognizer == active) {
                    stopWakeRecognition();
                    scheduleWakeRetry();
                }
            };
            handler.postDelayed(wakeTestTimeout, 12000);
            android.util.Log.i("VisionHUD", "Starting local wake recognition (parked)");
            active.startListening(intent);
        } catch (RuntimeException e) {
            stopWakeRecognition();
            wakeOptIn = false;
            android.util.Log.e("VisionHUD", "Wake recognition failed", e);
        }
    }

    private boolean wakeWordMatches(Bundle bundle, boolean partial) {
        java.util.ArrayList<String> values = bundle == null ? null :
                bundle.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
        if (values == null) return false;
        int count = Math.min(values.size(), partial ? 1 : 3);
        for (int i = 0; i < count; i++) {
            if (values.get(i) == null) continue;
            String normalized = values.get(i).toLowerCase(java.util.Locale.GERMAN)
                    .replaceAll("[^\\p{L}\\p{N}]+", "");
            if (normalized.equals("heybmw") || normalized.equals("heibeemwe")
                    || normalized.equals("heybeemwe") || normalized.equals("heybemwe"))
                return true;
        }
        return false;
    }

    private String wakeSavedDestination(Bundle bundle) {
        java.util.ArrayList<String> values = bundle == null ? null :
                bundle.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
        // Only use the top hypothesis for direct saved-address actions.
        return values == null || values.isEmpty() ? null : VoiceChoice.savedWakeDestination(values.get(0));
    }

    private void acceptWake(android.speech.SpeechRecognizer active, String saved) {
        if (wakeRecognizer != active || !canTestWake()) return;
        wakeTransientErrors = 0;
        stopWakeRecognition();
        android.util.Log.i("VisionHUD", "Wake result matched=true");
        wakeHandoff = () -> {
            wakeHandoff = null;
            if (canTestWake()) showWakeAssistantTest(saved);
        };
        handler.postDelayed(wakeHandoff, 300);
    }

    private void showWakeAssistantTest(String saved) {
        if (!canTestWake() || wakePanelVisible()) return;
        wakeAssistantFace.resetExitAnimation();
        // Only a successful wake word opens the panel. During stationary
        // initial route calculation, use the map area rather than another column.
        placeWakePanel(mode != SPEED && (route == null || routePending || !mapSceneReady));
        wakeAssistantPanel.setVisibility(View.VISIBLE);
        wakeAssistantStatus.setText("");
        playAssistantSound(() -> startWakeDialogue(saved));
    }

    private void releaseWakePlayer() {
        android.media.MediaPlayer old = wakePlayer;
        wakePlayer = null;
        if (old != null) {
            old.setOnCompletionListener(null);
            old.setOnErrorListener(null);
            old.release();
        }
    }

    private void finishDestinationAssistant(boolean playSound) {
        Runnable hide = destinationAssistantHide;
        if (hide == null) return;
        destinationAssistantHide = null;
        pendingMicrophoneRequest = null;
        searchGeneration++;
        assistant.cancel();
        releaseWakePlayer();
        hide.run();
        if (playSound && resumed && !isFinishing()) playAssistantSoundResource(() -> {});
    }

    private void playAssistantSound(Runnable next) {
        if (!canTestWake()) return;
        playAssistantSoundResource(next);
    }

    // Same audio resource for both entry points; each caller controls its own lifecycle.
    private void playAssistantSoundResource(Runnable next) {
        releaseWakePlayer();
        int sound = getResources().getIdentifier("assistant_wake", "raw", getPackageName());
        if (sound == 0) {
            android.util.Log.w("VisionHUD", "Missing assistant_wake raw resource");
            next.run();
            return;
        }
        try {
            wakePlayer = android.media.MediaPlayer.create(this, sound);
            if (wakePlayer == null) {
                next.run();
                return;
            }
            wakePlayer.setOnCompletionListener(player -> {
                if (wakePlayer != player) return;
                releaseWakePlayer();
                next.run();
            });
            wakePlayer.setOnErrorListener((player, what, extra) -> {
                if (wakePlayer == player) {
                    releaseWakePlayer();
                    next.run();
                }
                return true;
            });
            wakePlayer.start();
        } catch (RuntimeException e) {
            releaseWakePlayer();
            android.util.Log.e("VisionHUD", "Wake sound failed", e);
            next.run();
        }
    }

    private void startWakeDialogue(String saved) {
        if (!canTestWake() || !wakePanelVisible()) {
            stopWakeTest();
            return;
        }
        assistant.listen(wakeAssistantFace, wakeAssistantStatus, query -> {
            if (!wakePanelVisible() || !canTestWake()) {
                stopWakeTest();
                return;
            }
            searchParkedDestinations(query);
        }, true, () -> {
            if (!canTestWake()) {
                hideWakePanel();
                return;
            }
            finishWakeDialogue();
        }, this::handleParkedAssistantSetting,
                saved == null ? null : VoiceChoice.savedDestinationAlias(saved));
    }

    private void finishWakeDialogue() {
        if (wakeClosing) return;
        wakeClosing = true;
        wakeCloseStarted = SystemClock.elapsedRealtime();
        final int closing = ++wakeCloseGeneration;
        final boolean[] completed = {false, false};
        Runnable rearm = () -> {
            if (closing != wakeCloseGeneration || !canTestWake() || !wakeOptIn) return;
            if (completed[0] && completed[1]) {
                wakeClosing = false;
                android.util.Log.i("VisionHUD", "Wake close completed; waiting for microphone release");
                scheduleWakeRetry(WAKE_DIALOGUE_REARM_MS);
            }
        };
        wakeAssistantStatus.setText("");
        // Run the existing visual exit and closing tone together. Neither may
        // reactivate recognition alone; the microphone stays off during audio.
        wakeAssistantFace.animateExit(() -> {
            if (closing != wakeCloseGeneration) return;
            hideWakePanel();
            completed[0] = true;
            rearm.run();
        });
        playAssistantSound(() -> {
            if (closing != wakeCloseGeneration) return;
            completed[1] = true;
            rearm.run();
        });
    }

    // Only explicit, allowlisted commands may change a setting. No model output
    // executes Android intents or changes navigation automatically.
    private String parkedResultsPage() {
        assistant.setSelectionContext(!parkedResults.isEmpty());
        StringBuilder text = new StringBuilder("Welches Ziel soll ich auswählen? ");
        for (int i = parkedResultPage; i < Math.min(parkedResultPage + 3, parkedResults.size()); i++) {
            Place place = parkedResults.get(i);
            text.append(i + 1).append(". ").append(place.getTitle()).append(", ")
                    .append(place.getAddress().addressText).append(". ");
        }
        if (parkedResultPage + 3 < parkedResults.size()) text.append("Sage weiter für weitere Ziele.");
        return text.toString();
    }

    private void searchParkedDestinations(String query) {
        if (!canTestWake() || !wakePanelVisible() || mode == SPEED || !initializeHere()) {
            assistant.continueAfterSearch("Die Zielsuche ist in diesem Modus nicht verfügbar.");
            return;
        }
        String saved = VoiceChoice.savedDestination(query);
        if (saved != null) {
            assistant.continueAfterSearch(navigateToSavedDestination(saved));
            return;
        }
        assistant.setSelectionContext(false);
        parkedResults.clear();
        parkedResultPage = 0;
        int request = ++parkedSearchGeneration;
        SearchOptions options = new SearchOptions();
        options.languageCode = LanguageCode.DE_DE;
        options.maxItems = 6;
        GeoCoordinates origin = new GeoCoordinates(latestFix.getLatitude(), latestFix.getLongitude());
        searchEngine.searchByText(new TextQuery(query, new TextQuery.Area(origin)), options, (error, places) -> {
            if (request != parkedSearchGeneration || !canTestWake() || !wakePanelVisible()
                    || !assistant.isBusy()) return;
            if (error == null && places != null) {
                for (Place place : places) if (place.getGeoCoordinates() != null) parkedResults.add(place);
            }
            assistant.continueAfterSearch(parkedResults.isEmpty()
                    ? "Keine Ziele gefunden. Bitte nenne ein anderes Ziel." : parkedResultsPage());
        });
    }

    private boolean selectParkedDestination(GeoCoordinates coordinates, String name) {
        if (!canTestWake() || mode == SPEED || !initializeHere()) return false;
        routeGeneration++;
        destination = coordinates;
        destinationName = name;
        route = null;
        routePending = false;
        routeAttempted = false;
        resetNavigationTracking();
        speedLimitProvider.clear();
        if (voiceGuidance != null) voiceGuidance.clearRoute();
        if (hereMap != null && mapSceneReady) {
            if (routeLine != null) hereMap.getMapScene().removeMapPolyline(routeLine);
            routeLine = null;
            if (destinationMarker != null) hereMap.getMapScene().removeMapMarker(destinationMarker);
            destinationMarker = null;
            showDestinationMarker(hereMap);
        }
        assistant.setSelectionContext(false);
        parkedResults.clear();
        parkedSearchGeneration++;
        updateRouteSummary();
        requestRouteIfReady();
        return true;
    }

    private String navigateToSavedDestination(String key) {
        String name = VoiceChoice.savedDestinationAlias(key);
        android.util.Log.i("VisionHUD", "Saved destination HUD: " + key + ", stored=" + hasSavedDestination(key));
        if (!hasSavedDestination(key)) return "Die Adresse für " + name + " ist noch nicht gespeichert. Bitte hinterlege sie in den Einstellungen.";
        if (!canTestWake() || !wakePanelVisible()) return "Die Zielwahl ist nur im bestätigten Stand verfügbar.";
        if (mode == SPEED) return "Bitte wähle zuerst einen HUD-Modus mit Karte.";
        if (!initializeHere()) return "Die HERE-Navigation ist nicht verfügbar.";
        try {
            if (!selectParkedDestination(savedCoordinates(key), name))
                return "Die Route kann im Moment nicht geändert werden.";
        } catch (RuntimeException | LinkageError failure) {
            android.util.Log.e("VisionHUD", "Saved destination navigation failed", failure);
            return "Die Navigation konnte nicht gestartet werden.";
        }
        String target = "home".equals(key) ? "nach Hause" : "zur Arbeit";
        android.util.Log.i("VisionHUD", "Saved destination selected: " + key + ", routing pending=" + routePending);
        if (routePending) return "Ich berechne die Route " + target + ".";
        return "Ziel " + name + " ausgewählt. Ich warte auf eine ausreichend genaue Position.";
    }

    private String handleParkedAssistantSetting(String transcript) {
        if (!canTestWake() || !wakePanelVisible()) return null;
        String command = transcript.toLowerCase(java.util.Locale.GERMAN)
                .replaceAll("[.!?]+$", "").trim();
        command = command.replaceAll("\\s+", " ");
        String intent = command.replaceAll("^(kannst du |könntest du |würdest du |bitte )+", "")
                .replaceAll("(^| )bitte( |$)", " ").trim();
        String saved = VoiceChoice.savedDestination(transcript);
        if (saved != null) return navigateToSavedDestination(saved);
        if (!parkedResults.isEmpty()) {
            int scrollDirection = VoiceChoice.scroll(intent);
            if (scrollDirection > 0) {
                if (parkedResultPage + 3 < parkedResults.size()) parkedResultPage += 3;
                return parkedResultsPage();
            }
            if (scrollDirection < 0) {
                parkedResultPage = Math.max(0, parkedResultPage - 3);
                return parkedResultsPage();
            }
            int index = VoiceChoice.index(transcript);
            if (index > 0) {
                if (index > parkedResults.size()) return "Diese Nummer gibt es nicht.";
                Place place = parkedResults.get(index - 1);
                String title = place.getTitle();
                return selectParkedDestination(place.getGeoCoordinates(), title)
                        ? "Ich berechne die Route zu " + title + "." : "Die Route kann gerade nicht geändert werden.";
            }
        }
        if (intent.matches("(?s).*(gps|satellit|standortsignal|standort).*")
                && intent.matches("(?s).*(warum|wann|wie|status|signal|verfügbar|empfang|funktioniert|bereit).*")) {
            if (latestFix == null) return freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS)
                    ? "Der ungefähre Standort ist verfügbar. GPS wird noch gesucht."
                    : "Der Standort wird noch ermittelt.";
            return routePending ? "Das GPS-Signal ist verfügbar. Die Route wird gerade berechnet."
                    : "Das GPS-Signal ist verfügbar.";
        }
        if (intent.matches("(?s).*(route|navigation|karte).*")
                && intent.matches("(?s).*(warum|wann|status|bereit|geladen|berechnet).*")) {
            if (mode == SPEED) return "In diesem Modus ist keine Karte aktiv.";
            if (routePending) return "Die Route wird gerade berechnet.";
            if (route != null) return "Die Route ist berechnet.";
            return "Es liegt noch keine berechnete Route vor.";
        }
        boolean zoomOut = intent.matches("(zoom|zoome|zumm|sum|zum|sume|zoomen)( (weiter|etwas|mehr))? (raus|heraus|out|aut|haut|aus)")
                || intent.matches("(karte|die karte) (verkleinern|herauszoomen)")
                || intent.matches("verkleinere (die )?karte|aus der karte herauszoomen|herauszoomen|rauszoomen|weiter raus|mehr karte anzeigen|größeren kartenausschnitt anzeigen");
        boolean zoomIn = intent.matches("(zoom|zoome|zumm|sum|zum|sume|zoomen)( (weiter|etwas|mehr))? (rein|hinein|in|inn)")
                || intent.matches("(karte|die karte) (vergrößern|hineinzoomen)")
                || intent.matches("vergrößere (die )?karte|in die karte hineinzoomen|hineinzoomen|reinzoomen|näher ran");
        if (intent.matches("(?s).*(wann (kommen wir|komme ich|sind wir) (an|da|am ziel)|ankunftszeit|wann erreichen wir.*ziel|wann sind wir dort).*"))
            return parkedRouteInfo(false, true, false);
        if (intent.matches("(?s).*(wie (viele|viel) (kilometer|km)|reststrecke|wie weit).*(noch|ziel|fahrt|ankunft).*")
                || intent.matches("(?s).*(noch wie (weit|viele kilometer)|reststrecke).*"))
            return parkedRouteInfo(true, false, false);
        if (intent.matches("(?s).*(wie lange.*(noch|fahrt|bis|dauert)|restfahrzeit|verbleibende fahrzeit).*"))
            return parkedRouteInfo(false, false, true);
        if (zoomOut || zoomIn) {
            if (mode == SPEED || hereMap == null || !mapSceneReady || latestFix == null)
                return "Die Karte ist gerade nicht verfügbar.";
            double previous = cameraDistanceMeters;
            cameraDistanceMeters = Math.max(200.0, Math.min(5000.0,
                    previous * (zoomOut ? 1.6 : 1.0 / 1.6)));
            if (previous == cameraDistanceMeters) return "Die Zoomgrenze ist erreicht.";
            followPosition();
            return zoomOut ? "Ich zeige einen größeren Kartenausschnitt." : "Ich zeige die Karte näher an." ;
        }
        boolean enable = command.equals("aktiviere sprachhinweise")
                || command.equals("schalte sprachhinweise ein");
        boolean disable = command.equals("deaktiviere sprachhinweise")
                || command.equals("schalte sprachhinweise aus");
        if (!enable && !disable) return null;
        prefs.edit().putBoolean(VOICE_GUIDANCE, enable).apply();
        voiceGuidance.setEnabled(enable);
        return enable ? "Die Navigationssprachhinweise sind jetzt eingeschaltet."
                : "Die Navigationssprachhinweise sind jetzt ausgeschaltet.";
    }

    private String parkedRouteInfo(boolean distance, boolean arrival, boolean duration) {
        if (!canTestWake() || route == null || destination == null || routePending || offRoute
                || latestFix == null || voiceGuidance == null)
            return "Momentan sind keine verlässlichen Routendaten verfügbar.";
        double fraction = voiceGuidance.remainingFraction(latestFix);
        if (!Double.isFinite(fraction))
            return "Die Reststrecke lässt sich mit dem aktuellen GPS-Signal nicht sicher schätzen.";
        double km = route.getLengthInMeters() * fraction / 1000.0;
        long minutes = Math.max(0L, Math.round(route.getDuration().getSeconds() * fraction / 60.0));
        if (distance) return String.format(java.util.Locale.GERMANY, "Es sind ungefähr %.1f Kilometer bis zum Ziel.", km);
        if (arrival) {
            String time = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY)
                    .format(new java.util.Date(System.currentTimeMillis() + minutes * 60000L));
            return "Die grob geschätzte Ankunftszeit ist " + time + " Uhr. Die tatsächliche Ankunft kann abweichen.";
        }
        return "Die geschätzte Restfahrzeit beträgt ungefähr " + minutes + " Minuten.";
    }

    private TextView detailManeuver, detailRemaining;

    private void updateDetailPreview() {
        if (detailManeuver == null || detailRemaining == null) return;
        boolean visible = stage == HUD && mode != SPEED && !cleanMap() && route != null && !isRouteOverview();
        detailManeuver.setVisibility(visible ? View.VISIBLE : View.GONE);
        detailRemaining.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        double fraction = approximateRoute || routePending || offRoute || voiceGuidance == null ? Double.NaN : voiceGuidance.remainingFraction(latestFix);
        detailManeuver.setText(Double.isFinite(fraction) ? voiceGuidance.nextManeuverPreview(latestFix) : "Manöver · GPS wird geprüft");
        if (!Double.isFinite(fraction)) { detailRemaining.setText("Reststrecke und Ankunft · GPS wird geprüft"); return; }
        long minutes = Math.max(0, Math.round(route.getDuration().getSeconds() * fraction / 60.0));
        String eta = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY).format(new java.util.Date(System.currentTimeMillis() + minutes * 60000L));
        detailRemaining.setText(String.format(java.util.Locale.GERMANY, "≈ %d min  ·  %.1f km  ·  %s", minutes, route.getLengthInMeters() * fraction / 1000.0, eta));
    }

    private void renderMapPreview() {
        FrameLayout container = findViewById(R.id.map_container);
        TextView message = findViewById(R.id.map_message);
        container.setVisibility(View.GONE);
        message.setVisibility(View.VISIBLE);
        mapPanel.setScaleX(mirrored ? -1f : 1f);
        message.setScaleX(1f);
        if (mode == SPEED) return;
        if (destination == null || !initializeHere()) {
            message.setText("Karte nicht verfügbar");
            return;
        }
        message.setText("Karte wird geladen …");
        container.setVisibility(View.VISIBLE);
        if (hereMap == null) {
            MapViewOptions options = new MapViewOptions();
            options.renderMode = MapRenderMode.TEXTURE;
            MapView map = new MapView(this, options);
            hereMap = map;
            container.addView(map, new FrameLayout.LayoutParams(-1, -1));
            detailManeuver = label("", 17, Color.WHITE, "sans-serif-medium");
            detailRemaining = label("", 15, Color.WHITE, "sans-serif-medium");
            for (TextView bar : new TextView[]{detailManeuver, detailRemaining}) {
                bar.setPadding(dp(12), dp(8), dp(12), dp(8));
                bar.setBackground(panel(0xee142539, 10, 0xff40556e));
                bar.setVisibility(View.GONE);
                FrameLayout.LayoutParams overlay = new FrameLayout.LayoutParams(-1, -2, bar == detailManeuver ? Gravity.TOP : Gravity.BOTTOM);
                overlay.setMargins(dp(6), dp(6), dp(6), dp(6));
                container.addView(bar, overlay);
            }
            map.onCreate(null);
            if (resumed) map.onResume();
            map.setOnTouchListener((v, event) -> true);
            map.getMapScene().loadScene(cleanMap() ? MapScheme.LITE_NIGHT : MapScheme.NORMAL_NIGHT, error -> {
                if (isDestroyed() || hereMap != map || stage != HUD) return;
                if (error != null) {
                    message.setText("Karte konnte nicht geladen werden: " + error.name());
                    return;
                }
                mapSceneReady = true;
                try {
                    java.util.Map<String, String> traffic = new java.util.HashMap<>();
                    traffic.put(MapFeatures.TRAFFIC_FLOW, MapFeatureModes.TRAFFIC_FLOW_WITH_FREE_FLOW);
                    if (!cleanMap()) traffic.put(MapFeatures.TRAFFIC_INCIDENTS, MapFeatureModes.DEFAULT);
                    map.getMapScene().enableFeatures(traffic);
                } catch (RuntimeException e) {
                    android.util.Log.w("VisionHUD", "Traffic layer unavailable", e);
                    Toast.makeText(this, "Live-Verkehr derzeit nicht verfügbar", Toast.LENGTH_SHORT).show();
                }
                prepareWakeAssistant();
                showDestinationMarker(map);
                container.setVisibility(View.VISIBLE);
                if (!routeAttempted || routePending || route != null) message.setVisibility(View.GONE);
                if (route != null) drawRoute(map, route, !offRoute && !routePending);
                else if (usableGpsFix(latestFix)) followPosition();
                else if (!renderNetworkPosition()) {
                    message.setGravity(Gravity.CENTER);
                    message.setVisibility(View.VISIBLE);
                    message.setText(positioningMessage());
                }
                requestRouteIfReady();
                updateHudChrome();
            });
        }
        if (mapSceneReady && (!routeAttempted || routePending || route != null)) {
            message.setVisibility(View.GONE);
        }
        requestRouteIfReady();
        if (offRoute || (routePending && route != null)) showRouteStatus();
        if (!usableGpsFix(latestFix)) renderNetworkPosition();
        updateEmbedded3d();
    }

    private void prepareGpsRouteUpgrade() {
        // Keep the displayed route until its GPS replacement is ready.
        if (routePending && pendingApproximateRoute) {
            routeGeneration++;
            routePending = false;
            pendingApproximateRoute = false;
        }
        if (approximateRoute || route == null) nextRouteRequestAt = 0;
    }

    private void retryRouteWhenReady() {
        if (foregroundStarted && resumed && stage == HUD) requestRouteIfReady();
    }

    private void scheduleRouteRetry() {
        handler.removeCallbacks(retryRoute);
        if (foregroundStarted && stage == HUD) handler.postDelayed(retryRoute, ROUTE_RETRY_MS);
    }

    private void resetNavigationTracking() {
        approximateRoute = false;
        pendingApproximateRoute = false;
        approximateRouteAccuracy = 0;
        handler.removeCallbacks(retryRoute);
        if (embedded3d != null) embedded3d.setPreviewStatus("HERE-Route wird geprüft …");
        embedded3dSource = null;
        embedded3dGeometry = null;
        routeVertices = java.util.Collections.emptyList();
        offRoute = false;
        offRouteSamples = 0;
        lastRouteCheckFix = -1;
        nextRouteRequestAt = 0;
        lastKnownLimit = null;
        stopPositionAnimation(true);
    }

    private void checkRouteDeviation(Location fix) {
        if (route == null || routeVertices.size() < 2) return;
        long timestamp = fix.getElapsedRealtimeNanos();
        if (timestamp <= lastRouteCheckFix) return;
        lastRouteCheckFix = timestamp;
        double lat = fix.getLatitude(), lon = fix.getLongitude();
        double lonScale = 111195.0 * Math.cos(Math.toRadians(lat));
        double nearest = Double.POSITIVE_INFINITY;
        for (int i = 1; i < routeVertices.size(); i++) {
            GeoCoordinates a = routeVertices.get(i - 1), b = routeVertices.get(i);
            nearest = Math.min(nearest, RouteSpeedLimitProvider.distanceToSegment(
                    (a.longitude - lon) * lonScale, (a.latitude - lat) * 111195.0,
                    (b.longitude - lon) * lonScale, (b.latitude - lat) * 111195.0));
        }
        // Confirm departure on three distinct good fixes, not a single GPS jump.
        double threshold = Math.max(40.0, 2.0 * fix.getAccuracy() + 10.0);
        if (nearest > threshold && fix.getSpeed() > 0.5f) {
            if (++offRouteSamples >= 3) offRoute = true;
        } else {
            offRouteSamples = 0;
            if (nearest < Math.max(20.0, fix.getAccuracy() + 5.0)) offRoute = false;
        }
    }

    private void showRouteStatus() {
        TextView message = findViewById(R.id.map_message);
        if (route != null && (offRoute || routePending)) {
            // Preserve the rendered geometry while a replacement route is requested.
            message.setText(routePending ? "Route wird neu berechnet …"
                    : "Route nicht aktuell · Neuberechnung ausstehend");
            message.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            message.setVisibility(View.VISIBLE);
        } else if (route != null) {
            message.setGravity(Gravity.CENTER);
            message.setVisibility(View.GONE);
        }
    }

    private void requestRouteIfReady() {
        if (mode == SPEED || stage != HUD || destination == null || routingEngine == null) return;
        boolean gps = usableGpsFix(latestFix);
        if (gps && routePending && pendingApproximateRoute) prepareGpsRouteUpgrade();
        Location originFix = gps ? latestFix : networkFix;
        if (!gps && (!freshWarmFix(originFix, NETWORK_FIX_TIMEOUT_MS)
                || originFix.getAccuracy() > MAX_NETWORK_PLANNING_ACCURACY)) {
            android.util.Log.i("VisionHUD", "Route waiting for usable positioning fix");
            return;
        }
        boolean upgrading = gps && approximateRoute;
        if (gps && !approximateRoute) checkRouteDeviation(latestFix);
        if (route != null && gps && !approximateRoute) showRouteStatus();
        if (routePending || (route != null && !offRoute && !upgrading)
                || SystemClock.elapsedRealtime() < nextRouteRequestAt) return;
        final boolean replacing = route != null;
        TextView message = findViewById(R.id.map_message);
        GeoCoordinates origin = new GeoCoordinates(originFix.getLatitude(), originFix.getLongitude());
        final boolean requestApproximate = !gps;
        final int requestAccuracy = gps ? 0 : Math.round(originFix.getAccuracy());
        pendingApproximateRoute = requestApproximate;
        routeAttempted = true;
        routePending = true;
        android.util.Log.i("VisionHUD", "Navigation route request started: "
                + (gps ? "GNSS" : "network preview"));
        nextRouteRequestAt = SystemClock.elapsedRealtime() + ROUTE_RETRY_MS;
        if (replacing) {
            if (voiceGuidance != null) voiceGuidance.suspend();
            if (!approximateRoute) showRouteStatus();
        }
        int generation = ++routeGeneration;
        RoutingOptions options = new RoutingOptions();
        options.textOptions.language = LanguageCode.DE_DE;
        try {
            routingEngine.calculateRoute(Arrays.asList(new Waypoint(origin), new Waypoint(destination)),
                options, (error, routes) -> handler.post(() -> {
                    if (isDestroyed() || isFinishing() || stage != HUD || generation != routeGeneration) return;
                    try {
                    routePending = false;
                    pendingApproximateRoute = false;
                    nextRouteRequestAt = SystemClock.elapsedRealtime() + ROUTE_RETRY_MS;
                    if (error != null || routes == null || routes.isEmpty()) {
                        android.util.Log.w("VisionHUD", "Navigation route failed: " + (error == null ? "empty" : error.name()));
                        if (replacing) {
                            if (!approximateRoute) showRouteStatus();
                        } else {
                            message.setGravity(Gravity.CENTER);
                            message.setVisibility(View.VISIBLE);
                            message.setText("Keine Route verfügbar · neuer Versuch folgt"
                                    + (error == null ? "" : "\n" + error.name()));
                        }
                        scheduleRouteRetry();
                        updateEmbedded3d();
                        return;
                    }
                    android.util.Log.i("VisionHUD", "Navigation route received");
                    approximateRoute = requestApproximate;
                    approximateRouteAccuracy = requestAccuracy;
                    route = routes.get(0);
                    for (Route candidate : routes) {
                        if (candidate.getDuration().compareTo(route.getDuration()) < 0) route = candidate;
                    }
                    routeVertices = route.getGeometry().vertices;
                    offRoute = false;
                    offRouteSamples = 0;
                    lastRouteCheckFix = -1;
                    if (!approximateRoute) {
                        speedLimitProvider.setRoute(route);
                        if (voiceGuidance != null) voiceGuidance.setRoute(route);
                    } else {
                        speedLimitProvider.clear();
                        if (voiceGuidance != null) voiceGuidance.clearRoute();
                    }
                    updateRouteSummary();
                    if (hereMap != null && mapSceneReady) drawRoute(hereMap, route, !replacing);
                    if (approximateRoute) renderNetworkPosition();
                    updateEmbedded3d();
                    if (approximateRoute) maybeAnnounceGpsSearch();
                    if (!approximateRoute && latestFix != null) {
                        long fixAge = (SystemClock.elapsedRealtimeNanos()
                                - latestFix.getElapsedRealtimeNanos()) / 1000000L;
                        if (fixAge >= 0 && fixAge < FIX_TIMEOUT_MS) updateSpeedLimit(latestFix);
                    }
                    } catch (RuntimeException | LinkageError failure) {
                        handleRouteFailure(generation, message, failure);
                    }
                }));
        } catch (RuntimeException | LinkageError failure) {
            handleRouteFailure(generation, message, failure);
        }
    }

    private void handleRouteFailure(int generation, TextView message, Throwable failure) {
        android.util.Log.e("VisionHUD", "Route calculation or result processing failed", failure);
        if (generation != routeGeneration || isDestroyed() || isFinishing()) return;
        routePending = false;
        pendingApproximateRoute = false;
        if (!approximateRoute) {
            route = null;
            routeVertices = java.util.Collections.emptyList();
        }
        if (voiceGuidance != null) voiceGuidance.clearRoute();
        speedLimitProvider.clear();
        nextRouteRequestAt = SystemClock.elapsedRealtime() + ROUTE_RETRY_MS;
        if (message != null) {
            message.setVisibility(View.VISIBLE);
            message.setText("Navigation fehlgeschlagen · neuer Versuch folgt");
        }
        scheduleRouteRetry();
        updateEmbedded3d();
    }

    private void showDestinationMarker(MapView map) {
        if (destination == null || destinationMarker != null) return;
        try {
            // Fixed destination pin: the lower tip anchors to the selected coordinates.
            int width = dp(34), height = dp(44);
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                    width, height, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
            canvas.scale(width / 34f, height / 44f);
            android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            android.graphics.Path pin = new android.graphics.Path();
            pin.moveTo(17f, 42f);
            pin.cubicTo(13f, 35f, 2f, 25f, 2f, 17f);
            pin.cubicTo(2f, -2f, 32f, -2f, 32f, 17f);
            pin.cubicTo(32f, 25f, 21f, 35f, 17f, 42f);
            pin.close();
            paint.setColor(0xffE53935);
            canvas.drawPath(pin, paint);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(1.6f);
            paint.setColor(android.graphics.Color.WHITE);
            canvas.drawPath(pin, paint);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            canvas.drawCircle(17f, 16f, 5f, paint);
            MapImage image = MapImageFactory.fromBitmap(bitmap);
            MapMarker marker = new MapMarker(destination, image,
                    new com.here.sdk.core.Anchor2D(0.5f, 42f / 44f));
            map.getMapScene().addMapMarker(marker);
            destinationMarker = marker;
        } catch (RuntimeException e) {
            android.util.Log.w("VisionHUD", "Destination marker unavailable", e);
        }
    }

    private void drawRoute(MapView map, Route result, boolean showOverview) {
        try {
            MapPolyline line = new MapPolyline(result.getGeometry(),
                    new MapPolyline.SolidRepresentation(
                            new MapMeasureDependentRenderSize(RenderSize.Unit.PIXELS, cleanMap() ? 11 : 9),
                            com.here.sdk.core.Color.valueOf(0.21f, 0.73f, 1f, 1f), LineCap.ROUND));
            map.getMapScene().addMapPolyline(line);
            if (routeLine != null) map.getMapScene().removeMapPolyline(routeLine);
            routeLine = line;
            if (approximateRoute) {
                renderNetworkPosition();
                return;
            }
            showRouteStatus();
            // Show the complete route for three seconds only when stationary.
            // Movement skips the preview rather than delaying location tracking.
            if (!selected3d() && showOverview && canChangeMode()) {
                startRouteOverview(map, result);
            }
            followPosition();
        } catch (Exception e) {
            TextView message = findViewById(R.id.map_message);
            message.setVisibility(View.VISIBLE);
            message.setText("Route berechnet, Darstellung fehlgeschlagen");
        }
    }

    private void stopPositionAnimation(boolean reset) {
        if (positionAnimation != null) {
            positionAnimation.cancel();
            positionAnimation = null;
        }
        if (reset) {
            hasDisplayedPosition = false;
            displayedFixTime = -1;
            displayedBearing = null;
            renderedNetworkFix = -1L;
        }
    }

    // Approximate map position is separate from the GPS-only navigation/speed state.
    private void clearPositionMessage() {
        TextView message = findViewById(R.id.map_message);
        String value = message.getText().toString();
        if (value.equals(POSITION_PENDING) || value.startsWith(NETWORK_POSITION)
                || value.startsWith("Netzwerk und GNSS") || value.startsWith("Keine Netzwerkposition")) {
            message.setVisibility(View.GONE);
            message.setGravity(Gravity.CENTER);
        }
    }

    private boolean renderNetworkPosition() {
        if (stage != HUD || mode == SPEED || !resumed || !mapSceneReady || hereMap == null
                || usableGpsFix(latestFix)) return false;
        if (!freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS)) return false;
        try {
            long timestamp = networkFix.getElapsedRealtimeNanos();
            if (renderedNetworkFix != timestamp) {
                stopPositionAnimation(false);
                // No navigation arrow: the centre is only an approximate position.
                if (positionIndicator != null) positionIndicator.setActive(false);
                double distance = Math.max(cameraDistanceMeters, networkFix.getAccuracy() * 4.0);
                hereMap.getCamera().lookAt(new GeoCoordinates(networkFix.getLatitude(), networkFix.getLongitude()),
                        new GeoOrientationUpdate(null, 0.0),
                        new MapMeasure(MapMeasure.Kind.DISTANCE_IN_METERS, distance));
                renderedNetworkFix = timestamp;
            }
            TextView message = findViewById(R.id.map_message);
            message.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            message.setText(NETWORK_POSITION + " (±" + Math.round(networkFix.getAccuracy()) + " m)"
                    + (approximateRoute ? " · Routenvorschau" : ""));
            message.setVisibility(selected3d() && route != null ? View.GONE : View.VISIBLE);
            return true;
        } catch (RuntimeException failure) {
            android.util.Log.w("VisionHUD", "Network position rendering failed", failure);
            return false;
        }
    }

    private void followPosition() {
        if (stage != HUD || !mapSceneReady || hereMap == null || latestFix == null || !resumed) return;
        long age = (SystemClock.elapsedRealtimeNanos() - latestFix.getElapsedRealtimeNanos()) / 1000000L;
        if (age < 0 || age >= FIX_TIMEOUT_MS || !latestFix.hasAccuracy()
                || !Float.isFinite(latestFix.getAccuracy()) || latestFix.getAccuracy() <= 0
                || latestFix.getAccuracy() > 35) {
            stopPositionAnimation(true);
            if (positionIndicator != null) positionIndicator.setActive(false);
            return;
        }
        Location fix = new Location(latestFix);
        double lat = fix.getLatitude(), lon = fix.getLongitude();
        if (!Double.isFinite(lat) || !Double.isFinite(lon)) return;
        Double bearing = displayedBearing;
        if (fix.hasBearing() && Float.isFinite(fix.getBearing()) && fix.getSpeed() > 1.0f)
            bearing = (double) fix.getBearing();
        final Double targetBearing = bearing;
        final long timestamp = fix.getElapsedRealtimeNanos();
        if (timestamp == displayedFixTime && hasDisplayedPosition) {
            if (positionAnimation == null || !positionAnimation.isRunning()) renderTrackedPosition(fix);
            return;
        }
        stopPositionAnimation(false);
        displayedFixTime = timestamp;
        double distance = hasDisplayedPosition
                ? VoiceGuidanceManager.distance(displayedLat, displayedLon, lat, lon)
                : Double.POSITIVE_INFINITY;
        if (!hasDisplayedPosition || distance > 100.0
                || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            displayedLat = lat;
            displayedLon = lon;
            displayedBearing = targetBearing;
            hasDisplayedPosition = true;
            renderTrackedPosition(fix);
            return;
        }
        final double fromLat = displayedLat, fromLon = displayedLon;
        final Double fromBearing = displayedBearing;
        positionAnimation = android.animation.ValueAnimator.ofFloat(0f, 1f);
        positionAnimation.setDuration(850L);
        positionAnimation.setInterpolator(new android.view.animation.LinearInterpolator());
        positionAnimation.addUpdateListener(animation -> {
            double t = (Float) animation.getAnimatedValue();
            displayedLat = fromLat + (lat - fromLat) * t;
            double lonDelta = (lon - fromLon + 540.0) % 360.0 - 180.0;
            displayedLon = (fromLon + lonDelta * t + 540.0) % 360.0 - 180.0;
            if (fromBearing == null || targetBearing == null) displayedBearing = targetBearing;
            else {
                double delta = (targetBearing - fromBearing + 540.0) % 360.0 - 180.0;
                displayedBearing = (fromBearing + delta * t + 360.0) % 360.0;
            }
            renderTrackedPosition(fix);
        });
        positionAnimation.start();
    }

    private void renderTrackedPosition(Location fix) {
        if (stage != HUD || !resumed || !mapSceneReady || hereMap == null
                || !hasDisplayedPosition) return;
        try {
            GeoCoordinates coordinates = new GeoCoordinates(displayedLat, displayedLon);
            com.here.sdk.core.Location position = new com.here.sdk.core.Location(coordinates);
            position.time = new java.util.Date(fix.getTime());
            position.bearingInDegrees = displayedBearing;
            if (positionIndicator == null) {
                positionIndicator = new LocationIndicator();
                positionIndicator.setLocationIndicatorStyle(LocationIndicator.IndicatorStyle.NAVIGATION);
                positionIndicator.updateLocation(position);
                positionIndicator.enable(hereMap);
            } else {
                positionIndicator.updateLocation(position);
            }
            positionIndicator.setActive(true);
            if (isRouteOverview() && fix.getSpeed() == 0f) return;
            if (overviewUntil != 0) endRouteOverview();
            hereMap.getCamera().lookAt(coordinates, new GeoOrientationUpdate(displayedBearing, 0.0),
                    new MapMeasure(MapMeasure.Kind.DISTANCE_IN_METERS, cameraDistanceMeters));
        } catch (RuntimeException e) {
            android.util.Log.w("VisionHUD", "Position rendering failed", e);
        }
    }

    private boolean isRouteOverview() {
        return stage == HUD && overviewUntil != 0;
    }

    private void startRouteOverview(MapView map, Route result) {
        handler.removeCallbacks(finishOverview);
        overviewUntil = SystemClock.elapsedRealtime() + 3000L;
        updateHudChrome();
        updateModeButton();
        // Wait until the expanded map has been laid out before fitting the route.
        mapPanel.post(() -> {
            if (!isRouteOverview() || hereMap != map || route != result) return;
            if (latestFix == null || latestFix.getSpeed() != 0f) {
                endRouteOverview();
                followPosition();
                return;
            }
            try {
                map.getCamera().lookAt(result.getBoundingBox(), new GeoOrientationUpdate(null, null));
            } catch (RuntimeException e) {
                endRouteOverview();
                followPosition();
            }
        });
        handler.postDelayed(finishOverview, 3000L);
    }

    private void endRouteOverview() {
        handler.removeCallbacks(finishOverview);
        overviewUntil = 0;
        if (stage == HUD) {
            updateHudChrome();
            updateModeButton();
        }
    }

    private void updateRouteSummary() {
        if (route == null) {
            routeSummary.setText("");
        } else {
            long minutes = Math.max(1L, (route.getDuration().getSeconds() + 59L) / 60L);
            String duration = minutes >= 60
                    ? (minutes / 60) + " h " + (minutes % 60) + " min" : minutes + " min";
            String summary = String.format(java.util.Locale.GERMANY,
                    approximateRoute ? "Vorschau ≈ %s · %.1f km" : cleanMap() ? "%s  ·  %.1f km" : "Gesamtroute: %s  ·  %.1f km",
                    duration, route.getLengthInMeters() / 1000.0);
            if (!cleanMap() && destinationName != null && !destinationName.isEmpty()) {
                summary = destinationName + "\n" + summary;
            }
            routeSummary.setTextSize(cleanMap() ? 16 : 18);
            routeSummary.setMaxLines(cleanMap() ? 1 : 2);
            routeSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            routeSummary.setText(summary);
        }
        updateHudChrome();
    }

    private void updateNavigationBar() {
        setNavigationBarHidden(resumed && stage == HUD);
    }

    private void setNavigationBarHidden(boolean hidden) {
        if (navigationBarHidden == hidden) return;
        androidx.core.view.WindowInsetsControllerCompat controller =
                ViewCompat.getWindowInsetsController(getWindow().getDecorView());
        if (controller == null) return;
        controller.setSystemBarsBehavior(
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (hidden) {
            controller.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars());
        }
        navigationBarHidden = hidden;
    }

    private boolean visualDriving;
    private int visualMotionSamples;
    private int visualStillSamples;
    private long visualLastSample = -1;
    private Boolean lastChromeStopped;

    private void updateVisualMotion() {
        if (latestFix == null || !latestFix.hasSpeed()) return;
        long sample = latestFix.getElapsedRealtimeNanos();
        if (sample == visualLastSample) return;
        visualLastSample = sample;
        float kmh = latestFix.getSpeed() * 3.6f;
        if (kmh >= 3f) {
            visualStillSamples = 0;
            if (++visualMotionSamples >= 2) visualDriving = true;
        } else {
            visualMotionSamples = 0;
            if (++visualStillSamples >= 2) visualDriving = false;
        }
    }

    private void updateHudChrome() {
        updateNavigationBar();
        updateDetailPreview();
        updateEmbedded3d();
        boolean inHud = stage == HUD;
        if (isRouteOverview()) {
            brandHeader.setVisibility(View.GONE);
            routeSummary.setVisibility(View.GONE);
            headerDivider.setVisibility(View.GONE);
            speedPanel.setVisibility(View.GONE);
            mapPanel.setVisibility(View.VISIBLE);
            hud.setPadding(0, 0, 0, 0);
            return;
        }
        if (inHud) {
            mapPanel.setVisibility(mode == SPEED ? View.GONE : View.VISIBLE);
            speedPanel.setVisibility(showsSpeed() && !selected3d() ? View.VISIBLE : View.GONE);
        }
        updateVisualMotion();
        boolean stopped = !visualDriving;
        if (inHud && lastChromeStopped != null && lastChromeStopped != stopped) {
            android.view.ViewParent parent = hud.getParent();
            if (parent instanceof android.view.ViewGroup) {
                android.transition.AutoTransition transition = new android.transition.AutoTransition();
                transition.setDuration(350);
                transition.excludeTarget(R.id.change_mode, true);
                android.transition.TransitionManager.beginDelayedTransition((android.view.ViewGroup) parent, transition);
            }
        }
        lastChromeStopped = inHud ? stopped : null;
        // 3D already has its own summary; an extra header changes the
        // renderer's aspect ratio when positioning switches source.
        boolean summaryVisible = inHud && !selected3d()
                && mode != SPEED && route != null && stopped && cleanMap();
        brandHeader.setVisibility(!inHud || stopped ? View.VISIBLE : View.GONE);
        routeSummary.setVisibility(summaryVisible ? View.VISIBLE : View.GONE);
        routeSummary.setScaleX(inHud && mirrored ? -1f : 1f);
        brandHeader.setScaleX(inHud && mirrored ? -1f : 1f);
        headerDivider.setVisibility(!inHud || stopped || summaryVisible ? View.VISIBLE : View.GONE);
        if (!inHud) return;
        int pad = dp(stopped ? 12 : 4);
        hud.setPadding(pad, pad, pad, pad);
        boolean combined = mode == MAP_SPEED;
        int max = combined ? (stopped ? 42 : 52) : (stopped ? 100 : 120);
        if (speedValue.getAutoSizeMaxTextSize() != Math.round(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, max, getResources().getDisplayMetrics()))) {
            speedValue.setAutoSizeTextTypeUniformWithConfiguration(
                    combined ? 20 : 42, max, 2, android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        if (mode == MAP_SPEED) {
            speedLimitLabel.setVisibility(cleanMap() ? View.GONE : View.VISIBLE);
            speedStatus.setVisibility(cleanMap() && latestFix != null ? View.GONE : View.VISIBLE);
        } else {
            speedLimitLabel.setVisibility(View.VISIBLE);
            speedStatus.setVisibility(View.VISIBLE);
        }
    }

    private void destroyMap() {
        stopPositionAnimation(true);
        routeLine = null;
        handler.removeCallbacks(finishOverview);
        overviewUntil = 0;
        if (positionIndicator != null) {
            positionIndicator.disable();
            positionIndicator = null;
        }
        mapSceneReady = false;
        if (embedded3d != null) {
            ((FrameLayout) mapPanel).removeView(embedded3d);
            embedded3d = null;
        }
        embedded3dSource = null;
        embedded3dGeometry = null;
        if (hereMap == null) return;
        if (destinationMarker != null) {
            hereMap.getMapScene().removeMapMarker(destinationMarker);
            destinationMarker = null;
        }
        if (resumed) hereMap.onPause();
        FrameLayout container = findViewById(R.id.map_container);
        hereMap.onDestroy();
        container.removeView(hereMap);
        if (detailManeuver != null) container.removeView(detailManeuver);
        if (detailRemaining != null) container.removeView(detailRemaining);
        detailManeuver = detailRemaining = null;
        hereMap = null;
    }

    private boolean showsSpeed() { return mode == SPEED || mode == MAP_SPEED; }

    private boolean splitSpeedPanel() {
        return mode == SPEED && standaloneSpeedLimit;
    }

    private void configureSpeedPanelLayout() {
        LinearLayout panel = (LinearLayout) speedPanel;
        boolean split = splitSpeedPanel();
        panel.setOrientation(split ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        // Keep the intended left/right order independent of the device language.
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        // The entire parent is mirrored in HUD mode, including the column order,
        // so the reflection restores the intended limit-left, speed-right layout.
        int desiredLimitIndex = split ? 0 : 1;
        if (panel.indexOfChild(speedLimitPanel) != desiredLimitIndex) {
            panel.removeView(speedLimitPanel);
            panel.addView(speedLimitPanel, desiredLimitIndex);
        }
        speedLimitPanel.setLayoutParams(split
                ? new LinearLayout.LayoutParams(0, -1, 2f)
                : new LinearLayout.LayoutParams(-1, -2));
        speedReadout.setLayoutParams(split
                ? new LinearLayout.LayoutParams(0, -1, 3f)
                : new LinearLayout.LayoutParams(-1, -2));
        speedLimitDivider.setVisibility(split ? View.GONE : View.VISIBLE);
        speedLimitLabel.setTextSize(split ? 13 : 10);
        if (split) {
            speedLimitValue.setAutoSizeTextTypeUniformWithConfiguration(
                    18, 72, 2, android.util.TypedValue.COMPLEX_UNIT_SP);
        } else {
            speedLimitValue.setAutoSizeTextTypeUniformWithConfiguration(
                    12, 22, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        resizeSpeedLimitSign();
        speedLimitPanel.post(this::resizeSpeedLimitSign);
    }

    private void resizeSpeedLimitSign() {
        int size = dp(52);
        if (splitSpeedPanel() && speedLimitPanel.getWidth() > 0
                && speedLimitPanel.getHeight() > 0) {
            size = Math.max(1, Math.min(
                    (int) (speedLimitPanel.getWidth() * 0.80f),
                    (int) (speedLimitPanel.getHeight() * 0.65f)));
        }
        android.view.ViewGroup.LayoutParams params = speedLimitValue.getLayoutParams();
        if (params.width != size || params.height != size) {
            params.width = size;
            params.height = size;
            speedLimitValue.setLayoutParams(params);
        }
    }

    private void renderHud() {
        welcome.setVisibility(View.GONE);
        hud.setVisibility(View.VISIBLE);
        hud.setScaleX(1f);
        speedPanel.setScaleX(mirrored ? -1f : 1f);
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        ((LinearLayout) hud).setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        wakeAssistantPanel.setLayoutParams(new LinearLayout.LayoutParams(
                landscape ? dp(130) : -1, landscape ? -1 : -2));
        boolean combined = mode == MAP_SPEED;
        mapPanel.setLayoutParams(new LinearLayout.LayoutParams(landscape ? 0 : -1,
                landscape ? -1 : 0, combined ? (landscape ? 4f : 2.5f) : 1f));
        speedPanel.setLayoutParams(new LinearLayout.LayoutParams(landscape ? 0 : -1,
                landscape ? -1 : 0, 1f));
        speedValue.setAutoSizeTextTypeUniformWithConfiguration(
                combined ? 20 : 42, combined ? 42 : 100, 2,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        speedValue.setMaxLines(1);
        configureSpeedPanelLayout();
        speedLimitPanel.setVisibility(combined || (mode == SPEED && standaloneSpeedLimit)
                ? View.VISIBLE : View.GONE);
        speedLimitLabel.setText(mode == SPEED ? "Tempolimit (keine Kartendaten)" : "Kartenlimit (Test)");
        renderSpeedLimit(null);
        mapPanel.setVisibility(mode == SPEED ? View.GONE : View.VISIBLE);
        speedPanel.setVisibility(showsSpeed() && !selected3d() ? View.VISIBLE : View.GONE);
        renderMapPreview();
        updateModeButton();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showUnavailable(POSITION_PENDING);
        startLocation();
    }

    private boolean hasFineLocation() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasLocationAccess() {
        return hasFineLocation() || ContextCompat.checkSelfPermission(this,
                Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestSpeedAccess() {
        if (hasLocationAccess()) {
            startLocation();
        } else if (!requestingPermission) {
            requestingPermission = true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_LOCATION);
        }
    }

    private void startLocation() {
        if (stage != HUD || !foregroundStarted) return;
        if (!hasLocationAccess()) {
            showUnavailable("Standortfreigabe fehlt");
            return;
        }
        if (locationManager == null) {
            showUnavailable("Standort nicht verfügbar");
            return;
        }
        warmLocation();
        if (listening && usableGpsFix(latestFix)) return;
        if (latestFix != null) showUnavailable(POSITION_PENDING);
        listening = true;
        if (hasFineLocation() && usableGpsFix(warmFix)) {
            // Seed map/routing, but cached fixes do not establish stationary interaction or speed.
            latestFix = new Location(warmFix);
            speedStatus.setText(gnssStatusLabel());
            clearPositionMessage();
            requestRouteIfReady();
            followPosition();
            long ageMs = (SystemClock.elapsedRealtimeNanos() - warmFix.getElapsedRealtimeNanos()) / 1000000L;
            handler.removeCallbacks(expireFix);
            handler.postDelayed(expireFix, Math.max(0L, FIX_TIMEOUT_MS - ageMs));
        } else if (freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS)) {
            speedStatus.setText(NETWORK_POSITION);
            renderNetworkPosition();
            requestRouteIfReady();
        } else {
            showUnavailable(positioningMessage());
            requestRouteIfReady();
        }
    }

    private void showUnavailable(String message) {
        handler.removeCallbacks(expireFix);
        if (voiceGuidance != null) voiceGuidance.suspend();
        lastZeroFix = -1;
        zeroSamples = 0;
        latestFix = null;
        if (foregroundStarted && hasLocationAccess() && !usableGpsFix(warmFix)
                && !freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS)) {
            networkSearchComplete = false;
            warmLocation();
        }
        updateModeButton();
        speedValue.setText("—");
        boolean networkAvailable = foregroundStarted && freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS);
        speedStatus.setText(networkAvailable ? NETWORK_POSITION : message);
        renderCachedSpeedLimit();
        setLimitPulse(false);
        stopPositionAnimation(true);
        offRouteSamples = 0;
        if (overviewUntil != 0) endRouteOverview();
        if (positionIndicator != null) positionIndicator.setActive(false);
        if (foregroundStarted && resumed && stage == HUD && mode != SPEED && mapSceneReady
                && !renderNetworkPosition()) {
            TextView status = findViewById(R.id.map_message);
            status.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            status.setText(message.equals(POSITION_PENDING) ? positioningMessage() : message);
            status.setVisibility(View.VISIBLE);
        }
        updateHudChrome();
    }

    private void updateSpeedLimit(Location location) {
        if (mode == SPEED && standaloneSpeedLimit) {
            // Explore supplies limits along calculated routes only. Do not infer a
            // road limit from the raw GPS fix or an unrelated route.
            renderCachedSpeedLimit();
            setLimitPulse(false);
            return;
        }
        if (mode != MAP_SPEED) return;
        Integer limit = offRoute || (routePending && route != null)
                ? null : speedLimitProvider.findLimit(location);
        if (limit == null) {
            renderCachedSpeedLimit();
            setLimitPulse(false);
            return;
        }
        lastKnownLimit = limit;
        speedLimitLabel.setText("Kartenlimit (Test)");
        speedLimitValue.setAlpha(1f);
        renderSpeedLimit(limit);
        // Only a freshly matched limit may trigger the prototype warning.
        setLimitPulse(limit > 0 && location.getSpeed() * 3.6f > limit);
    }

    private void renderCachedSpeedLimit() {
        if (mode == MAP_SPEED && lastKnownLimit != null) {
            renderSpeedLimit(lastKnownLimit);
            speedLimitLabel.setText("Letzter Wert · nicht aktuell");
            speedLimitValue.setAlpha(0.55f);
            speedLimitValue.setContentDescription("Letztes Kartenlimit, nicht aktuell: "
                    + lastKnownLimit + " Kilometer pro Stunde");
        } else {
            speedLimitValue.setAlpha(1f);
            renderSpeedLimit(null);
            speedLimitLabel.setText(mode == SPEED ? "Tempolimit (keine Kartendaten)" : "Kartenlimit (Test)");
        }
    }

    private void setLimitPulse(boolean enabled) {
        if (enabled && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            if (limitPulse != null) return;
            limitPulse = android.animation.ObjectAnimator.ofPropertyValuesHolder(speedLimitValue,
                    android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.08f),
                    android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.08f));
            limitPulse.setDuration(1000L);
            limitPulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            limitPulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            limitPulse.start();
        } else {
            if (limitPulse != null) {
                limitPulse.cancel();
                limitPulse = null;
            }
            speedLimitValue.setScaleX(1f);
            speedLimitValue.setScaleY(1f);
        }
    }

    private void renderSpeedLimit(Integer limit) {
        if (limit == null || (limit <= 0 && limit != RouteSpeedLimitProvider.UNLIMITED)) {
            speedLimitValue.setBackground(null);
            speedLimitValue.setTextColor(0xffB0BEC5);
            speedLimitValue.setText("—");
            speedLimitValue.setContentDescription("Kartenlimit unbekannt");
        } else if (limit == RouteSpeedLimitProvider.UNLIMITED) {
            speedLimitValue.setBackgroundResource(R.drawable.speed_limit_unlimited);
            speedLimitValue.setText("");
            speedLimitValue.setContentDescription("Kein allgemeines Tempolimit laut Kartendaten (Test)");
        } else {
            speedLimitValue.setBackgroundResource(R.drawable.speed_limit_sign);
            speedLimitValue.setTextColor(Color.BLACK);
            speedLimitValue.setText(String.valueOf(limit));
            speedLimitValue.setContentDescription("Kartenlimit " + limit + " Kilometer pro Stunde (Test)");
        }
    }

    private void stopLocation() {
        stopPositionAnimation(true);
        if (voiceGuidance != null) voiceGuidance.suspend();
        handler.removeCallbacks(expireFix);
        handler.removeCallbacks(retryRoute);
        handler.removeCallbacks(finishOverview);
        overviewUntil = 0;
        latestFix = null;
        setNavigationBarHidden(false);
        setLimitPulse(false);
        // GPS stays subscribed for the whole foreground session, including mode selection.
        listening = false;
        lastZeroFix = -1;
        zeroSamples = 0;
        updateModeButton();
    }

    private void requestMicrophone(Runnable action) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) action.run();
        else {
            pendingMicrophoneRequest = action;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions,
                                                      int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQUEST_WAKE_TEST) {
            wakePermissionPending = false;
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                android.util.Log.i("VisionHUD", "Wake microphone permission granted");
                prepareWakeAssistant();
            } else {
                wakeOptIn = false;
                Toast.makeText(this, "Mikrofon nicht freigegeben", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (code == REQUEST_MICROPHONE) {
            Runnable action = pendingMicrophoneRequest;
            pendingMicrophoneRequest = null;
            if (action != null && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                if (resumed && stage == SEARCH_DESTINATION) action.run();
                else if (stage == SEARCH_DESTINATION) pendingMicrophoneRequest = action;
            } else Toast.makeText(this, "Mikrofon nicht freigegeben", Toast.LENGTH_SHORT).show();
            return;
        }
        if (code != REQUEST_LOCATION) return;
        requestingPermission = false;
        restartSession = false;
        if (hasLocationAccess()) warmLocation();
        if (stage != HUD) return;
        if (hasLocationAccess()) {
            startLocation();
            prepareWakeAssistant();
        } else showUnavailable("Standortfreigabe fehlt");
    }

    private android.app.NotificationManager notificationManager() {
        return (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    }

    private void maybeAskDndPreference() {
        if (prefs.contains(DND_OPT_IN) || dndPromptShowing || isFinishing()) return;
        dndPromptShowing = true;
        LinearLayout content = newDialogContent("SYSTEM / KONFIGURATION", "Nicht stören",
                "Soll VisionHUD während der App-Nutzung den Nicht-stören-Modus aktivieren? Deine Android-Ausnahmen gelten weiter. Du kannst die Einstellung im Modusmenü ändern.");
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, -2);
        row.topMargin = dp(20);
        content.addView(actions, row);
        AlertDialog popup = createStyledDialog(content, true);
        popup.setOnDismissListener(d -> {
            dndPromptShowing = false;
            handler.post(this::prepareWakeAssistant);
        });
        addAction(actions, "Nein", false, () -> { popup.dismiss(); setDndPreference(false); });
        addAction(actions, "Ja", true, () -> { popup.dismiss(); setDndPreference(true); });
        showStyledDialog(popup);
    }

    private void setDndPreference(boolean enabled) {
        prefs.edit().putBoolean(DND_OPT_IN, enabled).apply();
        if (!enabled) {
            releaseDnd();
            return;
        }
        android.app.NotificationManager manager = notificationManager();
        if (manager == null) return;
        if (!manager.isNotificationPolicyAccessGranted()) {
            try {
                startActivity(new android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
            } catch (RuntimeException e) {
                Toast.makeText(this, "Bitte erlaube den Nicht-stören-Zugriff in den Android-Einstellungen.", Toast.LENGTH_LONG).show();
            }
        } else applyDnd();
    }

    private void applyDnd() {
        if (!resumed || dndApplied || !prefs.getBoolean(DND_OPT_IN, false)) return;
        android.app.NotificationManager manager = notificationManager();
        if (manager == null || !manager.isNotificationPolicyAccessGranted()) return;
        // Never replace a stricter or already active user mode.
        if (manager.getCurrentInterruptionFilter() != android.app.NotificationManager.INTERRUPTION_FILTER_ALL) return;
        try {
            manager.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY);
            dndApplied = true;
        } catch (RuntimeException e) {
            android.util.Log.w("VisionHUD", "DND activation failed", e);
        }
    }

    private void releaseDnd() {
        if (!dndApplied) return;
        android.app.NotificationManager manager = notificationManager();
        if (manager != null && manager.isNotificationPolicyAccessGranted()) {
            try {
                // Android 15+ releases only VisionHUD's own implicit rule.
                // On older versions avoid overriding a different user-selected filter.
                if (android.os.Build.VERSION.SDK_INT >= 35
                        || manager.getCurrentInterruptionFilter() == android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                    manager.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL);
            } catch (RuntimeException e) {
                android.util.Log.w("VisionHUD", "DND release failed", e);
                return;
            }
        }
        dndApplied = false;
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (stage == HUD_3D_DEMO) return;
        warmLocation();
        if (!hasLocationAccess() && !requestingPermission && !prefs.getBoolean("startup_location_asked", false)) {
            prefs.edit().putBoolean("startup_location_asked", true).apply();
            requestSpeedAccess();
        }
        applyDnd();
        maybeAskDndPreference();
        if (stage == SEARCH_DESTINATION && pendingMicrophoneRequest != null
                && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            Runnable action = pendingMicrophoneRequest;
            pendingMicrophoneRequest = null;
            action.run();
        }
        updateNavigationBar();
        if (hereMap != null) hereMap.onResume();
        if (stage == HUD) {
            startLocation();
            if (usableGpsFix(latestFix)) followPosition();
            else renderNetworkPosition();
        }
        prepareWakeAssistant();
    }

    @Override protected void onPause() {
        resumed = false;
        if (embedded3d != null) embedded3d.setPreviewStatus("3D-Vorschau pausiert");
        releaseDnd();
        finishDestinationAssistant(false);
        stopWakeTest();
        if (assistant != null) assistant.cancel();
        stopPositionAnimation(true);
        if (voiceGuidance != null) voiceGuidance.suspend();
        if (overviewUntil != 0) endRouteOverview();
        if (hereMap != null) hereMap.onPause();
        setLimitPulse(false);
        resumed = false;
        setNavigationBarHidden(false);
        super.onPause();
    }

    @Override protected void onStart() {
        super.onStart();
        foregroundStarted = true;
        if (resetBrightnessOnStart) {
            resetBrightnessOnStart = false;
            prefs.edit().putBoolean(BRIGHTNESS, true).apply();
            applyBrightness();
        }
        warmLocation();
        if (restartSession && !requestingPermission) {
            restartSession = false;
            beginSession();
        } else if (stage == HUD) {
            startLocation();
        }
    }

    @Override protected void onStop() {
        foregroundStarted = false;
        resetBrightnessOnStart = !isChangingConfigurations() && !requestingPermission && !wakePermissionPending;
        restartSession = stage == HUD && !isChangingConfigurations() && !requestingPermission && !wakePermissionPending;
        stopLocation();
        if (stage == HUD) showUnavailable(POSITION_PENDING);
        stopWarmLocation();
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("stage", stage);
        out.putInt("mode", mode);
        out.putBoolean("standaloneSpeedLimit", standaloneSpeedLimit);
        out.putBoolean("mirrored", mirrored);
        out.putBoolean("requestingPermission", requestingPermission);
        if (hasLocationAccess() && freshWarmFix(networkFix, NETWORK_FIX_TIMEOUT_MS))
            out.putParcelable("networkFix", new Location(networkFix));
        out.putBoolean("wakeOptIn", wakeOptIn);
        out.putBoolean("wakePermissionAsked", wakePermissionAsked);
        out.putBoolean("wakePermissionPending", wakePermissionPending);
        out.putString("destinationName", destinationName);
        if (destination != null) {
            out.putDouble("destinationLat", destination.latitude);
            out.putDouble("destinationLng", destination.longitude);
        }
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        releaseDnd();
        stopWakeTest();
        if (assistant != null) assistant.close();
        if (dialog != null) dialog.dismiss();
        searchGeneration++;
        routeGeneration++;
        foregroundStarted = false;
        stopWarmLocation();
        stopLocation();
        destroyMap();
        if (voiceGuidance != null) voiceGuidance.close();
        searchEngine = null;
        if (routingEngine != null) routingEngine.dispose();
        super.onDestroy();
    }
}
