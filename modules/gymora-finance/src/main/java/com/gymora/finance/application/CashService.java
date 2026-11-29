package com.gymora.finance.application;

import com.gymora.common.error.BusinessRuleException;
import com.gymora.finance.application.FinanceSettingsService.SettingsView;
import com.gymora.finance.domain.CashClosing;
import com.gymora.finance.domain.CashClosing.CashTotals;
import com.gymora.finance.domain.CashClosingRepository;
import com.gymora.finance.domain.ClosingFrequency;
import com.gymora.finance.domain.FinanceSettings;
import com.gymora.subscription.application.SubscriptionLedger;
import com.gymora.subscription.application.SubscriptionLedger.CashMovement;
import com.gymora.subscription.application.SubscriptionLedger.MovementKind;
import com.gymora.tenant.application.GymCalendar;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The gym's cash: what came in today, and what should be in the till since the last closing.
 * A closing is a cut-off: it covers every movement since the previous one. The gym's rhythm
 * (daily, weekly, monthly) only says when one is due.
 */
@Service
public class CashService {

    /** Most movements the cash page lists; totals always use all of them. */
    private static final int MOVEMENTS_SHOWN = 200;

    private final CashClosingRepository closings;
    private final FinanceSettingsService settings;
    private final SubscriptionLedger ledger;
    private final GymCalendar calendar;

    public CashService(CashClosingRepository closings, FinanceSettingsService settings, SubscriptionLedger ledger,
                       GymCalendar calendar) {
        this.closings = closings;
        this.settings = settings;
        this.ledger = ledger;
        this.calendar = calendar;
    }

    @Transactional(readOnly = true)
    public CashSummary summary() {
        Instant now = calendar.now();
        LocalDate today = calendar.today();
        ZoneId zone = calendar.zone();
        SettingsView config = settings.current();
        Optional<CashClosing> last = closings.findFirstByOrderByClosedAtDesc();

        List<CashMovement> open = ledger.movements(last.map(CashClosing::getClosedAt).orElse(null), now);
        CashTotals totals = totals(config.floatMillimes(), open);

        Instant startOfToday = today.atStartOfDay(zone).toInstant();
        List<CashMovement> todays = ledger.movements(startOfToday.minusNanos(1), now);

        return new CashSummary(
                Today.of(today, todays),
                new OpenPeriod(last.map(ClosingView::of).orElse(null), totals.floatMillimes(), totals.cashInMillimes(),
                        totals.paymentCount(), totals.voidsMillimes(), totals.voidCount(), totals.expectedMillimes()),
                schedule(config, today, zone, open),
                open.stream().limit(MOVEMENTS_SHOWN).toList());
    }

    /**
     * Closes the cash now. {@code expectedSeen} is what the person saw when counting: if money
     * moved since, they are asked to look again rather than closing on a stale figure.
     */
    @Transactional
    public ClosingView close(long countedMillimes, Long expectedSeen, String note) {
        FinanceSettings config = settings.lockForClosing();
        Instant now = calendar.now();
        Optional<CashClosing> last = closings.findFirstByOrderByClosedAtDesc();
        Instant periodStart = last.map(CashClosing::getClosedAt).orElse(null);
        CashTotals totals = totals(config.getFloatMillimes(), ledger.movements(periodStart, now));

        if (expectedSeen != null && expectedSeen != totals.expectedMillimes()) {
            throw new BusinessRuleException(HttpStatus.CONFLICT, "error.closing_changed",
                    FinanceFormats.amount(totals.expectedMillimes()));
        }
        String reason = note == null || note.isBlank() ? null : note.trim();
        if (countedMillimes != totals.expectedMillimes() && reason == null) {
            throw new BusinessRuleException("error.closing_note_required");
        }
        CashClosing closing = closings.saveAndFlush(
                new CashClosing(periodStart, now, totals, countedMillimes, reason, FinanceFormats.currentUserName()));
        return ClosingView.of(closing);
    }

    @Transactional(readOnly = true)
    public Page<ClosingView> history(int page, int size) {
        return closings.findAllByOrderByClosedAtDesc(PageRequest.of(page, size)).map(ClosingView::of);
    }

