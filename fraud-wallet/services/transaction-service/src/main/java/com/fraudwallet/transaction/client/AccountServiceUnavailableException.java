package com.fraudwallet.transaction.client;

/**
 * We do NOT know what happened: the call timed out, the connection failed, the service answered
 * 5xx, or the circuit breaker refused to try. The money may or may not have moved. This is the
 * only kind of failure that is retried, and it is safe to retry because every call carries an
 * operation id that account-service de-duplicates.
 */
public class AccountServiceUnavailableException extends RuntimeException {

    public AccountServiceUnavailableException(String message) {
        super(message);
    }

    public AccountServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
