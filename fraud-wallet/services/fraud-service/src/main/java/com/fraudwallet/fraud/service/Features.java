package com.fraudwallet.fraud.service;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The model's inputs for one transfer (schemaVersion 1). The JSON names are exactly those of
 * docs/ml/CONTRACT.md. Do not rename or reorder anything without changing the contract.
 */
public record Features(
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("amount_vs_user_avg") BigDecimal amountVsUserAvg,
        @JsonProperty("tx_count_1h") long txCount1h,
        @JsonProperty("tx_count_24h") long txCount24h,
        @JsonProperty("amount_sum_24h") BigDecimal amountSum24h,
        @JsonProperty("is_new_recipient") int isNewRecipient,
        @JsonProperty("is_first_transfer") int isFirstTransfer,
        @JsonProperty("hour_of_day") int hourOfDay,
        @JsonProperty("recipient_inbound_count_24h") long recipientInboundCount24h
) {
}
