package com.mediq.schedule;

import java.time.Instant;

/** Half-open interval [start, end). Two ranges overlap iff a.start < b.end && b.start < a.end. */
public record TimeRange(Instant start, Instant end) {
    public boolean overlaps(TimeRange other) {
        return start.isBefore(other.end) && other.start.isBefore(end);
    }
}
