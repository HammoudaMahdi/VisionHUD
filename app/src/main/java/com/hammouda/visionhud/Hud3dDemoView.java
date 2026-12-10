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
    private final boolean full;
    private boolean mirrored;
    private int scene;
    private float bend, opacity = 1f;
    private float entrance = 1f;
    private ValueAnimator intro;
    private ValueAnimator transition;
    private final Typeface font = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final LinearGradient road = new LinearGradient(0, 60, 0, 320,
            new int[]{0xff000000, 0xff03101d, 0xff0a2136}, new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
    private final LinearGradient edge = new LinearGradient(0, 30, 0, 330,
            new int[]{0xff071a2a, 0xff4697d3, LIGHT}, new float[]{0f, .48f, 1f}, Shader.TileMode.CLAMP);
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
        if (value < 0 || value > 3 || value == scene) return;
        if (transition != null) transition.cancel();
        final float start = bend;
        final float target = value == 1 ? -1f : value == 2 ? 1f : 0f;
        scene = value;
        transition = ValueAnimator.ofFloat(0f, 1f);
        transition.setDuration(560);
        transition.setInterpolator(new AccelerateDecelerateInterpolator());
        transition.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            bend = start + (target - start) * t;
            opacity = .35f + .65f * t;
            invalidate();
        });
        transition.start();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (full && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            entrance = 0f;
            intro = ValueAnimator.ofFloat(0f, 1f);
            intro.setDuration(420);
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

    private void roadEdge(float side) {
        path.reset();
        path.moveTo(420 + side * 182, 321);
        path.cubicTo(420 + side * 112, 220, 420 + side * 52 + bend * 18, 117,
                420 + side * 21 + bend * 145, 41);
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
        // Wide high-contrast shapes, no hairline road markings or decorative map labels.
        path.reset();
        path.moveTo(238, 321);
        path.cubicTo(308, 220, 368 + bend * 18, 117, 399 + bend * 145, 41);
        path.lineTo(441 + bend * 145, 41);
        path.cubicTo(472 + bend * 18, 117, 532, 220, 602, 321);
        path.close();
        fill(Color.WHITE); p.setShader(road); c.drawPath(path, p);
        for (float side : new float[]{-1f, 1f}) {
            roadEdge(side);
            stroke(0xff092c47, 10f, null); c.drawPath(path, p);
            stroke(LIGHT, 4.5f, edge); c.drawPath(path, p);
        }
        path.reset();
        path.moveTo(420, 312);
        if (scene == 3) {
            path.lineTo(420, 126);
            path.cubicTo(356, 126, 353, 70, 407, 62);
            path.cubicTo(441, 56, 466, 67, 470, 86);
            path.lineTo(535, 44);
        } else {
            path.cubicTo(420, 220, 420 + bend * 18, 117, 420 + bend * 145, 41);
        }
        if (scene == 3) {
            stroke(0xff44749b, 9f, null);
            c.drawOval(354, 53, 479, 130, p);
        }
        if (scene == 3) {
            stroke(0xff082740, 24f, null); c.drawPath(path, p);
            stroke(0xff0872c1, 15f, null); c.drawPath(path, p);
            stroke(BLUE, 9f, route); c.drawPath(path, p);
        } else {
            // Taper the route with depth rather than using a constant-width screen stroke.
            ribbon.reset();
            ribbon.moveTo(407, 312);
            ribbon.cubicTo(411, 220, 415 + bend * 18, 117, 418 + bend * 145, 41);
            ribbon.lineTo(422 + bend * 145, 41);
            ribbon.cubicTo(425 + bend * 18, 117, 429, 220, 433, 312);
            ribbon.close();
            stroke(0xff08283e, 18f, null); c.drawPath(ribbon, p);
            stroke(0xff0a5790, 8f, null); c.drawPath(ribbon, p);
            fill(BLUE); p.setShader(route); c.drawPath(ribbon, p);
            stroke(LIGHT, 2.5f, route); c.drawPath(path, p);
        }
        p.setShader(null);

        // White position arrow on a blue halo. Same mirror transform for every element.
        path.reset();
        path.moveTo(420, 249); path.lineTo(386, 301);
        path.lineTo(420, 289); path.lineTo(454, 301); path.close();
        stroke(0xff06253e, 22f, null); c.drawPath(path, p);
        stroke(0xff0b5489, 12f, null); c.drawPath(path, p);
        stroke(0xff24b9ff, 5f, null); c.drawPath(path, p);
        fill(Color.WHITE); c.drawPath(path, p);

        if (full) {
            String[] dist = {"1,2 km", "300 m", "200 m", "150 m"};
            String[] street = {"Geradeaus", "Hauptstraße", "Bahnhofstraße", "2. Ausfahrt"};
            int[] speed = {48, 42, 38, 28};
            int alpha = Math.round(255f * opacity);
            int white = Color.argb(alpha, 255, 255, 255);
            c.save(); c.translate(650, 168);
            stroke(white, 7f, null);
            path.reset();
            if (scene == 3) {
                c.drawArc(-25, -25, 25, 25, 40, 285, false, p);
                path.moveTo(10, -27); path.lineTo(28, -27); path.lineTo(28, -8);
            } else if (scene == 0) {
                path.moveTo(0, 26); path.lineTo(0, -26);
                path.moveTo(-15, -11); path.lineTo(0, -26); path.lineTo(15, -11);
            } else {
                float sign = scene == 1 ? -1 : 1;
                path.moveTo(0, 26); path.lineTo(0, 0);
                path.quadTo(0, -10, sign * 12, -10); path.lineTo(sign * 28, -10);
                path.moveTo(sign * 14, -24); path.lineTo(sign * 28, -10); path.lineTo(sign * 14, 4);
            }
            c.drawPath(path, p); c.restore();
            text(c, dist[scene], 706, 166, 46, white, Paint.Align.LEFT);
            text(c, street[scene], 706, 203, 24, white, Paint.Align.LEFT);
            fill(0xffef4545); c.drawCircle(102, 305, 31, p);
            fill(Color.WHITE); c.drawCircle(102, 305, 23, p);
            text(c, "50", 102, 315, 27, Color.BLACK, Paint.Align.CENTER);
            text(c, String.valueOf(speed[scene]), 188, 325, 73, Color.WHITE, Paint.Align.CENTER);
            text(c, "km/h", 188, 352, 21, LIGHT, Paint.Align.CENTER);
            text(c, "12 km", 345, 389, 25, Color.WHITE, Paint.Align.CENTER);
            text(c, "18 min", 480, 389, 25, Color.WHITE, Paint.Align.CENTER);
            text(c, "14:58", 615, 389, 25, Color.WHITE, Paint.Align.CENTER);
            fill(0xff56bfff); c.drawCircle(414, 381, 2.8f, p); c.drawCircle(549, 381, 2.8f, p);
        }
        c.restoreToCount(layer);
        c.restore();
    }
}
