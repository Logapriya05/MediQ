package com.mediq.schedule;

import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SlotGeneratorTest {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate MONDAY = LocalDate.of(2027, 1, 4);
    private static final SlotGenerator.Rule MON_10_TO_12 =
            new SlotGenerator.Rule(1, LocalTime.of(10, 0), LocalTime.of(12, 0), 30);

    @Test
    void generatesSlotsInDoctorZoneAndStoresUtc() {
        List<TimeRange> slots = SlotGenerator.generate(MONDAY, MONDAY, IST, List.of(MON_10_TO_12), List.of(), Instant.EPOCH);
        assertThat(slots).hasSize(4);
        // 10:00 IST == 04:30 UTC
        assertThat(slots.get(0).start()).isEqualTo(Instant.parse("2027-01-04T04:30:00Z"));
        assertThat(slots.get(3).end()).isEqualTo(Instant.parse("2027-01-04T06:30:00Z"));
    }

    @Test
    void onlyMatchingWeekdays() {
        LocalDate tuesday = MONDAY.plusDays(1);
        assertThat(SlotGenerator.generate(tuesday, tuesday, IST, List.of(MON_10_TO_12), List.of(), Instant.EPOCH)).isEmpty();
    }

    @Test
    void partialTrailingSlotIsDropped() {
        var rule = new SlotGenerator.Rule(1, LocalTime.of(10, 0), LocalTime.of(10, 50), 30);
        assertThat(SlotGenerator.generate(MONDAY, MONDAY, IST, List.of(rule), List.of(), Instant.EPOCH)).hasSize(1);
    }

    @Test
    void blockedRangesAndBookedSlotsAreRemoved() {
        // Leave from 10:15 to 11:00 IST overlaps the 10:00 and 10:30 slots.
        var leave = new TimeRange(Instant.parse("2027-01-04T04:45:00Z"), Instant.parse("2027-01-04T05:30:00Z"));
        var slots = SlotGenerator.generate(MONDAY, MONDAY, IST, List.of(MON_10_TO_12), List.of(leave), Instant.EPOCH);
        assertThat(slots).extracting(TimeRange::start).containsExactly(
                Instant.parse("2027-01-04T05:30:00Z"), Instant.parse("2027-01-04T06:00:00Z"));
    }

    @Test
    void adjacentRangeDoesNotBlock() {
        // Half-open ranges: an exception ending exactly at 10:00 does not block the 10:00 slot.
        var before = new TimeRange(Instant.parse("2027-01-04T03:00:00Z"), Instant.parse("2027-01-04T04:30:00Z"));
        assertThat(SlotGenerator.generate(MONDAY, MONDAY, IST, List.of(MON_10_TO_12), List.of(before), Instant.EPOCH)).hasSize(4);
    }

    @Test
    void pastSlotsAreNotOffered() {
        Instant now = Instant.parse("2027-01-04T05:10:00Z"); // 10:40 IST
        var slots = SlotGenerator.generate(MONDAY, MONDAY, IST, List.of(MON_10_TO_12), List.of(), now);
        assertThat(slots).hasSize(2);
    }

    @Test
    void daylightSavingGapIsSkippedAndOffsetsFollowTheDate() {
        ZoneId ny = ZoneId.of("America/New_York");
        // 2027-03-14 is the US spring-forward Sunday: 02:00-03:00 local does not exist.
        LocalDate dstDay = LocalDate.of(2027, 3, 14);
        var rule = new SlotGenerator.Rule(7, LocalTime.of(1, 0), LocalTime.of(4, 0), 60);
        var slots = SlotGenerator.generate(dstDay, dstDay, ny, List.of(rule), List.of(), Instant.EPOCH);
        assertThat(slots).extracting(TimeRange::start).containsExactly(
                Instant.parse("2027-03-14T06:00:00Z"),  // 01:00 EST (UTC-5)
                Instant.parse("2027-03-14T07:00:00Z")); // 03:00 EDT (UTC-4); 02:00 skipped
    }

    @Test
    void detectsOverlappingRules() {
        var a = new SlotGenerator.Rule(1, LocalTime.of(10, 0), LocalTime.of(12, 0), 30);
        var b = new SlotGenerator.Rule(1, LocalTime.of(11, 30), LocalTime.of(13, 0), 30);
        var c = new SlotGenerator.Rule(1, LocalTime.of(12, 0), LocalTime.of(13, 0), 30);
        assertThat(SlotGenerator.overlapping(a, b)).isTrue();
        assertThat(SlotGenerator.overlapping(a, c)).isFalse();
    }
}
