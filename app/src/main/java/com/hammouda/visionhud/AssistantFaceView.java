package com.hammouda.visionhud;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

final class AssistantFaceView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path sphere = new Path(), left = new Path(), right = new Path();
    private final Shader base = new RadialGradient(-12,-44,145,
            new int[]{0xff15baff,0xff086bd0,0xff073c92,0xff030a22},
            new float[]{0f,.30f,.65f,1f},Shader.TileMode.CLAMP);
    private final Shader cyan = new RadialGradient(-1,-38,75,
            new int[]{0xff59deff,0xa500bfff,0x0000bfff},
            new float[]{0f,.36f,1f},Shader.TileMode.CLAMP);
    private final Shader gold = new RadialGradient(-56,45,91,
            new int[]{0xffeee5a6,0xcac1b976,0x007e774e},
            new float[]{0f,.43f,1f},Shader.TileMode.CLAMP);
    private final Shader shadow = new RadialGradient(65,13,70,
            new int[]{0xc3000d45,0x00000d45},null,Shader.TileMode.CLAMP);
    private final Shader rim = new LinearGradient(-56,-80,70,75,
            new int[]{0xff66d7ff,0x88448fe9,0x003357bf,0x442066e0},
            new float[]{0f,.33f,.73f,1f},Shader.TileMode.CLAMP);
    private final Shader eyeLight = new LinearGradient(0,-29,0,38,
            new int[]{0xfffffffa,0xfff0f3eb,0xffd5e0dc},null,Shader.TileMode.CLAMP);
    private String state = "idle";
    private long started = SystemClock.uptimeMillis();
    private long nextBlink = started + 1800, blinkStarted = -1, touchStarted = -1;
    private final java.util.Random random = new java.util.Random();
    private final Path heart = new Path();

    AssistantFaceView(Context context) {
        super(context);
        setContentDescription("VisionHUD Personal Assistant");
        // Destination dialog only; no touch effect in the driving HUD.
        setOnClickListener(v -> playAcknowledgement());
        heart.moveTo(0, 10); heart.cubicTo(-32,-12,-12,-29,0,-13);
        heart.cubicTo(12,-29,32,-12,0,10); heart.close();
        sphere.addCircle(0,0,87,Path.Direction.CW);
        // Asymmetric, tilted eye contours from the supplied visual reference.
        left.moveTo(-73,-39);
        left.cubicTo(-58,-39,-39,-24,-31,-12);
        left.cubicTo(-26,-3,-28,8,-33,10);
        left.cubicTo(-42,10,-65,-3,-75,-13);
        left.cubicTo(-81,-20,-79,-35,-73,-39);
        left.close();
        right.moveTo(6,-6);
        right.cubicTo(22,-6,42,-1,62,7);
        right.cubicTo(60,18,53,28,40,30);
        right.cubicTo(26,31,9,25,-2,20);
        right.cubicTo(-9,15,-5,2,6,-6);
        right.close();
    }

    void resetExitAnimation() {
        animate().cancel();
        setRotationX(0f);
        setTranslationY(0f);
        setAlpha(1f);
    }

    void animateExit(Runnable finished) {
        resetExitAnimation();
        setCameraDistance(8000f * getResources().getDisplayMetrics().density);
        animate().rotationX(-70f).translationY(getHeight() * .28f).alpha(0f)
                .setDuration(320L)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(finished).start();
    }

    void playAcknowledgement() {
        touchStarted = SystemClock.uptimeMillis();
        invalidate();
    }

    void clearAcknowledgement() {
        touchStarted = -1;
        invalidate();
    }

    void setState(String value) {
        state = value;
        started = SystemClock.uptimeMillis();
        invalidate();
    }

    private void fill(Canvas c, Shader shader) {
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
        p.setShader(shader);
        c.drawCircle(0,0,87,p);
        p.setShader(null);
    }

    private void eye(Canvas c, Path shape, float y, float blink, float gaze) {
        c.save();
        c.translate(gaze,y);
        c.scale(1f,blink);
        c.translate(0,-y);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
        p.setShader(eyeLight);
        c.drawPath(shape,p);
        p.setShader(null);
        c.restore();
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        c.drawColor(Color.BLACK);
        long now = SystemClock.uptimeMillis();
        boolean playful = touchStarted >= 0 && now - touchStarted < 1500;
        float phase = playful ? (now - touchStarted)/1500f : 0f;
        float unit = Math.min(getWidth()/220f,getHeight()/(playful ? 248f : 194f));
        if (unit <= 0) return;
        c.save();
        c.translate(getWidth()/2f,getHeight()/2f);
        c.scale(unit,unit);
        if (now >= nextBlink) { blinkStarted = now; nextBlink = now + 1500 + random.nextInt(2001); }
        long elapsed = now - blinkStarted;
        float blink = blinkStarted >= 0 && elapsed < 180 ? (float)Math.max(.08,Math.abs(elapsed-90)/90.0) : 1f;
        if (playful) {
            blink = .12f;
            c.translate((float)Math.sin(phase*Math.PI*4)*6, 14);
        }
        c.save();
        if (playful) c.rotate((float)Math.sin(phase*Math.PI*2)*22f);
        float gaze = (float)(Math.sin(now/900.0)*2.2);
        c.save();
        c.clipPath(sphere);
        fill(c,base);
        fill(c,cyan);
        fill(c,gold);
        fill(c,shadow);
        p.setColor(0x7d003a94);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.0f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(-68,-47,-39,-36,p);
        c.drawLine(23,-22,54,-13,p);
        eye(c,left,-14,blink,gaze);
        eye(c,right,12,blink,gaze);
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.7f);
        p.setShader(rim);
        c.drawCircle(0,0,86,p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        c.restore();
        if (playful) {
            c.save(); c.translate(0,-103-phase*9); c.scale(.75f,.75f);
            p.setColor(0xffff527f); p.setAlpha((int)(255*Math.min(1,(1-phase)*4)));
            c.drawPath(heart,p); p.setAlpha(255); c.restore();
        }
        c.restore();
        if (isShown() && !"waiting".equals(state)) postInvalidateDelayed(33);
    }
}
