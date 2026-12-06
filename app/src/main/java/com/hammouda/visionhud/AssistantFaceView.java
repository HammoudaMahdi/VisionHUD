/*
 * VisionHUD - Personal Assistant face prototype.
 */
package com.hammouda.visionhud;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

final class AssistantFaceView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String state = "idle";
    AssistantFaceView(Context context) {
        super(context);
        setContentDescription("VisionHUD Personal Assistant");
    }
    void setState(String value) { state = value; invalidate(); }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.BLACK);
        float unit = Math.min(getWidth() / 360f, getHeight() / 120f);
        if (unit <= 0) return;
        canvas.save();
        canvas.translate(getWidth()/2f, getHeight()/2f);
        canvas.scale(unit, unit);
        long now = SystemClock.uptimeMillis();
        double blink = now % 4400L;
        float openness = blink < 180 ? (float) Math.max(.08, Math.abs(blink-90)/90) : 1f;
        float shift = state.equals("thinking") ? (float)(Math.sin(now/400.0)*5) : 0f;
        float pulse = state.equals("listening") || state.equals("speaking")
                ? (float)(.92+.08*Math.sin(now/220.0)) : 1f;
        for (int direction : new int[]{-1,1}) {
            float x = direction * 38 + shift;
            float halfHeight = 24 * openness * pulse;
            RectF eye = new RectF(x-13, -halfHeight, x+13, halfHeight);
            paint.setShader(null);
            paint.setColor(0x2248AFFF);
            canvas.drawRoundRect(new RectF(eye.left-7,eye.top-5,eye.right+7,eye.bottom+5), 14,14,paint);
            paint.setShader(new LinearGradient(x, -25, x, 25,
                    new int[]{0xffFFFFFF,0xffD1F1FF,0xff74BCFF},null,Shader.TileMode.CLAMP));
            canvas.drawRoundRect(eye, 13, 13, paint);
        }
        paint.setShader(null);
        canvas.restore();
        if (isShown()) postInvalidateDelayed(33);
    }
}
