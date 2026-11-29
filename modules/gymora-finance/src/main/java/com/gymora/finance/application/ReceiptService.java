package com.gymora.finance.application;

import com.gymora.finance.application.FinanceSettingsService.SettingsView;
import com.gymora.subscription.application.SubscriptionLedger;
import com.gymora.subscription.application.SubscriptionLedger.ReceiptData;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A payment as printed: the gym's receipt details plus the payment and its subscription. */
@Service
public class ReceiptService {

    private final SubscriptionLedger ledger;
    private final FinanceSettingsService settings;

    public ReceiptService(SubscriptionLedger ledger, FinanceSettingsService settings) {
        this.ledger = ledger;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public Receipt receipt(UUID paymentId) {
        ReceiptData data = ledger.receipt(paymentId);
        SettingsView s = settings.current();
        return new Receipt(new Header(s.receiptName(), s.receiptAddress(), s.receiptPhone(), s.receiptTaxId(),
                s.receiptFooter(), s.receiptFormat().name()), data);
    }

    public record Header(String name, String address, String phone, String taxId, String footer, String format) {
    }

    public record Receipt(Header gym, ReceiptData payment) {
    }
}
