package com.fraudwallet.account.domain;

public class OperationIdReusedException extends BusinessRuleException {

    public OperationIdReusedException() {
        super("OPERATION_ID_REUSED", "This operation id was already used for a different request.");
    }
}
