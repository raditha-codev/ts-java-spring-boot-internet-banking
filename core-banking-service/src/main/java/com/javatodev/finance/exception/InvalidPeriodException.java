package com.javatodev.finance.exception;

public class InvalidPeriodException extends SimpleBankingGlobalException {
    public InvalidPeriodException(String message) {
        super(GlobalErrorCode.INVALID_PERIOD, message);
    }
}
