package com.goodlifecoder.groupware.hr.common.dto;

import jakarta.validation.Valid;

import java.util.List;

/**
 * 그리드 일괄 저장 요청 (화면: 행추가·수정·행삭제 후 [저장] 한 번).
 *
 *  rows       추가(id 없음) 또는 수정(id 있음)된 행만 보낸다
 *  deletedIds 행삭제한 기존 행의 ID. 삭제는 물리삭제 (2026-11-24 사용자 결정)
 *
 * 한 트랜잭션에서 처리하므로 한 행이라도 규칙에 걸리면 전체가 저장되지 않는다
 * (화면의 일부 행만 저장되어 사용자가 헷갈리는 일을 막음).
 */
public record BatchSaveRequest<T>(
        List<@Valid T> rows,
        List<Long> deletedIds
) {
    public List<T> rowsOrEmpty() {
        return rows == null ? List.of() : rows;
    }

    public List<Long> deletedIdsOrEmpty() {
        return deletedIds == null ? List.of() : deletedIds;
    }
}
