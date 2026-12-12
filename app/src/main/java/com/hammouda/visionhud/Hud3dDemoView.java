package com.hammouda.visionhud;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/** Stationary, synthetic HUD design prototype. No live position or road registration. */
public final class Hud3dDemoView extends View {
    private static final int BLUE = 0xff28baff;
    private static final int LIGHT = 0xffd6f5ff;
    private static final float W = 960f, H = 420f;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path path = new Path();
    private final Path ribbon = new Path();
    private final Path outlineA = new Path(), outlineB = new Path();
    private final float[] xs = new float[129], zs = new float[129];
    private final float[] leftX = new float[129], leftY = new float[129];
    private final float[] rightX = new float[129], rightY = new float[129];
    private int count;
    private float roundBlend, labelProgress = 1f;
    private int previousScene;
    private static final float CX = 420f;
    private static final float RING_Z = 46f, RING_R = 14f;
    private final boolean full;
    private HudRoutePreview previewRoute;
    private boolean embeddedPreview;
    private boolean approximatePlanning;
    private String planningSource = "";
    private boolean routeDemoPlayback;
    void setRouteDemoPlayback(boolean enabled) {
        routeDemoPlayback = enabled;
        setContentDescription(enabled ? "DEMO · simulierte HERE-Routenvorschau" : "HERE-Routenvorschau im Stand");
        invalidate();
    }
    private String previewStatus = "Warte auf HERE-Route …", previewSpeed = "—";
    private Integer previewLimit;
    void setPreviewStatus(String status) {
        previewRoute = null; approximatePlanning = false; previewStatus = status; previewSpeed = "—"; previewLimit = null; invalidate();
    }
    void setPreviewReadouts(String speed, Integer limit) {
        previewSpeed = speed; previewLimit = limit; invalidate();
    }
    void setEmbeddedPreview(boolean value) {
        embeddedPreview = value;
        setContentDescription(value ? "HERE-Routenvorschau im Stand" : "Simulierte 3D-Navigation");
        invalidate();
    }
    private double previewAt;
    void setRoutePreview(HudRoutePreview route, double at) {
        approximatePlanning = false; previewRoute = route; previewAt = at; previewStatus = null; invalidate();
    }
    void setPlanningRoutePreview(HudRoutePreview route, String source) {
        if (approximatePlanning && previewRoute == route && source.equals(planningSource)) return;
        // A status-only change must not jump the displayed route back to its start.
        boolean sameRoute = previewRoute == route;
        approximatePlanning = true;
        planningSource = source;
        previewRoute = route;
        if (!sameRoute) previewAt = 0;
        previewStatus = null;
        previewSpeed = "—";
        previewLimit = null;
        invalidate();
    }
    private boolean mirrored;
    private int scene;
    private static final float ROAD_HALF_WIDTH = 5.6f;
    private static final float ROUTE_HALF_WIDTH = 1.38f;
    private float bend;
    private float entrance = 1f;
    private ValueAnimator intro;
    private ValueAnimator transition;
    private final Typeface font = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final LinearGradient road = new LinearGradient(0, 60, 0, 320,
            new int[]{0xff000000, 0xff05121f, 0xff10263b}, new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
    private final LinearGradient edge = new LinearGradient(0, 30, 0, 330,
            new int[]{0xff102338, 0xff5386a6, 0xff9ec7e2}, new float[]{0f, .48f, 1f}, Shader.TileMode.CLAMP);
    private final LinearGradient route = new LinearGradient(0, 40, 0, 330,
            new int[]{0xff1a68b7, BLUE, 0xff8fe9ff}, new float[]{0f, .50f, 1f}, Shader.TileMode.CLAMP);

    public Hud3dDemoView(Context context, boolean mirrored, boolean full) {
        super(context);
        this.mirrored = mirrored;
        this.full = full;
        setContentDescription("Simulierte 3D-Navigation mit weißem Positionspfeil");
        setBackgroundColor(Color.BLACK);
    }

    public boolean isMirrored() { return mirrored; }
    public void setMirrored(boolean value) { mirrored = value; invalidate(); }

    public void setScene(int value) {
        if (value < 0 || value > 4 || value == scene) return;
        if (transition != null) transition.cancel();
        final float start = bend, roundStart = roundBlend;
        final float target = value == 1 ? -1f : (value == 2 || value == 4) ? 1f : 0f;
        final float roundTarget = value == 3 ? 1f : 0f;
        previousScene = labelProgress < .5f ? previousScene : scene;
        scene = value;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            bend = target; roundBlend = roundTarget; labelProgress = 1f;
            invalidate(); return;
        }
        labelProgress = 0f;
        transition = ValueAnimator.ofFloat(0f, 1f);
        transition.setDuration(roundStart != roundTarget ? 1050 : 650);
        transition.setInterpolator(new AccelerateDecelerateInterpolator());
        transition.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            bend = start + (target - start) * t;
            roundBlend = roundStart + (roundTarget - roundStart) * t;
            labelProgress = t;
            invalidate();
        });
        transition.start();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (full && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            entrance = 0f;
            intro = ValueAnimator.ofFloat(0f, 1f);
            intro.setDuration(760);
            intro.setInterpolator(new AccelerateDecelerateInterpolator());
            intro.addUpdateListener(a -> { entrance = (float) a.getAnimatedValue(); invalidate(); });
            intro.start();
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (intro != null) intro.cancel();
        entrance = 1f;
        if (transition != null) transition.cancel();
        super.onDetachedFromWindow();
    }

    private void fill(int color) {
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(color);
    }

    private void stroke(int color, float width, Shader shader) {
        p.setStyle(Paint.Style.STROKE); p.setColor(color); p.setShader(shader);
        p.setStrokeWidth(width); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
    }

    private void text(Canvas c, String text, float x, float y, float size, int color, Paint.Align align) {
        fill(color); p.setTypeface(font); p.setTextAlign(align); p.setTextSize(size);
        c.drawText(text, x, y, p);
    }

    // Camera-space projection of synthetic ground-plane coordinates. Width and
    // vertical position shrink together with depth, not independently in screen space.
    private float projectX(float x, float z) { return CX + x * 25f * 24f / (24f + z); }
    private float projectY(float z) { return 25f + 310f * 24f / (24f + z); }
    private float clamp(float x) { return Math.max(0f, Math.min(1f, x)); }
    private float smooth(float x) { x = clamp(x); return x * x * (3f - 2f * x); }

    private void startPoints() { count = 0; }
    private void point(float x, float z) {
        if (count < xs.length) { xs[count] = x; zs[count] = z; count++; }
    }
    private void linePoints(float x0, float z0, float x1, float z1, int n) {
        for (int i = 0; i <= n; i++) {
            if (i == 0 && count > 0) continue;
            float t = (float) i / n;
            point(x0 + (x1 - x0) * t, z0 + (z1 - z0) * t);
        }
    }
    private void arcPoints(float from, float to, int n) {
        for (int i = 0; i <= n; i++) {
            if (i == 0 && count > 0) continue;
            double a = from + (to - from) * i / n;
            point(RING_R * (float) Math.sin(a), RING_Z - RING_R * (float) Math.cos(a));
        }
    }
    private void normalPoints() {
        startPoints();
        for (int i = 0; i <= 72; i++) {
            float z = 148f * i / 72f;
            float turn = smooth((z - 18f) / 86f);
            point(bend * 32f * turn, z);
        }
    }
    private void buildRibbon(float halfWidth) {
        ribbon.reset(); outlineA.reset(); outlineB.reset();
        if (count < 2) return;
        for (int i = 0; i < count; i++) {
            int before = Math.max(0, i - 1), after = Math.min(count - 1, i + 1);
            float dx = xs[after] - xs[before], dz = zs[after] - zs[before];
            float length = Math.max(.001f, (float) Math.hypot(dx, dz));
            float nx = dz / length * halfWidth, nz = -dx / length * halfWidth;
            leftX[i] = projectX(xs[i] - nx, Math.max(0f, zs[i] - nz));
            leftY[i] = projectY(Math.max(0f, zs[i] - nz));
            rightX[i] = projectX(xs[i] + nx, Math.max(0f, zs[i] + nz));
            rightY[i] = projectY(Math.max(0f, zs[i] + nz));
            if (i == 0) {
                ribbon.moveTo(leftX[i], leftY[i]);
                outlineA.moveTo(leftX[i], leftY[i]);
                outlineB.moveTo(rightX[i], rightY[i]);
            } else {
                ribbon.lineTo(leftX[i], leftY[i]);
                outlineA.lineTo(leftX[i], leftY[i]);
                outlineB.lineTo(rightX[i], rightY[i]);
            }
        }
        for (int i = count - 1; i >= 0; i--) ribbon.lineTo(rightX[i], rightY[i]);
        ribbon.close();
    }
    private void drawRoad(Canvas c) {
        drawRoad(c, ROAD_HALF_WIDTH);
    }
    private void drawRoad(Canvas c, float halfWidth) {
        buildRibbon(halfWidth);
        fill(Color.WHITE); p.setShader(road); c.drawPath(ribbon, p);
        stroke(0xff071b2b, 6f, null); c.drawPath(outlineA, p); c.drawPath(outlineB, p);
        stroke(LIGHT, 2.8f, edge); c.drawPath(outlineA, p); c.drawPath(outlineB, p);
    }
    private void drawRoute(Canvas c) {
        buildRibbon(ROUTE_HALF_WIDTH);
        stroke(0xff092e4c, 11f, null); c.drawPath(ribbon, p);
        stroke(0xff116da7, 4f, null); c.drawPath(ribbon, p);
        fill(Color.WHITE); p.setShader(route); c.drawPath(ribbon, p);
        stroke(LIGHT, 1.4f, route); c.drawPath(outlineA, p); c.drawPath(outlineB, p);
        p.setShader(null);
    }
    private void drawNormal(Canvas c) {
        normalPoints(); drawRoad(c); drawRoute(c);
    }
    // Synthetic motorway design scene only. Never used as live lane guidance.
    private void highwayPoints(float offset) {
        startPoints();
        for (int i = 0; i <= 72; i++) {
            float z = 148f * i / 72f;
            point(offset + 22f * smooth((z - 40f) / 100f), z);
        }
    }

    private void drawHighway(Canvas c) {
        // Three schematic lanes, with the right-hand lane highlighted.
        highwayPoints(-4.4f);
        drawRoad(c, 6.6f);
        for (float offset : new float[]{-6.6f, -2.2f}) {
            highwayPoints(offset);
            stroke(0xff7093aa, 2.2f, null);
            for (int i = 1; i < count; i += 4) {
                int j = Math.min(count - 1, i + 2);
                c.drawLine(projectX(xs[i], zs[i]), projectY(zs[i]),
                        projectX(xs[j], zs[j]), projectY(zs[j]), p);
            }
        }
        highwayPoints(0f); drawRoute(c);
        for (int lane = 0; lane < 3; lane++) {
            float x = projectX(-8.8f + lane * 4.4f, 16f);
            float y = projectY(16f);
            drawLaneArrow(c, x, y, lane == 2);
        }
        drawGuidePanel(c, 262, 42, 155, "Geradeaus", "↑", false);
        drawGuidePanel(c, 426, 42, 161, "Ausfahrt 12", "↗", true);
    }

    private void drawLaneArrow(Canvas c, float x, float y, boolean selected) {
        c.save(); c.translate(x, y);
        int color = selected ? 0xffd6f5ff : 0xff728293;
        stroke(color, selected ? 5.5f : 4f, null);
        path.reset();
        path.moveTo(0, 15); path.lineTo(0, -2);
        if (selected) { path.lineTo(11, -15); path.moveTo(-2, -15); path.lineTo(11, -15); path.lineTo(11, -2); }
        else { path.lineTo(0, -15); path.moveTo(-8, -6); path.lineTo(0, -15); path.lineTo(8, -6); }
        c.drawPath(path, p); c.restore();
    }

    private void drawGuidePanel(Canvas c, float x, float y, float width, String name,
                                String arrow, boolean selected) {
        int color = selected ? 0xff8fe9ff : 0xff7897b5;
        if (selected) {
            stroke(0xff153d59, 9f, null);
            c.drawRoundRect(x, y, x + width, y + 67, 7, 7, p);
        }
        fill(0xff102b50); c.drawRoundRect(x, y, x + width, y + 67, 7, 7, p);
        stroke(color, 2.5f, null); c.drawRoundRect(x, y, x + width, y + 67, 7, 7, p);
        text(c, name, x + width / 2, y + 25, 19, Color.WHITE, Paint.Align.CENTER);
        text(c, arrow, x + width / 2, y + 54, 29, color, Paint.Align.CENTER);
    }

    private void drawRoundabout(Canvas c) {
        // Neutral exits first; the roundabout and chosen route are a single ground-plane scene.
        startPoints(); linePoints(-29f, RING_Z, -RING_R, RING_Z, 12); drawRoad(c);
        startPoints(); linePoints(RING_R, RING_Z, 32f, RING_Z, 12); drawRoad(c);
        startPoints(); linePoints(0f, RING_Z + RING_R, 0f, 148f, 24); drawRoad(c);
        startPoints(); linePoints(0f, 0f, 0f, RING_Z - RING_R, 20); drawRoad(c);
        startPoints(); arcPoints(0f, (float) (Math.PI * 2), 80); drawRoad(c);

        // Entry, right-hand arc and second exit form one connected ribbon.
        startPoints(); linePoints(0f, 0f, 0f, RING_Z - RING_R, 20);
        arcPoints(0f, (float) Math.PI, 40);
        linePoints(0f, RING_Z + RING_R, 0f, 148f, 28);
        drawRoute(c);
    }

    private void drawPositionArrow(Canvas c) {
        // White position arrow on a blue halo. Same mirror transform for every element.
        path.reset();
        path.moveTo(420, 257); path.lineTo(389, 306);
        path.lineTo(420, 294); path.lineTo(451, 306); path.close();
        stroke(0xff06253e, 22f, null); c.drawPath(path, p);
        stroke(0xff0b5489, 12f, null); c.drawPath(path, p);
        stroke(0xff24b9ff, 5f, null); c.drawPath(path, p);
        fill(Color.WHITE); c.drawPath(path, p);
    }

    private void drawPlanningArrow(Canvas c) {
        path.reset();
        path.moveTo(420, 257); path.lineTo(389, 306);
        path.lineTo(420, 294); path.lineTo(451, 306); path.close();
        stroke(0xff06253e, 22f, null); c.drawPath(path, p);
        stroke(0xff24b9ff, 5f, null); c.drawPath(path, p);
        fill(0xff10263b); c.drawPath(path, p);
        stroke(Color.WHITE, 3f, null); c.drawPath(path, p);
        text(c, "Vorschau", 420, 329, 15, LIGHT, Paint.Align.CENTER);
    }

    // One V3 instrument renderer for both synthetic and HERE data.
    // The preview supplies values only; typography, positions and paint stay identical.
    private void drawV3Maneuver(Canvas c, int shown, String distance, String instruction,
                                int color, boolean genericRoundabout) {
        c.save(); c.translate(643, 165); c.scale(1.19f, 1.19f);
        stroke(color, 7.5f, null);
        path.reset();
        if (shown == 3) {
            if (genericRoundabout) {
                // A generic ring denotes a HERE roundabout maneuver without
                // implying an exit direction that the data does not establish.
                c.drawArc(-22, -20, 22, 24, 90, -285, false, p);
                path.moveTo(-13, -20); path.lineTo(-22, -29); path.lineTo(-30, -18);
            } else {
                c.drawArc(-22, -20, 22, 24, 90, -180, false, p);
                path.moveTo(0, 31); path.lineTo(0, 24);
                path.moveTo(0, -20); path.lineTo(0, -38);
                path.moveTo(-12, -26); path.lineTo(0, -38); path.lineTo(12, -26);
            }
        } else if (shown == 0) {
            path.moveTo(0, 26); path.lineTo(0, -26);
            path.moveTo(-15, -11); path.lineTo(0, -26); path.lineTo(15, -11);
        } else if (shown == 1 || shown == 2) {
            float sign = shown == 1 ? -1 : 1;
            path.moveTo(0, 26); path.lineTo(0, 0);
            path.quadTo(0, -10, sign * 12, -10); path.lineTo(sign * 28, -10);
            path.moveTo(sign * 14, -24); path.lineTo(sign * 28, -10); path.lineTo(sign * 14, 4);
        }
        c.drawPath(path, p); c.restore();
        float distanceSize = 55f;
        p.setTypeface(font); p.setTextSize(distanceSize);
        if (p.measureText(distance) > 250f) distanceSize *= 250f / p.measureText(distance);
        text(c, distance, 700, 166, distanceSize, color, Paint.Align.LEFT);
        // Keep the V3 first baseline; wrap long real instructions within the panel.
        String line = ""; int row = 0;
        p.setTypeface(font); p.setTextSize(29);
        for (String word : instruction.split("\\s+")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (p.measureText(candidate) > 250 && !line.isEmpty()) {
                drawManeuverLine(c, line, row, color);
                row++; line = word;
                if (row == 3) break;
            } else line = candidate;
        }
        if (row < 3 && !line.isEmpty()) drawManeuverLine(c, line, row, color);
    }

    private void drawManeuverLine(Canvas c, String line, int row, int color) {
        p.setTypeface(font); p.setTextSize(29);
        if (p.measureText(line) > 250f) {
            int n = p.breakText(line, true, 221f, null);
            line = line.substring(0, n) + "…";
        }
        text(c, line, 700, 207 + row * 34, 29, color, Paint.Align.LEFT);
    }

    private void drawV3Speed(Canvas c, String speed, Integer limit) {
        if (limit != null && limit > 0) {
            fill(0xffef4545); c.drawCircle(145, 202, 31, p);
            fill(Color.WHITE); c.drawCircle(145, 202, 23, p);
            text(c, String.valueOf(limit), 145, 212, 27, Color.BLACK, Paint.Align.CENTER);
        } else if (limit != null && limit == RouteSpeedLimitProvider.UNLIMITED) {
            fill(Color.WHITE); c.drawCircle(145, 202, 28, p);
            stroke(Color.BLACK, 4f, null); c.drawLine(130, 215, 160, 189, p);
        } else text(c, "—", 145, 212, 27, Color.WHITE, Paint.Align.CENTER);
        text(c, speed, 145, 327, 99, Color.WHITE, Paint.Align.CENTER);
        text(c, "km/h", 145, 360, 24, LIGHT, Paint.Align.CENTER);
    }

    private void drawV3Summary(Canvas c, String remaining, String duration, String eta) {
        text(c, remaining, 345, 389, 25, Color.WHITE, Paint.Align.CENTER);
        text(c, duration, 480, 389, 25, Color.WHITE, Paint.Align.CENTER);
        text(c, eta, 615, 389, 25, Color.WHITE, Paint.Align.CENTER);
        fill(0xff56bfff); c.drawCircle(414, 381, 2.8f, p); c.drawCircle(549, 381, 2.8f, p);
    }

    private void drawHerePreview(Canvas c) {
        // Use the identical V3 ground-plane projection, surface and route ribbon.
        // HERE route vertices replace synthetic points; no fabricated side roads.
        count = previewRoute.sample(previewAt, xs, zs);
        // Do not project points behind the virtual camera.
        for (int i = 1; i < count; i++) if (zs[i] < 0f) { count = i; break; }
        c.save(); c.clipRect(0, 0, W, H);
        if (count >= 2) { drawRoad(c); drawRoute(c); }
        c.restore();
        if (approximatePlanning) {
            // White outlined preview marker: route reference, not a measured
            // vehicle heading or a confirmed live position.
            drawPlanningArrow(c);
            if (full) drawV3Speed(c, "—", null);
            long minutes = Math.round(previewRoute.durationSeconds / 60.0);
            drawV3Summary(c, HudRoutePreview.distanceText(previewRoute.length), "≈ " + minutes + " min", "—");
            text(c, "3D · ROUTENVORSCHAU", 480, 35, 17, LIGHT, Paint.Align.CENTER);
            return;
        }
        drawPositionArrow(c);
        HudRoutePreview.Instruction next = previewRoute.next(previewAt);
        if (next != null) {
            int shown = next.action.contains("ROUNDABOUT") ? 3
                    : next.action.contains("LEFT") ? 1
                    : next.action.contains("RIGHT") ? 2
                    : next.action.contains("STRAIGHT") || next.action.contains("CONTINUE") ? 0 : -1;
            // An exit panel is an instruction from HERE, not a reconstruction of a physical sign.
            // No lane count, lane assignment or exit number is invented for real routes.
            if (routeDemoPlayback && next.action.contains("EXIT")
                    && !next.action.contains("ROUNDABOUT") && next.at - previewAt <= 1200) {
                drawGuidePanel(c, 330, 48, 190, "HERE · Ausfahrt", shown == 1 ? "↖" : shown == 2 ? "↗" : "↑", true);
            }
            drawV3Maneuver(c, shown,
                    HudRoutePreview.distanceText(Math.max(0, next.at - previewAt)),
                    next.text, Color.WHITE, true);
        } else {
            drawV3Maneuver(c, -1, "", "Keine weiteren Manöver", Color.WHITE, true);
        }
        if (full) drawV3Speed(c, previewSpeed, previewLimit);
        double remaining = Math.max(0, previewRoute.length - previewAt);
        long minutes = Math.round(previewRoute.durationSeconds * remaining
                / Math.max(1, previewRoute.length) / 60.0);
        String eta = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY)
                .format(new java.util.Date(System.currentTimeMillis() + minutes * 60000L));
        drawV3Summary(c, HudRoutePreview.distanceText(remaining), "≈ " + minutes + " min", eta);
        text(c, routeDemoPlayback ? "DEMO · SIMULATION" : "3D · VORSCHAU IM STAND", 480, 35, 17, LIGHT, Paint.Align.CENTER);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        c.drawColor(Color.BLACK);
        float scale = Math.min(getWidth() / W, getHeight() / H);
        if (scale <= 0f) return;
        c.save();
        c.translate((getWidth() - W * scale) / 2f, (getHeight() - H * scale) / 2f);
        c.scale(scale, scale);
        if (mirrored) { c.translate(W, 0); c.scale(-1, 1); }

        // Separate scene opacity from the black background; never illuminate the whole glass.
        int layer = c.saveLayerAlpha(0, 0, W, H, Math.round(entrance * 255f));
        if (embeddedPreview && previewRoute == null) {
            text(c,"3D HUD · STANDVORSCHAU",480,142,24,LIGHT,Paint.Align.CENTER);
            text(c,previewStatus == null ? "HERE-Route wird geprüft …" : previewStatus,480,220,32,Color.WHITE,Paint.Align.CENTER);
            c.restoreToCount(layer); c.restore(); return;
        }
        if (previewRoute != null) {
            drawHerePreview(c);
            c.restoreToCount(layer); c.restore(); return;
        }
        // The near field stays aligned with the white marker. The distant junction
        // is introduced with a smooth crossfade and modest perspective expansion.
        if (roundBlend < .999f) {
            int normalLayer = c.saveLayerAlpha(0, 0, W, H, Math.round(255f * (1f - roundBlend)));
            if (scene == 4) drawHighway(c); else drawNormal(c);
            c.restoreToCount(normalLayer);
        }
        if (roundBlend > .001f) {
            int roundLayer = c.saveLayerAlpha(0, 0, W, H, Math.round(255f * roundBlend));
            drawRoundabout(c);
            c.restoreToCount(roundLayer);
        }

        drawPositionArrow(c);

        if (full) {
            String[] dist = {"1,2 km", "300 m", "200 m", "150 m", "1,0 km"};
            String[] street = {"Geradeaus", "Hauptstraße", "Bahnhofstraße", "2. Ausfahrt", "Ausfahrt 12"};
            int[] speed = {48, 42, 38, 28, 108};
            int shown = labelProgress < .5f ? previousScene : scene;
            float fade = labelProgress < .5f ? 1f - smooth(labelProgress * 2f) : smooth((labelProgress - .5f) * 2f);
            int alpha = Math.round(255f * fade);
            int white = Color.argb(alpha, 255, 255, 255);
            drawV3Maneuver(c, shown == 4 ? 2 : shown, dist[shown], street[shown], white, false);
            drawV3Speed(c, String.valueOf(speed[shown]), shown == 4 ? 100 : 50);
            drawV3Summary(c, "12 km", "18 min", "14:58");
            if (scene == 4) text(c, "DEMO · BEISPIELSPUREN", 480, 24, 16, LIGHT, Paint.Align.CENTER);
        }
        c.restoreToCount(layer);
        c.restore();
    }
}
