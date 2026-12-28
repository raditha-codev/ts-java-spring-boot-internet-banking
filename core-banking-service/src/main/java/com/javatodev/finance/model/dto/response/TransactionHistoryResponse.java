package com.javatodev.finance.model.dto.response;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TransactionHistoryResponse {
    private String accountNumber;
    private List<TransactionHistoryItem> transactions;
    private int page;
    private int size;
    private long totalElements;
    private int totalPages;
}
