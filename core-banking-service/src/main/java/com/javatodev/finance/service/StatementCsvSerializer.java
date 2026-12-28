package com.javatodev.finance.service;

import com.javatodev.finance.model.dto.response.StatementExportEntry;
import com.javatodev.finance.model.dto.response.StatementExportResponse;

import java.util.List;

public final class StatementCsvSerializer {

    public static final String HEADER = "transactionId,transactionType,amount,referenceNumber,createdAt";
    private static final String CRLF = "\r\n";

    private StatementCsvSerializer() {
    }

    public static String toCsv(StatementExportResponse response) {
        List<StatementExportEntry> entries = response != null && response.getEntries() != null
            ? response.getEntries()
            : List.of();
        return toCsv(entries);
    }

    public static String toCsv(List<StatementExportEntry> entries) {
        StringBuilder sb = new StringBuilder();
        sb.append(HEADER).append(CRLF);
        if (entries != null) {
            for (StatementExportEntry entry : entries) {
                sb.append(escapeText(entry.getTransactionId())).append(',')
                    .append(escape(entry.getTransactionType() != null ? entry.getTransactionType().name() : null)).append(',')
                    .append(escape(entry.getAmount() != null ? entry.getAmount().toPlainString() : null)).append(',')
                    .append(escapeText(entry.getReferenceNumber())).append(',')
                    .append(escape(entry.getCreatedAt() != null ? entry.getCreatedAt().toString() : null))
                    .append(CRLF);
            }
        }
        return sb.toString();
    }

    static String escapeText(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        String sanitized = (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r')
            ? "'" + value
            : value;
        return escape(sanitized);
    }

    static String escape(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuotes = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ',' || c == '"' || c == '\r' || c == '\n') {
                needsQuotes = true;
                break;
            }
        }
        if (!needsQuotes) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

}
