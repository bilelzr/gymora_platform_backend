package com.gymora.finance.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.gymora.finance.application.ExportServiceAccess;
import java.time.DayOfWeek;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ClosingFrequencyTest {

    /** Wednesday 18 November 2026. */
    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 11, 18);

    @Test
    void dailyClosingsAreDueEveryEvening() {
        assertThat(ClosingFrequency.DAILY.nextDue(WEDNESDAY, DayOfWeek.SUNDAY)).isEqualTo(WEDNESDAY);
        assertThat(ClosingFrequency.DAILY.previousDue(WEDNESDAY, DayOfWeek.SUNDAY)).isEqualTo(WEDNESDAY.minusDays(1));
    }

    @Test
    void weeklyClosingsFallOnTheChosenDay() {
        assertThat(ClosingFrequency.WEEKLY.nextDue(WEDNESDAY, DayOfWeek.SUNDAY)).isEqualTo(LocalDate.of(2026, 11, 22));
        assertThat(ClosingFrequency.WEEKLY.previousDue(WEDNESDAY, DayOfWeek.SUNDAY)).isEqualTo(LocalDate.of(2026, 11, 15));
        // On the closing day itself, it is due today and the previous one was a week before.
        LocalDate sunday = LocalDate.of(2026, 11, 22);
        assertThat(ClosingFrequency.WEEKLY.nextDue(sunday, DayOfWeek.SUNDAY)).isEqualTo(sunday);
        assertThat(ClosingFrequency.WEEKLY.previousDue(sunday, DayOfWeek.SUNDAY)).isEqualTo(LocalDate.of(2026, 11, 15));
    }

    @Test
    void monthlyClosingsFallOnTheLastDay() {
        assertThat(ClosingFrequency.MONTHLY.nextDue(WEDNESDAY, DayOfWeek.SUNDAY)).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(ClosingFrequency.MONTHLY.previousDue(WEDNESDAY, DayOfWeek.SUNDAY)).isEqualTo(LocalDate.of(2026, 10, 31));
        assertThat(ClosingFrequency.MONTHLY.nextDue(LocalDate.of(2028, 2, 3), DayOfWeek.SUNDAY)).isEqualTo(LocalDate.of(2028, 2, 29));
    }

    @Test
    void csvValuesAreQuotedOnlyWhenNeeded() {
        assertThat(ExportServiceAccess.escape("Ben Salah", ";")).isEqualTo("Ben Salah");
        assertThat(ExportServiceAccess.escape("a;b", ";")).isEqualTo("\"a;b\"");
        assertThat(ExportServiceAccess.escape("dit \"non\"", ";")).isEqualTo("\"dit \"\"non\"\"\"");
        assertThat(ExportServiceAccess.escape(null, ";")).isEmpty();
    }
}
