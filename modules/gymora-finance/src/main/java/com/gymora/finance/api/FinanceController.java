package com.gymora.finance.api;

import com.gymora.common.web.PageResponse;
import com.gymora.finance.FinanceCapabilities;
import com.gymora.finance.application.CashService;
import com.gymora.finance.application.CashService.CashSummary;
import com.gymora.finance.application.CashService.ClosingView;
import com.gymora.finance.application.ExportService;
import com.gymora.finance.application.ExportService.Export;
import com.gymora.finance.application.ExportService.ExportKind;
import com.gymora.finance.application.FinanceSettingsService;
import com.gymora.finance.application.FinanceSettingsService.SettingsView;
import com.gymora.finance.application.ReceiptService;
import com.gymora.finance.application.ReceiptService.Receipt;
import com.gymora.finance.application.ReportService;
import com.gymora.finance.application.ReportService.MonthlyReport;
import com.gymora.finance.domain.ClosingFrequency;
import com.gymora.finance.domain.FinanceSettings.SettingsDetails;
import com.gymora.finance.domain.ReceiptFormat;
import com.gymora.security.capability.RequiresCapability;
import com.gymora.subscription.SubscriptionCapabilities;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.YearMonth;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/finance")
@Tag(name = "Finance", description = "The gym's cash, closings, receipts, reports and finance settings.")
public class FinanceController {

    private final CashService cash;
    private final FinanceSettingsService settings;
    private final ReportService reports;
    private final ExportService exports;
    private final ReceiptService receipts;

    public FinanceController(CashService cash, FinanceSettingsService settings, ReportService reports,
                             ExportService exports, ReceiptService receipts) {
        this.cash = cash;
        this.settings = settings;
        this.reports = reports;
        this.exports = exports;
        this.receipts = receipts;
    }

    @GetMapping("/cash")
    @RequiresCapability(FinanceCapabilities.CASH_READ)
    @Operation(summary = "Today's takings, the till since the last closing, and when the next closing is due")
    public CashSummary cash() {
        return cash.summary();
    }

    @PostMapping("/closings")
    @RequiresCapability(FinanceCapabilities.CASH_CLOSE)
    @Operation(summary = "Close the cash now with the counted amount",
            description = "A reason is required when counted ≠ expected. expectedMillimes, when sent, must still be "
                    + "the expected amount (409 error.closing_changed if money moved meanwhile).")
    public ResponseEntity<ClosingView> close(@Valid @RequestBody CloseRequest request) {
        return ResponseEntity.status(201).body(cash.close(request.countedMillimes(), request.expectedMillimes(),
                request.note()));
    }

    @GetMapping("/closings")
    @RequiresCapability(FinanceCapabilities.CLOSING_READ)
    @Operation(summary = "Past closings, latest first")
    public PageResponse<ClosingView> closings(@RequestParam(defaultValue = "0") @Min(0) int page,
                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.of(cash.history(page, size), view -> view);
    }

    @GetMapping("/reports/monthly")
    @RequiresCapability(FinanceCapabilities.REPORT_READ)
    @Operation(summary = "A month's figures (yyyy-MM, the current month by default)")
    public MonthlyReport monthly(@RequestParam(required = false) YearMonth month) {
        return reports.monthly(month);
    }

    @GetMapping("/reports/export")
    @RequiresCapability(FinanceCapabilities.REPORT_READ)
    @Operation(summary = "Excel export (CSV): a month's payments or sales, or today's unpaid subscriptions")
    public ResponseEntity<byte[]> export(@RequestParam ExportKind kind, @RequestParam(required = false) YearMonth month) {
        Export export = exports.export(kind, month);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(export.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(export.content());
    }

    @GetMapping("/receipts/{paymentId}")
    @RequiresCapability(SubscriptionCapabilities.PAYMENT_READ)
    @Operation(summary = "What a printed receipt shows for a payment")
    public Receipt receipt(@PathVariable UUID paymentId) {
        return receipts.receipt(paymentId);
    }

    @GetMapping("/settings")
    @RequiresCapability(FinanceCapabilities.SETTINGS_MANAGE)
    public SettingsView settings() {
        return settings.current();
    }

    @PutMapping("/settings")
    @RequiresCapability(FinanceCapabilities.SETTINGS_MANAGE)
    @Operation(summary = "Closing rhythm, till float and receipt details")
    public SettingsView updateSettings(@Valid @RequestBody SettingsRequest request) {
        return settings.update(request.toDetails());
    }

    public record CloseRequest(@NotNull @Min(0) @Max(1_000_000_000L) Long countedMillimes, Long expectedMillimes,
                               @Size(max = 500) String note) {
    }

    public record SettingsRequest(
            @NotNull ClosingFrequency closingFrequency,
            @NotNull DayOfWeek closingWeekday,
            @NotNull @Min(0) @Max(100_000_000L) Long floatMillimes,
            @Size(max = 150) String receiptName,
            @Size(max = 300) String receiptAddress,
            @Size(max = 30) String receiptPhone,
            @Size(max = 40) String receiptTaxId,
            @Size(max = 200) String receiptFooter,
            @NotNull ReceiptFormat receiptFormat) {

        SettingsDetails toDetails() {
            return new SettingsDetails(closingFrequency, closingWeekday, floatMillimes, blank(receiptName),
                    blank(receiptAddress), blank(receiptPhone), blank(receiptTaxId), blank(receiptFooter), receiptFormat);
        }

        private static String blank(String value) {
            return value == null || value.isBlank() ? null : value.trim();
        }
    }
}
