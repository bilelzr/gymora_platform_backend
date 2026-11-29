package com.gymora.subscription.application;

import com.gymora.common.error.NotFoundException;
import com.gymora.membership.application.MemberDirectory;
import com.gymora.membership.application.MemberDirectory.MemberSummary;
import com.gymora.subscription.domain.Payment;
import com.gymora.subscription.domain.PaymentRepository;
import com.gymora.subscription.domain.Subscription;
import com.gymora.subscription.domain.SubscriptionRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * What other modules (cash, reports, receipts) may read about money and sales. They get plain
 * records, never this module's entities, so the subscription model can change freely.
 * Every query runs through JPA, so it is limited to the current gym by the tenant filter.
 */
@Component
public class SubscriptionLedger {

    private final EntityManager em;
    private final SubscriptionRepository subscriptions;
    private final PaymentRepository payments;
    private final MemberDirectory members;

    public SubscriptionLedger(EntityManager em, SubscriptionRepository subscriptions, PaymentRepository payments,
                              MemberDirectory members) {
        this.em = em;
        this.subscriptions = subscriptions;
        this.payments = payments;
        this.members = members;
    }

    /**
     * Cash movements after {@code after} (exclusive; null = from the start) up to {@code upTo}
     * (inclusive): each payment counts when it was received, each void when it was voided.
     * A payment voided later is therefore a positive line in its own period and a negative one
     * in the period of the void.
     */
    @Transactional(readOnly = true)
    public List<CashMovement> movements(Instant after, Instant upTo) {
        Instant from = after == null ? Instant.EPOCH : after;
        List<Payment> received = em.createQuery(
                        "select p from Payment p where p.paidAt > :from and p.paidAt <= :upTo", Payment.class)
                .setParameter("from", from).setParameter("upTo", upTo).getResultList();
        List<Payment> voided = em.createQuery("""
                        select p from Payment p
                        where p.voidedAt is not null and p.voidedAt > :from and p.voidedAt <= :upTo""", Payment.class)
                .setParameter("from", from).setParameter("upTo", upTo).getResultList();

        Lookups lookups = lookups(Stream.concat(received.stream(), voided.stream()).toList());
        List<CashMovement> result = new ArrayList<>();
        for (Payment p : received) {
            result.add(new CashMovement(p.getId(), p.getReceiptNumber(), MovementKind.PAYMENT, p.getPaidAt(),
                    p.getAmountMillimes(), lookups.member(p.getMemberId()), lookups.plan(p.getSubscriptionId()),
                    p.getReceivedByName(), null));
        }
        for (Payment p : voided) {
            result.add(new CashMovement(p.getId(), p.getReceiptNumber(), MovementKind.VOID, p.getVoidedAt(),
                    -p.getAmountMillimes(), lookups.member(p.getMemberId()), lookups.plan(p.getSubscriptionId()),
                    p.getVoidedByName(), p.getVoidReason()));
        }
        result.sort(Comparator.comparing(CashMovement::at).reversed());
        return result;
    }

    /** Payments received on gym days {@code from}..{@code to} (both included), voided ones included. */
    @Transactional(readOnly = true)
    public List<PaymentLine> paymentsBetween(LocalDate from, LocalDate to) {
        List<Payment> list = em.createQuery("""
                        select p from Payment p where p.paidOn >= :from and p.paidOn <= :to
                        order by p.paidAt""", Payment.class)
                .setParameter("from", from).setParameter("to", to).getResultList();
        Lookups lookups = lookups(list);
        return list.stream().map(p -> new PaymentLine(p.getId(), p.getReceiptNumber(), p.getPaidAt(), p.getPaidOn(),
                p.getAmountMillimes(), lookups.member(p.getMemberId()), lookups.plan(p.getSubscriptionId()),
                p.getReceivedByName(), p.getVoidedAt(), p.getVoidedByName(), p.getVoidReason())).toList();
    }

    /** Subscriptions sold between two instants, each marked new (first for the member) or renewal. */
    @Transactional(readOnly = true)
    public List<SaleLine> salesBetween(Instant from, Instant toExclusive) {
        List<Subscription> sold = em.createQuery("""
                        select s from Subscription s where s.createdAt >= :from and s.createdAt < :to
                        order by s.createdAt""", Subscription.class)
                .setParameter("from", from).setParameter("to", toExclusive).getResultList();
        return saleLines(sold);
    }

    /** Subscriptions (not cancelled) with money still to pay, oldest sale first. */
    @Transactional(readOnly = true)
    public List<SaleLine> unpaid() {
        List<Subscription> list = em.createQuery("""
                select s from Subscription s
                where s.cancelledAt is null and s.paidMillimes < s.amountDueMillimes
                order by s.createdAt""", Subscription.class).getResultList();
        return saleLines(list);
    }

    /**
     * Subscriptions that ended between two gym days (both included, cancelled ones left out), and
     * how many of their members renewed: another subscription starting after this one and at the
     * latest 30 days after it ended.
     */
    @Transactional(readOnly = true)
    public RenewalStats renewals(LocalDate firstEnd, LocalDate lastEnd) {
        if (lastEnd.isBefore(firstEnd)) {
            return new RenewalStats(0, 0);
        }
        List<Subscription> ended = em.createQuery("""
                        select s from Subscription s
                        where s.cancelledAt is null and s.endDate >= :first and s.endDate <= :last""", Subscription.class)
                .setParameter("first", firstEnd).setParameter("last", lastEnd).getResultList();
        Map<UUID, List<Subscription>> byMember = allOf(ended.stream().map(Subscription::getMemberId).toList());
        int renewed = 0;
        for (Subscription s : ended) {
            LocalDate limit = s.getEndDate().plusDays(30);
            boolean hasNext = byMember.getOrDefault(s.getMemberId(), List.of()).stream()
                    .anyMatch(o -> !o.isCancelled() && o.getStartDate().isAfter(s.getStartDate())
                            && !o.getStartDate().isAfter(limit));
            if (hasNext) {
                renewed++;
            }
        }
        return new RenewalStats(ended.size(), renewed);
    }

