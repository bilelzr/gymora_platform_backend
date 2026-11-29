package com.gymora.finance.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

/**
 * How often a gym closes its cash. It only decides when a closing is <em>due</em>: a closing always
 * covers everything since the previous one, and staff may close earlier (a shift change).
 */
public enum ClosingFrequency {
    DAILY,
    /** On a chosen day of the week. */
    WEEKLY,
    /** On the last day of the month. */
    MONTHLY;

    /** The next day a closing is due, today included. */
    public LocalDate nextDue(LocalDate today, DayOfWeek weekday) {
        return switch (this) {
            case DAILY -> today;
            case WEEKLY -> today.with(TemporalAdjusters.nextOrSame(weekday));
            case MONTHLY -> today.with(TemporalAdjusters.lastDayOfMonth());
        };
    }

    /** The last day a closing was due before today. */
    public LocalDate previousDue(LocalDate today, DayOfWeek weekday) {
        return switch (this) {
            case DAILY -> today.minusDays(1);
            case WEEKLY -> today.with(TemporalAdjusters.previous(weekday));
            case MONTHLY -> today.withDayOfMonth(1).minusDays(1);
        };
    }
}
