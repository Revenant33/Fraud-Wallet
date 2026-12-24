package com.fraudwallet.transaction.client;

/** An event could not be delivered to fraud-service. */
public class EventDeliveryException extends RuntimeException {

    private final boolean rejected;

    /**
     * @param rejected true if fraud-service understood the event and refused it for good (a 4xx):
     *                 sending it again will not help. false means "try again later".
     */
    public EventDeliveryException(String message, boolean rejected, Throwable cause) {
        super(message, cause);
        this.rejected = rejected;
    }

    public boolean isRejected() {
        return rejected;
    }
}
