package com.javatodev.finance.model;

import com.javatodev.finance.exception.InvalidStatementRequestException;

import java.util.Locale;

public enum StatementExportFormat {
    JSON,
    CSV;

    public static StatementExportFormat resolve(String formatParam, String acceptHeader) {
        if (formatParam != null && !formatParam.isBlank()) {
            return switch (formatParam.trim().toLowerCase(Locale.ROOT)) {
                case "json" -> JSON;
                case "csv" -> CSV;
                default -> throw new InvalidStatementRequestException(
                    "Unsupported statement export format: " + formatParam + ". Supported formats are json and csv."
                );
            };
        }
        if (acceptHeader != null && acceptHeader.toLowerCase(Locale.ROOT).contains("text/csv")) {
            return CSV;
        }
        return JSON;
    }
}
