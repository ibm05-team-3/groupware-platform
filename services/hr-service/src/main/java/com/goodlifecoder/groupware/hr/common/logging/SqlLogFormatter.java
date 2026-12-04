package com.goodlifecoder.groupware.hr.common.logging;

import com.p6spy.engine.spy.appender.MessageFormattingStrategy;
import org.hibernate.engine.jdbc.internal.FormatStyle;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * p6spy 로그 한 줄 모양: 실행 시간 + ? 자리에 실제 값이 들어간 SQL 을 줄바꿈 정리해서 출력.
 * src/main/resources/spy.properties 의 logMessageFormat 으로 지정한다.
 */
public class SqlLogFormatter implements MessageFormattingStrategy {

    /** Hibernate 가 붙이는 테이블 별칭 (d1_0, e1_0, ea1_1 …). "별칭." 으로 쓰인 것만 별칭으로 본다 */
    private static final Pattern HIBERNATE_ALIAS = Pattern.compile("\\b([a-z][a-z0-9]*?\\d+_\\d+)\\.");

    @Override
    public String formatMessage(int connectionId, String now, long elapsed, String category,
                                String prepared, String sql, String url) {
        if (sql == null || sql.isBlank()) {
            return "";
        }
        return elapsed + "ms" + FormatStyle.BASIC.getFormatter().format(renameAliases(sql));
    }

    /**
     * 로그를 읽기 쉽게 별칭을 처음 나온 순서대로 a, b, c … 로 바꾼다 (로그 표시만 바뀌고 DB 로 가는 SQL 은 그대로).
     * Hibernate 는 별칭 이름을 바꾸는 설정이 없어서 여기서 바꾼다.
     */
    static String renameAliases(String sql) {
        // '...' 안(바인딩된 값)은 건드리지 않는다: 작은따옴표로 나눈 조각 중 짝수 번째만 SQL 본문
        String[] parts = sql.split("'", -1);
        Map<String, String> names = new LinkedHashMap<>();
        for (int i = 0; i < parts.length; i += 2) {
            Matcher m = HIBERNATE_ALIAS.matcher(parts[i]);
            while (m.find()) {
                names.computeIfAbsent(m.group(1), k -> letters(names.size()));
            }
        }
        for (int i = 0; i < parts.length; i += 2) {
            for (Map.Entry<String, String> e : names.entrySet()) {
                parts[i] = parts[i].replaceAll("\\b" + Pattern.quote(e.getKey()) + "\\b", e.getValue());
            }
        }
        return String.join("'", parts);
    }

    /** 0 → a, 25 → z, 26 → aa … */
    private static String letters(int index) {
        StringBuilder sb = new StringBuilder();
        for (int i = index; i >= 0; i = i / 26 - 1) {
            sb.insert(0, (char) ('a' + i % 26));
        }
        return sb.toString();
    }
}
