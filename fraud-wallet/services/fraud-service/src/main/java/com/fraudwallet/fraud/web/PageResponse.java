package com.fraudwallet.fraud.web;

import java.util.List;

import org.springframework.data.domain.Page;

/** One page of a list, in the same shape for every paginated endpoint of the platform. */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
