package com.fraudwallet.fraud.service;

/** The model-service could not give a score right now (down, slow, or an unusable answer). Try again later. */
public class ModelUnavailableException extends RuntimeException {

    public ModelUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
