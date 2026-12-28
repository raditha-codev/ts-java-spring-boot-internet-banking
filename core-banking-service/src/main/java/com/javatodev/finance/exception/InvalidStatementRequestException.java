package com.javatodev.finance.exception;

public class InvalidStatementRequestException extends SimpleBankingGlobalException {

    public InvalidStatementRequestException(String message) {
        super(GlobalErrorCode.INVALID_STATEMENT_REQUEST, message);
    }

}
