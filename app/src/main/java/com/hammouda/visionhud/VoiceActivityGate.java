package com.hammouda.visionhud;

/** Conservative activity gate for 20 ms frames after platform AEC.
 * This detects probable speech, not the identity of a speaker.
 */
final class VoiceActivityGate {
    private int frames, window;
    private double floor = -60.0;
    boolean accept(double db, double periodicity) {
        if (!Double.isFinite(db) || !Double.isFinite(periodicity)) return false;
        // Calibrate on residual playback and room noise before arming.
        if (frames++ < 30) {
            floor = frames == 1 ? db : .90 * floor + .10 * db;
            return false;
        }
        boolean voiced = db >= Math.max(-42.0, floor + 12.0) && periodicity >= .62;
        window = ((window << 1) | (voiced ? 1 : 0)) & 0x3ffff;
        // 12 voiced frames in the last 360 ms, not an isolated noise peak.
        if (Integer.bitCount(window) >= 12) return true;
        if (!voiced) floor = Math.max(-75.0, Math.min(-18.0, .97 * floor + .03 * db));
        return false;
    }
}
