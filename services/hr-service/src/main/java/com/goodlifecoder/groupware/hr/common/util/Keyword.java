package com.goodlifecoder.groupware.hr.common.util;

import java.util.Locale;

/**
 * 조회 조건 "코드/명" 검색. 기준정보는 회사당 수십~수백 건이라
 * DB LIKE 대신 테넌트 데이터를 읽은 뒤 메모리에서 거른다.
 */
public final class Keyword {

    private Keyword() {
    }

    /** keyword 가 비어 있으면 항상 true. 아니면 targets 중 하나라도 포함하면 true (대소문자 무시) */
    public static boolean matches(String keyword, String... targets) {
        if (keyword == null || keyword.isBlank()) {
            return true;
        }
        String needle = keyword.trim().toLowerCase(Locale.ROOT);
        for (String target : targets) {
            if (target != null && target.toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
