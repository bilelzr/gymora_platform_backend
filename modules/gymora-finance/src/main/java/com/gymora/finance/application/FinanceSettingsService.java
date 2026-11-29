package com.gymora.finance.application;

import com.gymora.common.tenant.TenantContext;
import com.gymora.finance.domain.ClosingFrequency;
import com.gymora.finance.domain.FinanceSettings;
import com.gymora.finance.domain.FinanceSettings.SettingsDetails;
import com.gymora.finance.domain.FinanceSettingsRepository;
import com.gymora.finance.domain.ReceiptFormat;
import com.gymora.tenant.application.GymService;
import java.time.DayOfWeek;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FinanceSettingsService {

    private final FinanceSettingsRepository settings;
    private final GymService gyms;

    public FinanceSettingsService(FinanceSettingsRepository settings, GymService gyms) {
        this.settings = settings;
        this.gyms = gyms;
    }

    /** The gym's settings, or the defaults when it never saved any. */
    @Transactional(readOnly = true)
    public SettingsView current() {
        return settings.findCurrent().map(SettingsView::of).orElseGet(this::defaults);
    }

    @Transactional
    public SettingsView update(SettingsDetails details) {
        FinanceSettings row = settings.findCurrent().orElseGet(FinanceSettings::new);
        row.apply(details);
        return SettingsView.of(settings.saveAndFlush(row));
    }

    /**
     * Locks the gym's settings row for the rest of the transaction, creating it if needed, so two
     * people closing the cash at the same moment are handled one after the other.
     */
    @Transactional
    public FinanceSettings lockForClosing() {
        return settings.lockCurrent().orElseGet(() -> {
            settings.saveAndFlush(new FinanceSettings());
            return settings.lockCurrent().orElseThrow();
        });
    }

    private SettingsView defaults() {
        String gymName = gyms.get(TenantContext.require()).getName();
        return new SettingsView(ClosingFrequency.DAILY, DayOfWeek.SUNDAY, 0, gymName, null, null, null, null,
                ReceiptFormat.TICKET);
    }

    public record SettingsView(ClosingFrequency closingFrequency, DayOfWeek closingWeekday, long floatMillimes,
                               String receiptName, String receiptAddress, String receiptPhone, String receiptTaxId,
                               String receiptFooter, ReceiptFormat receiptFormat) {

        static SettingsView of(FinanceSettings s) {
            return new SettingsView(s.getClosingFrequency(), s.getClosingWeekday(), s.getFloatMillimes(),
                    s.getReceiptName(), s.getReceiptAddress(), s.getReceiptPhone(), s.getReceiptTaxId(),
                    s.getReceiptFooter(), s.getReceiptFormat());
        }
    }
}
