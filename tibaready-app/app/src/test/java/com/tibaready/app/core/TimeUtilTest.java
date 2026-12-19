package com.tibaready.app.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

public class TimeUtilTest {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final Instant NOW = Instant.parse("2026-12-15T11:30:00Z"); // 14:30 in Nairobi

    @Test
    public void parsesTheTimestampFormatsTheBackendReturns() {
        Instant expected = Instant.parse("2026-12-15T10:02:11.123456Z");
        assertEquals(expected, TimeUtil.parse("2026-12-15T10:02:11.123456+00:00"));
        assertEquals(expected, TimeUtil.parse("2026-12-15T10:02:11.123456Z"));
        assertEquals(expected, TimeUtil.parse("2026-12-15T13:02:11.123456+03:00"));
    }

    @Test
    public void missingOrBrokenTimestampsBecomeNullRatherThanCrashing() {
        assertNull(TimeUtil.parse(null));
        assertNull(TimeUtil.parse(""));
        assertNull(TimeUtil.parse("yesterday"));
    }

    @Test
    public void isoRoundTrips() {
        assertEquals(NOW, TimeUtil.parse(TimeUtil.toIso(NOW)));
    }

    @Test
    public void durationsReadTheWayPeopleSayThem() {
        assertEquals("under 1 min", TimeUtil.formatDuration(0));
        assertEquals("12 min", TimeUtil.formatDuration(12));
        assertEquals("1 h 05 min", TimeUtil.formatDuration(65));
        assertEquals("2 d 3 h", TimeUtil.formatDuration(2 * 24 * 60 + 3 * 60 + 20));
    }

    @Test
    public void elapsedTimeNeverGoesNegativeWhenClocksDisagree() {
        assertEquals(0, TimeUtil.minutesBetween(NOW.plusSeconds(90), NOW));
    }

    @Test
    public void recentEventsAreRelativeAndOlderOnesShowTheLocalClockTime() {
        assertEquals("just now", TimeUtil.ago(NOW.minusSeconds(20), NOW, NAIROBI));
        assertEquals("7 min ago", TimeUtil.ago(NOW.minus(Duration.ofMinutes(7)), NOW, NAIROBI));
        assertEquals("1 h 05 min ago", TimeUtil.ago(NOW.minus(Duration.ofMinutes(65)), NOW, NAIROBI));
        assertEquals("Yesterday 23:30", TimeUtil.ago(NOW.minus(Duration.ofHours(15)), NOW, NAIROBI));
    }

    @Test
    public void clockTimesUseTheFacilityTimeZone() {
        assertEquals("14:02", TimeUtil.dateTime(Instant.parse("2026-12-15T11:02:00Z"), NOW, NAIROBI));
        assertEquals("Yesterday 09:15", TimeUtil.dateTime(Instant.parse("2026-12-14T06:15:00Z"), NOW, NAIROBI));
        assertEquals("12 Dec, 08:00", TimeUtil.dateTime(Instant.parse("2026-12-12T05:00:00Z"), NOW, NAIROBI));
    }
}
