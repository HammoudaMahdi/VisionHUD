/*
 * Copyright (c) 2026 Mahdi Hammouda. All rights reserved.
 * This VisionHUD source code is the property of Mahdi Hammouda.
 */
package com.hammouda.visionhud;

import android.location.Location;
import com.here.sdk.core.GeoCoordinates;
import com.here.sdk.routing.Route;
import com.here.sdk.routing.Section;
import com.here.sdk.routing.Span;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Stationary prototype only: approximate geometry matching on the preview route.
 * Not road-network map matching or a validated driver assistance function.
 */
final class RouteSpeedLimitProvider {
    // Reserved for an explicit unlimited flag from a verified data source.
    // Explore Span does not document zero as unlimited: keep zero unknown.
    static final int UNLIMITED = -1;
    private static final double METERS_PER_DEGREE = 111195.0;
    private static final double MAX_ACCURACY_METERS = 10.0;
    private static final double MAX_DISTANCE_METERS = 15.0;
    private final List<Segment> segments = new ArrayList<>();

    private static final class Segment {
        final double latA, lonA, latB, lonB;
        final Integer limit;
        Segment(GeoCoordinates a, GeoCoordinates b, Integer limit) {
            latA = a.latitude; lonA = a.longitude;
            latB = b.latitude; lonB = b.longitude;
            this.limit = limit;
        }
    }

    void clear() { segments.clear(); }

    void setRoute(Route route) {
        clear();
        if (route == null) return;
        try {
            for (Section section : route.getSections()) {
                for (Span span : section.getSpans()) {
                    Double raw = span.getSpeedLimitInMetersPerSecond();
                    Integer limit = toKmh(raw);
                    List<GeoCoordinates> points = span.getGeometry().vertices;
                    for (int i = 1; i < points.size(); i++) {
                        segments.add(new Segment(points.get(i - 1), points.get(i), limit));
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            // Missing/unsupported SDK data must never leave a partially loaded route.
            clear();
            android.util.Log.w("VisionHUD", "Route speed-limit data unavailable", e);
        }
    }

    static Integer toKmh(Double metersPerSecond) {
        if (metersPerSecond == null || !Double.isFinite(metersPerSecond)
                || metersPerSecond <= 0 || metersPerSecond > 100) return null;
        long kmh = Math.round(metersPerSecond * 3.6);
        return kmh > 0 ? (int) kmh : null;
    }

    Integer findLimit(Location location) {
        if (location == null || !location.hasAccuracy()
                || !Float.isFinite(location.getAccuracy())
                || location.getAccuracy() <= 0 || location.getAccuracy() > MAX_ACCURACY_METERS) return null;
        double lat = location.getLatitude(), lon = location.getLongitude();
        if (!Double.isFinite(lat) || !Double.isFinite(lon)) return null;
        double lonScale = METERS_PER_DEGREE * Math.cos(Math.toRadians(lat));
        boolean found = false;
        Integer result = null;
        for (Segment s : segments) {
            double ax = (s.lonA - lon) * lonScale;
            double ay = (s.latA - lat) * METERS_PER_DEGREE;
            double bx = (s.lonB - lon) * lonScale;
            double by = (s.latB - lat) * METERS_PER_DEGREE;
            if (distanceToSegment(ax, ay, bx, by) > MAX_DISTANCE_METERS) continue;
            // Conflicting limits or missing attributes near a junction: show unknown.
            if (found && !Objects.equals(result, s.limit)) return null;
            result = s.limit;
            found = true;
        }
        return found ? result : null;
    }

    static double distanceToSegment(double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay;
        double lengthSquared = dx * dx + dy * dy;
        double t = lengthSquared == 0 ? 0 : -(ax * dx + ay * dy) / lengthSquared;
        t = Math.max(0, Math.min(1, t));
        return Math.hypot(ax + t * dx, ay + t * dy);
    }
}
