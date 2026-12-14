package com.goodlifecoder.groupware.hr.common.dto;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * 목록 페이지 응답 (공통 응답 래퍼가 아니라 페이징이 필요한 목록 전용).
 * Spring Data 의 Page 를 그대로 JSON 으로 내보내면 내부 구조가 노출되고 버전마다 형식이 바뀔 수 있어서
 * 화면에 필요한 값만 담는다.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
