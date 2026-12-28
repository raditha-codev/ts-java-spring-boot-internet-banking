package com.javatodev.finance.model.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;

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
public class AccountBalanceAsOfResponse {

    private String accountNumber;
    private LocalDateTime asOf;
    private BigDecimal balanceAsOf;
    private BigDecimal currentBalance;
    private int reversedTransactionCount;

}
