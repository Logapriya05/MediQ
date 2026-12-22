package com.mediq.schedule;

import java.time.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pure slot generation (no Spring, no DB) so the rules are easy to unit-test.
 *
 * Weekly rules are in the doctor's local time; each generated slot is converted to a UTC
 * instant using that zone FOR THAT DATE, so daylight-saving changes are handled by java.time.
 * If a local time does not exist (DST gap) the slot is skipped; if it is ambiguous
 * (DST overlap) the earlier offset is used.
 */
public final class SlotGenerator {
    private SlotGenerator() {}

    public record Rule(int weekday, LocalTime start, LocalTime end, int slotMinutes) {}

    public static List<TimeRange> generate(LocalDate from, LocalDate to, ZoneId zone, List<Rule> rules,
                                           List<TimeRange> blocked, Instant notBefore) {
        List<TimeRange> slots = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            int weekday = date.getDayOfWeek().getValue();
            for (Rule rule : rules) {
                if (rule.weekday() != weekday) continue;
                Duration step = Duration.ofMinutes(rule.slotMinutes());
                for (LocalTime t = rule.start();
                     !t.plus(step).isAfter(rule.end()) && !t.plus(step).isBefore(t); // stop at midnight wrap
                     t = t.plus(step)) {
                    LocalDateTime local = LocalDateTime.of(date, t);
                    if (zone.getRules().getValidOffsets(local).isEmpty()) continue; // DST gap
                    Instant start = local.atZone(zone).toInstant();
                    TimeRange slot = new TimeRange(start, start.plus(step));
                    if (start.isBefore(notBefore)) continue;
                    if (blocked.stream().anyMatch(slot::overlaps)) continue;
                    slots.add(slot);
                }
            }
        }
        slots.sort(Comparator.comparing(TimeRange::start));
        return slots;
    }

    /** True if the rule's block contains the whole appointment, both read in the doctor's local time. */
    public static boolean covers(Rule rule, ZonedDateTime start, ZonedDateTime end) {
        return rule.weekday() == start.getDayOfWeek().getValue() && start.toLocalDate().equals(end.toLocalDate())
                && !start.toLocalTime().isBefore(rule.start()) && !end.toLocalTime().isAfter(rule.end());
    }

    /** True if two rules on the same weekday overlap in local time. */
    public static boolean overlapping(Rule a, Rule b) {
        return a.weekday() == b.weekday() && a.start().isBefore(b.end()) && b.start().isBefore(a.end());
    }
}
