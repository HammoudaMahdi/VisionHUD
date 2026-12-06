package com.hammouda.visionhud;

import org.junit.Test;
import static org.junit.Assert.*;

public class RouteSpeedLimitProviderTest {
    @Test public void convertsKnownLimit() {
        assertEquals(Integer.valueOf(50), RouteSpeedLimitProvider.toKmh(50.0 / 3.6));
    }
    @Test public void rejectsUnknownOrInvalidLimit() {
        assertNull(RouteSpeedLimitProvider.toKmh(null));
        assertNull(RouteSpeedLimitProvider.toKmh(0.0));
        assertNull(RouteSpeedLimitProvider.toKmh(Double.NaN));
        assertNull(RouteSpeedLimitProvider.toKmh(-1.0));
    }
    @Test public void calculatesSegmentDistance() {
        assertEquals(5.0, RouteSpeedLimitProvider.distanceToSegment(-10, 5, 10, 5), 0.0001);
        assertEquals(10.0, RouteSpeedLimitProvider.distanceToSegment(10, 0, 20, 0), 0.0001);
    }
}
