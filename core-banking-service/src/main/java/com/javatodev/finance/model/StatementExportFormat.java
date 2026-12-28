package com.javatodev.finance.model;

import com.javatodev.finance.exception.InvalidStatementRequestException;

import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Locale;

public enum StatementExportFormat {
    JSON,
    CSV;

    private static final MediaType TEXT_CSV = new MediaType("text", "csv");

    public static StatementExportFormat resolve(String formatParam, String acceptHeader) {
        if (formatParam != null) {
            return switch (formatParam.trim().toLowerCase(Locale.ROOT)) {
                case "json" -> JSON;
                case "csv" -> CSV;
                default -> throw new InvalidStatementRequestException(
                    "Unsupported statement export format: '" + formatParam + "'. Supported formats are json and csv."
                );
            };
        }
        if (acceptHeader != null && !acceptHeader.isBlank()) {
            try {
                List<MediaType> accepted = MediaType.parseMediaTypes(acceptHeader);
                double csvQuality = bestExplicitQuality(accepted, TEXT_CSV);
                double jsonQuality = bestExplicitQuality(accepted, MediaType.APPLICATION_JSON);
                if (csvQuality > 0.0 && csvQuality >= jsonQuality) {
                    return CSV;
                }
            } catch (InvalidMediaTypeException ignored) {
                return JSON;
            }
        }
        return JSON;
    }

    private static double bestExplicitQuality(List<MediaType> accepted, MediaType target) {
        double best = 0.0;
        for (MediaType candidate : accepted) {
            if (candidate.getType().equalsIgnoreCase(target.getType())
                && candidate.getSubtype().equalsIgnoreCase(target.getSubtype())) {
                best = Math.max(best, candidate.getQualityValue());
            }
        }
        return best;
    }
}