    /** Everything a printed receipt shows about one payment. */
    @Transactional(readOnly = true)
    public ReceiptData receipt(UUID paymentId) {
        Payment p = payments.findById(paymentId).orElseThrow(() -> new NotFoundException("payment", paymentId));
        Subscription s = subscriptions.findById(p.getSubscriptionId())
                .orElseThrow(() -> new NotFoundException("subscription", p.getSubscriptionId()));
        long paidBefore = payments.findBySubscriptionIdOrderByPaidAtDesc(s.getId()).stream()
                .filter(o -> !o.isVoided() && o.getPaidAt().isBefore(p.getPaidAt()))
                .mapToLong(Payment::getAmountMillimes).sum();
        long remainingAfter = Math.max(0, s.getAmountDueMillimes() - paidBefore - p.getAmountMillimes());
        return new ReceiptData(p.getId(), p.getReceiptNumber(), p.getPaidAt(), p.getAmountMillimes(),
                p.getMethod().name(), p.getReceivedByName(), p.getVoidedAt(), p.getVoidReason(),
                members.require(p.getMemberId()), s.getPlanName(), s.getStartDate(), s.getEndDate(),
                s.getAmountDueMillimes(), paidBefore, remainingAfter);
    }

    // ---------- helpers ----------

    private List<SaleLine> saleLines(List<Subscription> list) {
        Map<UUID, List<Subscription>> byMember = allOf(list.stream().map(Subscription::getMemberId).toList());
        Map<UUID, MemberSummary> people = members.findAll(byMember.keySet());
        return list.stream().map(s -> {
            boolean renewal = byMember.getOrDefault(s.getMemberId(), List.of()).stream()
                    .anyMatch(o -> !o.isCancelled() && !o.getId().equals(s.getId())
                            && o.getStartDate().isBefore(s.getStartDate()));
            return new SaleLine(s.getId(), MemberRef.of(people.get(s.getMemberId())), s.getPlanName(),
                    s.getCreatedAt(), s.getStartDate(), s.getEndDate(), s.getPriceMillimes(), s.getDiscountMillimes(),
                    s.getAmountDueMillimes(), s.getPaidMillimes(), s.isCancelled(), renewal);
        }).toList();
    }

    private Map<UUID, List<Subscription>> allOf(Collection<UUID> memberIds) {
        Set<UUID> ids = Set.copyOf(memberIds);
        if (ids.isEmpty()) {
            return Map.of();
        }
        return em.createQuery("select s from Subscription s where s.memberId in :ids", Subscription.class)
                .setParameter("ids", ids).getResultList().stream()
                .collect(Collectors.groupingBy(Subscription::getMemberId));
    }

    private Lookups lookups(List<Payment> list) {
        Map<UUID, String> plans = subscriptions
                .findAllById(list.stream().map(Payment::getSubscriptionId).distinct().toList()).stream()
                .collect(Collectors.toMap(Subscription::getId, Subscription::getPlanName));
        Map<UUID, MemberSummary> people = members.findAll(list.stream().map(Payment::getMemberId).distinct().toList());
        return new Lookups(plans, people);
    }

    private record Lookups(Map<UUID, String> plans, Map<UUID, MemberSummary> people) {
        String plan(UUID subscriptionId) {
            return plans.get(subscriptionId);
        }

        MemberRef member(UUID memberId) {
            return MemberRef.of(people.get(memberId));
        }
    }

    // ---------- records other modules see ----------

    public enum MovementKind { PAYMENT, VOID }

    public record MemberRef(UUID id, String memberNumber, String firstName, String lastName, String phone) {

        static MemberRef of(MemberSummary m) {
            return m == null ? null : new MemberRef(m.id(), m.memberNumber(), m.firstName(), m.lastName(), m.phone());
        }

        public String fullName() {
            return firstName + " " + lastName;
        }
    }

    /** {@code amountMillimes} is negative for a void. {@code staffName}: who received, or who voided. */
    public record CashMovement(UUID paymentId, String receiptNumber, MovementKind kind, Instant at, long amountMillimes,
                               MemberRef member, String planName, String staffName, String voidReason) {
    }

    public record PaymentLine(UUID paymentId, String receiptNumber, Instant paidAt, LocalDate paidOn,
                              long amountMillimes, MemberRef member, String planName, String receivedByName,
                              Instant voidedAt, String voidedByName, String voidReason) {

        public boolean voided() {
            return voidedAt != null;
        }
    }

    public record SaleLine(UUID subscriptionId, MemberRef member, String planName, Instant soldAt, LocalDate startDate,
                           LocalDate endDate, long priceMillimes, long discountMillimes, long amountDueMillimes,
                           long paidMillimes, boolean cancelled, boolean renewal) {

        public long remainingMillimes() {
            return amountDueMillimes - paidMillimes;
        }
    }

    public record RenewalStats(int ended, int renewed) {
    }

    public record ReceiptData(UUID paymentId, String receiptNumber, Instant paidAt, long amountMillimes, String method,
                              String receivedByName, Instant voidedAt, String voidReason, MemberSummary member,
                              String planName, LocalDate startDate, LocalDate endDate, long amountDueMillimes,
                              long paidBeforeMillimes, long remainingAfterMillimes) {
    }
}
