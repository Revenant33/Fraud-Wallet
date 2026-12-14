package com.fraudwallet.transaction.web;

import java.util.List;

import org.springframework.data.domain.Page;

import com.fraudwallet.transaction.domain.Transfer;

/** One page of transfers. A small record of our own, so the JSON shape stays stable. */
public record TransferPage(
        List<TransferResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static TransferPage from(Page<Transfer> page) {
        return new TransferPage(
                page.getContent().stream().map(TransferResponse::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}