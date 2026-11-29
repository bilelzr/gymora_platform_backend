package com.gymora.finance.application;

/** Opens {@link ExportService#escape} to tests in other packages. */
public final class ExportServiceAccess {

    private ExportServiceAccess() {
    }

    public static String escape(String value, String separator) {
        return ExportService.escape(value, separator);
    }
}
