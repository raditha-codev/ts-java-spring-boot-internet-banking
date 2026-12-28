package com.javatodev.finance.model.dto.response;

import java.time.Instant;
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
public class StatementExportResponse {

    private String accountNumber;
    private Instant from;
    private Instant to;
    private Instant exportedAt;
    private int totalTransactions;
    private List<StatementExportEntry> entries;

}
