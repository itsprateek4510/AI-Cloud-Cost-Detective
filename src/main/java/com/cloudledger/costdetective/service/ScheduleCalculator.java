package com.cloudledger.costdetective.service;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** Schedule arithmetic shared by the API and the dispatcher. */
public final class ScheduleCalculator {

    private ScheduleCalculator() {
    }

    /**
     * Next occurrence at hour:00 UTC. Weekly schedules use the requested weekday;
     * a candidate at or before now rolls forward one cadence.
     */
    public static OffsetDateTime nextRun(OffsetDateTime now, String cadence, int weekday, int hourUtc) {
        OffsetDateTime utc = now.withOffsetSameInstant(ZoneOffset.UTC);
        OffsetDateTime candidate = utc.withHour(hourUtc).withMinute(0).withSecond(0).withNano(0);
        if ("weekly".equals(cadence)) {
            int current = utc.getDayOfWeek().getValue() - 1;
            candidate = candidate.plusDays(Math.floorMod(weekday - current, 7));
        }
        if (!candidate.isAfter(utc)) {
            candidate = candidate.plusDays("weekly".equals(cadence) ? 7 : 1);
        }
        return candidate;
    }

    public static boolean isWeekend(OffsetDateTime value) {
        return value.getDayOfWeek() == DayOfWeek.SATURDAY || value.getDayOfWeek() == DayOfWeek.SUNDAY;
    }

    public static BigDecimal orDefault(BigDecimal value, String fallback) {
        return value == null ? new BigDecimal(fallback).setScale(2) : value;
    }
}
