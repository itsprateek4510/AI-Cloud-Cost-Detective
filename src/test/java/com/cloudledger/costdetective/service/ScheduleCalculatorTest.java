package com.cloudledger.costdetective.service;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduleCalculatorTest {

    private static final OffsetDateTime WEDNESDAY = OffsetDateTime.of(2026, 12, 9, 10, 30, 0, 0, ZoneOffset.UTC);

    @Test
    void dailyRunsAtNextOccurrenceOfTheHour() {
        OffsetDateTime next = ScheduleCalculator.nextRun(WEDNESDAY, "daily", 0, 9);

        assertThat(next).isEqualTo(OffsetDateTime.of(2026, 12, 10, 9, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    void dailyUsesTodayWhenTheHourIsStillAhead() {
        OffsetDateTime next = ScheduleCalculator.nextRun(WEDNESDAY, "daily", 0, 18);

        assertThat(next).isEqualTo(OffsetDateTime.of(2026, 12, 9, 18, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    void weeklyUsesMondayZeroConvention() {
        // 2026-12-09 is a Wednesday (Python weekday 2). Monday is 0.
        OffsetDateTime next = ScheduleCalculator.nextRun(WEDNESDAY, "weekly", 0, 9);

        assertThat(next).isEqualTo(OffsetDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    void weeklyPicksLaterTheSameDayWhenTheHourIsStillAhead() {
        // Wednesday is weekday 2.
        OffsetDateTime next = ScheduleCalculator.nextRun(WEDNESDAY, "weekly", 2, 18);

        assertThat(next).isEqualTo(OffsetDateTime.of(2026, 12, 9, 18, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    void weeklyRollsAWeekWhenTheCandidateIsExactlyNow() {
        OffsetDateTime next = ScheduleCalculator.nextRun(WEDNESDAY, "weekly", 2, 10);

        assertThat(next).isEqualTo(OffsetDateTime.of(2026, 12, 16, 10, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    void normalizesInputToUtc() {
        OffsetDateTime local = WEDNESDAY.withOffsetSameInstant(ZoneOffset.ofHours(5));
        OffsetDateTime next = ScheduleCalculator.nextRun(local, "daily", 0, 9);

        assertThat(next.getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(next).isEqualTo(OffsetDateTime.of(2026, 12, 10, 9, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    void treatsSaturdayAndSundayAsWeekend() {
        assertThat(ScheduleCalculator.isWeekend(OffsetDateTime.of(2026, 12, 12, 0, 0, 0, 0, ZoneOffset.UTC))).isTrue();
        assertThat(ScheduleCalculator.isWeekend(OffsetDateTime.of(2026, 12, 13, 0, 0, 0, 0, ZoneOffset.UTC))).isTrue();
        assertThat(ScheduleCalculator.isWeekend(WEDNESDAY)).isFalse();
    }
}
