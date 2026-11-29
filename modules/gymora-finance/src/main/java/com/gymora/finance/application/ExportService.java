package com.gymora.finance.application;

import com.gymora.common.error.BusinessRuleException;
import com.gymora.subscription.application.SubscriptionLedger;
import com.gymora.subscription.application.SubscriptionLedger.MemberRef;
import com.gymora.subscription.application.SubscriptionLedger.PaymentLine;
import com.gymora.subscription.application.SubscriptionLedger.SaleLine;
import com.gymora.tenant.application.GymCalendar;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exports for Excel: CSV in UTF-8 with a byte-order mark (so accents and Arabic open correctly),
 * ";" between columns and "60,000" amounts in French and Arabic, "," and "60.000" in English, as
 * Excel expects in each language. Column titles come from the message files.
 */
@Service
public class ExportService {

    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final SubscriptionLedger ledger;
    private final GymCalendar calendar;
    private final MessageSource messages;

    public ExportService(SubscriptionLedger ledger, GymCalendar calendar, MessageSource messages) {
        this.ledger = ledger;
        this.calendar = calendar;
        this.messages = messages;
    }

    /** {@code month} null: the gym's current month. */
    @Transactional(readOnly = true)
    public Export export(ExportKind kind, YearMonth asked) {
        LocalDate today = calendar.today();
        YearMonth month = asked != null ? asked : YearMonth.from(today);
        if (month.atDay(1).isAfter(today)) {
            throw new BusinessRuleException("error.report_future_month");
        }
        LocalDate upTo = month.atEndOfMonth().isBefore(today) ? month.atEndOfMonth() : today;
        ZoneId zone = calendar.zone();
        List<List<String>> rows = switch (kind) {
            case PAYMENTS -> payments(month.atDay(1), upTo, zone);
            case SALES -> sales(ledger.salesBetween(month.atDay(1).atStartOfDay(zone).toInstant(),
                    upTo.plusDays(1).atStartOfDay(zone).toInstant()), zone, today, false);
            case UNPAID -> sales(ledger.unpaid(), zone, today, true);
        };
        String prefix = "csv." + kind.name().toLowerCase();
        String name = message(prefix + ".file") + (kind == ExportKind.UNPAID ? "-" + today : "-" + month) + ".csv";
        return new Export(name, csv(message(prefix + ".header"), rows));
    }

    private List<List<String>> payments(LocalDate from, LocalDate to, ZoneId zone) {
        List<List<String>> rows = new ArrayList<>();
        for (PaymentLine p : ledger.paymentsBetween(from, to)) {
            MemberRef m = p.member();
            rows.add(List.of(p.receiptNumber(), DATE.format(p.paidOn()), TIME.format(p.paidAt().atZone(zone)),
                    m == null ? "" : m.memberNumber(), m == null ? "" : m.fullName(), nullToEmpty(p.planName()),
                    FinanceFormats.number(p.amountMillimes()), message("csv.method.cash"), p.receivedByName(),
                    p.voided() ? message("csv.voided") + " : " + nullToEmpty(p.voidReason()) : ""));
        }
        return rows;
    }

    private List<List<String>> sales(List<SaleLine> list, ZoneId zone, LocalDate today, boolean withAge) {
        List<List<String>> rows = new ArrayList<>();
        for (SaleLine s : list) {
            if (!withAge && s.cancelled()) {
                continue;
            }
            MemberRef m = s.member();
            LocalDate soldOn = LocalDate.ofInstant(s.soldAt(), zone);
            List<String> row = new ArrayList<>(List.of(DATE.format(soldOn), m == null ? "" : m.memberNumber(),
                    m == null ? "" : m.fullName(), m == null ? "" : m.phone(), s.planName(),
                    DATE.format(s.startDate()), DATE.format(s.endDate()), FinanceFormats.number(s.priceMillimes()),
                    FinanceFormats.number(s.discountMillimes()), FinanceFormats.number(s.amountDueMillimes()),
                    FinanceFormats.number(s.paidMillimes()), FinanceFormats.number(s.remainingMillimes())));
            row.add(withAge ? String.valueOf(ChronoUnit.DAYS.between(soldOn, today))
                    : message(s.renewal() ? "csv.renewal" : "csv.new"));
            rows.add(row);
        }
        return rows;
    }

    private byte[] csv(String header, List<List<String>> rows) {
        String separator = FinanceFormats.english() ? "," : ";";
        StringBuilder out = new StringBuilder();
        out.append(String.join(separator, List.of(header.split("\\|")).stream().map(h -> escape(h, separator)).toList()))
                .append("\r\n");
        for (List<String> row : rows) {
            out.append(String.join(separator, row.stream().map(v -> escape(v, separator)).toList())).append("\r\n");
        }
        byte[] body = out.toString().getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[BOM.length + body.length];
        System.arraycopy(BOM, 0, result, 0, BOM.length);
        System.arraycopy(body, 0, result, BOM.length, body.length);
        return result;
    }

    /** Quotes a value when it holds the separator, a quote or a line break. */
    static String escape(String value, String separator) {
        String v = value == null ? "" : value;
        if (v.contains(separator) || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private String message(String key) {
        return messages.getMessage(key, null, key, LocaleContextHolder.getLocale());
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    public enum ExportKind { PAYMENTS, SALES, UNPAID }

    public record Export(String fileName, byte[] content) {
    }
}
