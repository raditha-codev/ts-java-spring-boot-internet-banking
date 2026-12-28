package com.javatodev.finance.model.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Builder
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class StatementSummaryResponse {

    private String accountNumber;
    private LocalDateTime periodStart;
    private LocalDateTime periodEnd;
    private long totalTransactionCount;
    private BigDecimal totalCredits;
    private BigDecimal totalDebits;
    private BigDecimal netAmount;
    private List<TransactionTypeSummary> totalsByType;

}
