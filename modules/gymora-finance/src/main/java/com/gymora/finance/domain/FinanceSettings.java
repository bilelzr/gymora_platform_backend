package com.gymora.finance.domain;

import com.gymora.common.persistence.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.DayOfWeek;

/** A gym's cash and receipt settings. One per gym; absent means the defaults. */
@Entity
@Table(name = "finance_settings")
public class FinanceSettings extends TenantScopedEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "closing_frequency", nullable = false, length = 10)
    private ClosingFrequency closingFrequency = ClosingFrequency.DAILY;

    @Column(name = "closing_weekday", nullable = false)
    private int closingWeekday = DayOfWeek.SUNDAY.getValue();

    @Column(name = "float_millimes", nullable = false)
    private long floatMillimes;

    @Column(name = "receipt_name", length = 150)
    private String receiptName;

    @Column(name = "receipt_address", length = 300)
    private String receiptAddress;

    @Column(name = "receipt_phone", length = 30)
    private String receiptPhone;

    @Column(name = "receipt_tax_id", length = 40)
    private String receiptTaxId;

    @Column(name = "receipt_footer", length = 200)
    private String receiptFooter;

    @Enumerated(EnumType.STRING)
    @Column(name = "receipt_format", nullable = false, length = 10)
    private ReceiptFormat receiptFormat = ReceiptFormat.TICKET;

    public FinanceSettings() {
    }

    public void apply(SettingsDetails d) {
        this.closingFrequency = d.closingFrequency();
        this.closingWeekday = d.closingWeekday().getValue();
        this.floatMillimes = d.floatMillimes();
        this.receiptName = d.receiptName();
        this.receiptAddress = d.receiptAddress();
        this.receiptPhone = d.receiptPhone();
        this.receiptTaxId = d.receiptTaxId();
        this.receiptFooter = d.receiptFooter();
        this.receiptFormat = d.receiptFormat();
    }

    public ClosingFrequency getClosingFrequency() {
        return closingFrequency;
    }

    public DayOfWeek getClosingWeekday() {
        return DayOfWeek.of(closingWeekday);
    }

    public long getFloatMillimes() {
        return floatMillimes;
    }

    public String getReceiptName() {
        return receiptName;
    }

    public String getReceiptAddress() {
        return receiptAddress;
    }

    public String getReceiptPhone() {
        return receiptPhone;
    }

    public String getReceiptTaxId() {
        return receiptTaxId;
    }

    public String getReceiptFooter() {
        return receiptFooter;
    }

    public ReceiptFormat getReceiptFormat() {
        return receiptFormat;
    }

    public record SettingsDetails(ClosingFrequency closingFrequency, DayOfWeek closingWeekday, long floatMillimes,
                                  String receiptName, String receiptAddress, String receiptPhone, String receiptTaxId,
                                  String receiptFooter, ReceiptFormat receiptFormat) {
    }
}
