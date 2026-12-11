package com.aiman.ingat_lah.common;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * One page of results, as it appears in {@code ResponseUtil.data}. Our own record, not Spring's {@code Page}, so the
 * JSON shape is ours and does not change with a library upgrade.
 *
 * @param page the page number, starting at 0
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(
                page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
