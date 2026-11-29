package com.gymora.finance;

import com.gymora.security.capability.DefaultProfileGrants;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Capabilities of the finance module, and what the starting profiles get.
 * Keep the backfill migration V202611290901 in step with {@link #grants()}.
 */
@Component
public class FinanceCapabilities implements DefaultProfileGrants {

    /** The cash page: today's takings and everything since the last closing. */
    public static final String CASH_READ = "finance.cash.read";
    public static final String CASH_CLOSE = "finance.cash.close";
    /** Past closings, with their differences. */
    public static final String CLOSING_READ = "finance.closing.read";
    /** Monthly reports and their exports. */
    public static final String REPORT_READ = "finance.report.read";
    /** Closing schedule, till float and receipt details. */
    public static final String SETTINGS_MANAGE = "finance.settings.manage";

    @Override
    public Map<DefaultProfile, Set<String>> grants() {
        return Map.of(
                DefaultProfile.MANAGER, Set.of(CASH_READ, CASH_CLOSE, CLOSING_READ, REPORT_READ, SETTINGS_MANAGE),
                DefaultProfile.RECEPTIONIST, Set.of(CASH_READ, CASH_CLOSE),
                DefaultProfile.TRAINER, Set.of());
    }
}
