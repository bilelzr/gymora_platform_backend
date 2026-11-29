package com.gymora.finance.application;

import com.gymora.security.user.CurrentUser;
import java.text.NumberFormat;
import java.util.Locale;
import org.springframework.context.i18n.LocaleContextHolder;

/** Amounts and names as messages and exports show them, in the caller's language. */
final class FinanceFormats {

    private FinanceFormats() {
    }

    static boolean english() {
        return "en".equals(LocaleContextHolder.getLocale().getLanguage());
    }

    /** 60000 millimes → "60,000" (French, Arabic) or "60.000" (English), without thousands separators. */
    static String number(long millimes) {
        NumberFormat format = NumberFormat.getNumberInstance(english() ? Locale.US : Locale.FRANCE);
        format.setMinimumFractionDigits(3);
        format.setMaximumFractionDigits(3);
        format.setGroupingUsed(false);
        return format.format(millimes / 1000.0);
    }

    /** 60000 millimes → "60,000 DT" or "60.000 TND". */
    static String amount(long millimes) {
        return number(millimes) + (english() ? " TND" : " DT");
    }

    static String currentUserName() {
        return CurrentUser.get()
                .map(user -> user.fullName() != null && !user.fullName().isBlank() ? user.fullName() : user.username())
                .filter(name -> name != null && !name.isBlank())
                .orElse("?");
    }
}
