package com.goodlifecoder.groupware.approval.dto.document;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * 결재함 목록 조회용 표준 페이지네이션 응답 DTO.
 * Spring Data Page 객체를 직접 직렬화하지 않고 필요한 필드만 고정 스키마로 반환한다.
 */
public record ApprovalPageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last
) {
    /** Spring Data Page를 표준 응답 DTO로 변환한다. */
    public static <T> ApprovalPageResponse<T> from(Page<T> page) {
        return new ApprovalPageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                page.isFirst(),
                page.isLast()
        );
    }
}