package com.hammouda.visionhud;

import com.here.sdk.core.GeoCoordinates;
import com.here.sdk.routing.Maneuver;
import com.here.sdk.routing.Route;
import com.here.sdk.routing.Section;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Read-only HERE geometry and instruction timeline for stationary route playback. */
final class HudRoutePreview {
    private static final double M = 111195.0;
    private final List<GeoCoordinates> points = new ArrayList<>();
    private final List<Double> lengths = new ArrayList<>();
    private final List<Instruction> instructions = new ArrayList<>();
    final double length;
    final long durationSeconds;
    static final class Instruction {
        final double at;
        final String text, action;
        Instruction(double at, String text, String action) {
            this.at = at; this.text = text; this.action = action;
        }
    }
    HudRoutePreview(Route route) {
        double offset = 0;
        for (Section section : route.getSections()) {
            List<GeoCoordinates> vertices = section.getGeometry().vertices;
            double[] offsets = new double[vertices.size()];
            for (int i = 0; i < vertices.size(); i++) {
                GeoCoordinates v = vertices.get(i);
                if (!points.isEmpty()) {
                    GeoCoordinates prev = points.get(points.size()-1);
                    double d = distance(prev, v);
                    if (d > .02) { offset += d; points.add(v); lengths.add(offset); }
                } else { points.add(v); lengths.add(offset); }
                offsets[i] = offset;
            }
            for (Maneuver m : section.getManeuvers()) {
                int i = m.getOffset();
                String action = m.getAction().name(), text = m.getText();
                if (i >= 0 && i < offsets.length && text != null && !text.trim().isEmpty()
                        && !"DEPART".equals(action) && !"CONTINUE_ON".equals(action))
                    instructions.add(new Instruction(offsets[i], text.trim(), action));
            }
        }
        length = offset;
        durationSeconds = route.getDuration().getSeconds();
        instructions.sort((a,b) -> Double.compare(a.at,b.at));
    }
    private static double distance(GeoCoordinates a, GeoCoordinates b) {
        return Math.hypot((b.latitude-a.latitude)*M,
                (b.longitude-a.longitude)*M*Math.cos(Math.toRadians((a.latitude+b.latitude)*.5)));
    }
    boolean valid() { return points.size() > 1 && Double.isFinite(length) && length > .1; }
    private int index(double at) {
        int lo=0, hi=lengths.size()-1;
        while (lo<hi) { int mid=(lo+hi)/2; if (lengths.get(mid)<at) lo=mid+1; else hi=mid; }
        return Math.max(1,lo);
    }
    private double[] position(double at) {
        at=Math.max(0, Math.min(length, at));
        int i=index(at);
        GeoCoordinates a=points.get(i-1), b=points.get(i);
        double t=(at-lengths.get(i-1))/(lengths.get(i)-lengths.get(i-1));
        return new double[]{a.latitude+(b.latitude-a.latitude)*t, a.longitude+(b.longitude-a.longitude)*t};
    }
    // Playback coordinates are local to the demo; never supplied to Android GPS.
    GeoCoordinates coordinateAt(double at) {
        double[] p = position(at);
        return new GeoCoordinates(p[0], p[1]);
    }

    double bearingAt(double at) {
        double start = Math.max(0, Math.min(length, at - 1));
        double end = Math.min(length, Math.max(start + .1, at + 4));
        double[] a = position(start), b = position(end);
        double east = (b[1] - a[1]) * Math.cos(Math.toRadians((a[0] + b[0]) * .5));
        double north = b[0] - a[0];
        return (Math.toDegrees(Math.atan2(east, north)) + 360) % 360;
    }

    // Preserve all nearby geometry vertices, plus interpolated start and end.
    // Local east/north coordinates rotated into the playback heading.
    int sample(double at,float[] x,float[] z) {
        if (!valid()) return 0;
        double end=Math.min(length,at+170);
        if (end-at<.05) return 0;
        double[] origin=position(at), forward=position(Math.min(length,at+3));
        double lonScale=M*Math.cos(Math.toRadians(origin[0]));
        double e=(forward[1]-origin[1])*lonScale, n=(forward[0]-origin[0])*M;
        double norm=Math.hypot(e,n);
        if (norm<.001) return 0;
        e/=norm; n/=norm;
        int c=0;
        x[c]=0; z[c++]=0;
        int i=index(at);
        int limit=Math.min(x.length,z.length);
        // Keep the nearest vertices; do not jump over a complex junction.
        while(i<points.size() && lengths.get(i)<end && c<limit-1) {
            if(lengths.get(i)>at+.02) {
                GeoCoordinates p=points.get(i);
                double east=(p.longitude-origin[1])*lonScale, north=(p.latitude-origin[0])*M;
                x[c]=(float)(east*n-north*e); z[c]=(float)(east*e+north*n); c++;
            }
            i++;
        }
        if (i>=points.size() || lengths.get(i)>=end) {
            double[] p=position(end);
            double east=(p[1]-origin[1])*lonScale,north=(p[0]-origin[0])*M;
            x[c]=(float)(east*n-north*e); z[c]=(float)(east*e+north*n); c++;
        }
        return c;
    }
    Instruction next(double at) {
        for (Instruction m:instructions) if(m.at>=at-.5) return m;
        return null;
    }
    static String distanceText(double m) {
        return m>=1000?String.format(Locale.GERMANY,"%.1f km",m/1000):
                Math.max(0,Math.round(m))+" m";
    }
}
