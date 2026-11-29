package com.gymora.finance.application;

import com.gymora.common.error.BusinessRuleException;
import com.gymora.subscription.application.SubscriptionLedger;
import com.gymora.subscription.application.SubscriptionLedger.PaymentLine;
import com.gymora.subscription.application.SubscriptionLedger.RenewalStats;
import com.gymora.subscription.application.SubscriptionLedger.SaleLine;
import com.gymora.tenant.application.GymCalendar;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Monthly figures. "Collected" is cash received that was not voided; "sold" is what subscriptions
 * sold in the month are worth (cancelled ones left out). The current month runs up to today.
 */
@Service
public class ReportService {

    static final int MONTHS_IN_SERIES = 12;

    private final SubscriptionLedger ledger;
    private final GymCalendar calendar;

    public ReportService(SubscriptionLedger ledger, GymCalendar calendar) {
        this.ledger = ledger;
        this.calendar = calendar;
    }

    /** {@code month} null: the gym's current month. */
    @Transactional(readOnly = true)
    public MonthlyReport monthly(YearMonth asked) {
        LocalDate today = calendar.today();
        YearMonth month = asked != null ? asked : YearMonth.from(today);
        ZoneId zone = calendar.zone();
        LocalDate first = month.atDay(1);
        if (first.isAfter(today)) {
            throw new BusinessRuleException("error.report_future_month");
        }
        LocalDate upTo = min(month.atEndOfMonth(), today);

        // Collected, month by month over the last 12 months (the asked month last).
        YearMonth seriesStart = month.minusMonths(MONTHS_IN_SERIES - 1L);
        List<PaymentLine> payments = ledger.paymentsBetween(seriesStart.atDay(1), upTo).stream()
                .filter(p -> !p.voided()).toList();
        Map<YearMonth, Long> perMonth = new LinkedHashMap<>();
        for (int i = 0; i < MONTHS_IN_SERIES; i++) {
            perMonth.put(seriesStart.plusMonths(i), 0L);
        }
        for (PaymentLine p : payments) {
            perMonth.merge(YearMonth.from(p.paidOn()), p.amountMillimes(), Long::sum);
        }
        List<MonthAmount> series = perMonth.entrySet().stream()
                .map(e -> new MonthAmount(e.getKey().toString(), e.getValue())).toList();

        List<PaymentLine> inMonth = payments.stream().filter(p -> YearMonth.from(p.paidOn()).equals(month)).toList();
        long collected = inMonth.stream().mapToLong(PaymentLine::amountMillimes).sum();
        Map<String, long[]> perStaff = new LinkedHashMap<>();
        for (PaymentLine p : inMonth) {
            long[] t = perStaff.computeIfAbsent(p.receivedByName(), k -> new long[2]);
            t[0] += p.amountMillimes();
            t[1]++;
        }
        List<NamedAmount> byStaff = perStaff.entrySet().stream()
                .map(e -> new NamedAmount(e.getKey(), (int) e.getValue()[1], e.getValue()[0]))
                .sorted(Comparator.comparingLong(NamedAmount::amountMillimes).reversed()).toList();

        // Sales of the month.
        List<SaleLine> sales = ledger.salesBetween(first.atStartOfDay(zone).toInstant(),
                upTo.plusDays(1).atStartOfDay(zone).toInstant());
        List<SaleLine> kept = sales.stream().filter(s -> !s.cancelled()).toList();
        Map<String, long[]> perPlan = new LinkedHashMap<>();
        for (SaleLine s : kept) {
            long[] t = perPlan.computeIfAbsent(s.planName(), k -> new long[2]);
            t[0] += s.amountDueMillimes();
            t[1]++;
        }
        List<NamedAmount> byPlan = perPlan.entrySet().stream()
                .map(e -> new NamedAmount(e.getKey(), (int) e.getValue()[1], e.getValue()[0]))
                .sorted(Comparator.comparingLong(NamedAmount::amountMillimes).reversed()).toList();
        int renewals = (int) kept.stream().filter(SaleLine::renewal).count();

        // Unpaid today, by age of the sale.
        List<SaleLine> unpaid = ledger.unpaid();
        List<AgeBucket> aging = aging(unpaid, today, zone);
        long unpaidTotal = unpaid.stream().mapToLong(SaleLine::remainingMillimes).sum();

        // Renewal rate: subscriptions that ended this month (up to yesterday).
        RenewalStats renewalStats = ledger.renewals(first, min(month.atEndOfMonth(), today.minusDays(1)));

        return new MonthlyReport(month.toString(), first, upTo, !upTo.equals(month.atEndOfMonth()),
                collected, inMonth.size(), perMonth.getOrDefault(month.minusMonths(1), 0L),
                kept.size(), kept.stream().mapToLong(SaleLine::amountDueMillimes).sum(), kept.size() - renewals,
                renewals, sales.size() - kept.size(),
                unpaidTotal, unpaid.size(), renewalStats.ended(), renewalStats.renewed(),
                series, byPlan, byStaff, aging);
    }

    private static List<AgeBucket> aging(List<SaleLine> unpaid, LocalDate today, ZoneId zone) {
        long[][] buckets = new long[3][2];
        for (SaleLine s : unpaid) {
            long days = ChronoUnit.DAYS.between(LocalDate.ofInstant(s.soldAt(), zone), today);
            int i = days <= 30 ? 0 : days <= 60 ? 1 : 2;
            buckets[i][0] += s.remainingMillimes();
            buckets[i][1]++;
        }
        List<AgeBucket> result = new ArrayList<>();
        result.add(new AgeBucket(0, 30, (int) buckets[0][1], buckets[0][0]));
        result.add(new AgeBucket(31, 60, (int) buckets[1][1], buckets[1][0]));
        result.add(new AgeBucket(61, null, (int) buckets[2][1], buckets[2][0]));
        return result;
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    /**
     * {@code partial}: the month is not over yet. {@code previousMonthCollected} for comparison.
     * {@code endedSubscriptions}/{@code renewedSubscriptions}: renewal rate of subscriptions that
     * ended in the month (renewed within 30 days of their end).
     */
    public record MonthlyReport(String month, LocalDate from, LocalDate to, boolean partial,
                                long collectedMillimes, int paymentCount, long previousMonthCollectedMillimes,
                                int salesCount, long salesMillimes, int newCount, int renewalCount,
                                int cancelledCount, long unpaidMillimes, int unpaidCount,
                                int endedSubscriptions, int renewedSubscriptions,
                                List<MonthAmount> collectedPerMonth, List<NamedAmount> salesByPlan,
                                List<NamedAmount> collectedByStaff, List<AgeBucket> unpaidByAge) {
    }

    /** {@code month} as yyyy-MM. */
    public record MonthAmount(String month, long amountMillimes) {
    }

    public record NamedAmount(String name, int count, long amountMillimes) {
    }

    /** Days since the sale, {@code toDays} null for "and more". */
    public record AgeBucket(int fromDays, Integer toDays, int count, long amountMillimes) {
    }
}
