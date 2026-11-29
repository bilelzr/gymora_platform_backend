package com.gymora.finance.domain;

import com.gymora.common.persistence.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * The cash counted at a cut-off, compared with what should be there. Covers every movement after
 * the previous closing up to {@code closedAt}. Never changed once saved.
 */
@Entity
@Table(name = "finance_cash_closing")
public class CashClosing extends TenantScopedEntity {

    @Column(name = "period_start", updatable = false)
    private Instant periodStart;

    @Column(name = "closed_at", nullable = false, updatable = false)
    private Instant closedAt;

    @Column(name = "float_millimes", nullable = false, updatable = false)
    private long floatMillimes;

    @Column(name = "cash_in_millimes", nullable = false, updatable = false)
    private long cashInMillimes;

    @Column(name = "voids_millimes", nullable = false, updatable = false)
    private long voidsMillimes;

    @Column(name = "expected_millimes", nullable = false, updatable = false)
    private long expectedMillimes;

    @Column(name = "counted_millimes", nullable = false, updatable = false)
    private long countedMillimes;

    @Column(name = "difference_millimes", nullable = false, updatable = false)
    private long differenceMillimes;

    @Column(name = "payment_count", nullable = false, updatable = false)
    private int paymentCount;

    @Column(name = "void_count", nullable = false, updatable = false)
    private int voidCount;

    @Column(name = "note", updatable = false, length = 500)
    private String note;

    @Column(name = "closed_by_name", nullable = false, updatable = false, length = 150)
    private String closedByName;

    protected CashClosing() {
    }

    public CashClosing(Instant periodStart, Instant closedAt, CashTotals totals, long countedMillimes, String note,
                       String closedByName) {
        this.periodStart = periodStart;
        this.closedAt = closedAt;
        this.floatMillimes = totals.floatMillimes();
        this.cashInMillimes = totals.cashInMillimes();
        this.voidsMillimes = totals.voidsMillimes();
        this.expectedMillimes = totals.expectedMillimes();
        this.paymentCount = totals.paymentCount();
        this.voidCount = totals.voidCount();
        this.countedMillimes = countedMillimes;
        this.differenceMillimes = countedMillimes - totals.expectedMillimes();
        this.note = note;
        this.closedByName = closedByName;
    }

    public Instant getPeriodStart() {
        return periodStart;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public long getFloatMillimes() {
        return floatMillimes;
    }

    public long getCashInMillimes() {
        return cashInMillimes;
    }

    public long getVoidsMillimes() {
        return voidsMillimes;
    }

    public long getExpectedMillimes() {
        return expectedMillimes;
    }

    public long getCountedMillimes() {
        return countedMillimes;
    }

    public long getDifferenceMillimes() {
        return differenceMillimes;
    }

    public int getPaymentCount() {
        return paymentCount;
    }

    public int getVoidCount() {
        return voidCount;
    }

    public String getNote() {
        return note;
    }

    public String getClosedByName() {
        return closedByName;
    }

    /** What should be in the till: float + cash received − cash given back for voided payments. */
    public record CashTotals(long floatMillimes, long cashInMillimes, int paymentCount, long voidsMillimes,
                             int voidCount) {

        public long expectedMillimes() {
            return floatMillimes + cashInMillimes - voidsMillimes;
        }
    }
}