    // ---------- helpers ----------

    private static CashTotals totals(long floatMillimes, List<CashMovement> movements) {
        long in = 0;
        long out = 0;
        int payments = 0;
        int voids = 0;
        for (CashMovement m : movements) {
            if (m.kind() == MovementKind.PAYMENT) {
                in += m.amountMillimes();
                payments++;
            } else {
                out -= m.amountMillimes();
                voids++;
            }
        }
        return new CashTotals(floatMillimes, in, payments, out, voids);
    }

    /**
     * When the next closing is due, and since when one is late: the last due day passed with money
     * received on or before it that no closing has covered yet.
     */
    private static Schedule schedule(SettingsView config, LocalDate today, ZoneId zone, List<CashMovement> open) {
        ClosingFrequency frequency = config.closingFrequency();
        DayOfWeek weekday = config.closingWeekday();
        LocalDate previousDue = frequency.previousDue(today, weekday);
        Instant endOfPreviousDue = previousDue.plusDays(1).atStartOfDay(zone).toInstant();
        boolean late = open.stream().anyMatch(m -> m.at().isBefore(endOfPreviousDue));
        return new Schedule(frequency, weekday, frequency.nextDue(today, weekday), late ? previousDue : null);
    }

    // ---------- views ----------

    public record CashSummary(Today today, OpenPeriod open, Schedule schedule, List<CashMovement> movements) {
    }

    /** Net = received − voided today. {@code byStaff}: what each person received today. */
    public record Today(LocalDate date, long netMillimes, long receivedMillimes, int paymentCount, long voidedMillimes,
                        int voidCount, List<StaffAmount> byStaff) {

        static Today of(LocalDate date, List<CashMovement> movements) {
            long received = 0;
            long voided = 0;
            int payments = 0;
            int voids = 0;
            Map<String, long[]> perStaff = new LinkedHashMap<>();
            for (CashMovement m : movements) {
                if (m.kind() == MovementKind.PAYMENT) {
                    received += m.amountMillimes();
                    payments++;
                    long[] t = perStaff.computeIfAbsent(m.staffName(), k -> new long[2]);
                    t[0] += m.amountMillimes();
                    t[1]++;
                } else {
                    voided -= m.amountMillimes();
                    voids++;
                }
            }
            List<StaffAmount> byStaff = perStaff.entrySet().stream()
                    .map(e -> new StaffAmount(e.getKey(), e.getValue()[0], (int) e.getValue()[1]))
                    .sorted(Comparator.comparingLong(StaffAmount::amountMillimes).reversed())
                    .toList();
            return new Today(date, received - voided, received, payments, voided, voids, byStaff);
        }
    }

    public record StaffAmount(String name, long amountMillimes, int count) {
    }

    /** Since the last closing ({@code lastClosing} null: since the gym's first payment). */
    public record OpenPeriod(ClosingView lastClosing, long floatMillimes, long cashInMillimes, int paymentCount,
                             long voidsMillimes, int voidCount, long expectedMillimes) {
    }

    /** {@code lateSince}: the due day a closing was missed, or null when nothing is late. */
    public record Schedule(ClosingFrequency frequency, DayOfWeek weekday, LocalDate nextDue, LocalDate lateSince) {
    }

    public record ClosingView(UUID id, Instant periodStart, Instant closedAt, long floatMillimes, long cashInMillimes,
                              int paymentCount, long voidsMillimes, int voidCount, long expectedMillimes,
                              long countedMillimes, long differenceMillimes, String note, String closedByName) {

        static ClosingView of(CashClosing c) {
            return new ClosingView(c.getId(), c.getPeriodStart(), c.getClosedAt(), c.getFloatMillimes(),
                    c.getCashInMillimes(), c.getPaymentCount(), c.getVoidsMillimes(), c.getVoidCount(),
                    c.getExpectedMillimes(), c.getCountedMillimes(), c.getDifferenceMillimes(), c.getNote(),
                    c.getClosedByName());
        }
    }
}
