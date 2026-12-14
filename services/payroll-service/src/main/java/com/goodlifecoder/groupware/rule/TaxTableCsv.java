package com.goodlifecoder.groupware.rule;

import com.goodlifecoder.groupware.rule.RuleSnapshot.TaxRow;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpStatus;

/** 본사 업로드의 UTF-8 수치 CSV를 줄별로 검증하여 삽입할 세액표 행을 돌려준다. */
final class TaxTableCsv {
  private TaxTableCsv() {}

  /** 첫 행의 헤더를 허용한다. DB 접근 전에 전 행을 검사해 정확한 실제 줄 번호를 반환한다. */
  static List<TaxRow> parse(InputStream input) throws IOException {
    var rows = new ArrayList<TaxRow>();
    int number = 0;
    try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()))) {
      String line;
      while ((line = reader.readLine()) != null) {
        number++;
        if (number == 1 && line.startsWith("\uFEFF")) line = line.substring(1);
        if (line.isBlank()) continue;
        String[] cells = Arrays.stream(line.split(",", -1)).map(TaxTableCsv::cell).toArray(String[]::new);
        if (number == 1 && !cells[0].matches("[+-]?[0-9]+")) continue;
        if (cells.length != 13) throw invalid(number, "열은 13개여야 합니다.");
        int from = integer(cells[0], number);
        int to = integer(cells[1], number);
        if (to <= from) throw invalid(number, "미만 값은 이상 값보다 커야 합니다.");

        var taxes = new ArrayList<Integer>(11);
        for (int i = 2; i < cells.length; i++) {
          int value = cells[i].isEmpty() || "-".equals(cells[i]) ? 0 : integer(cells[i], number);
          if (!taxes.isEmpty() && value > taxes.getLast()) {
            throw invalid(number, "가족 수가 늘면 세액이 늘어날 수 없습니다.");
          }
          taxes.add(value);
        }
        if (!rows.isEmpty()) {
          var previous = rows.getLast();
          boolean anchor = from == 10_000 && to == 10_001 && previous.salaryTo() <= from;
          if (previous.salaryFrom() >= 10_000 || (previous.salaryTo() != from && !anchor)) {
            throw invalid(number, "앞 행의 미만 값과 이어지지 않는 구간입니다.");
          }
        }
        rows.add(new TaxRow(from, to, taxes));
      }
    } catch (java.nio.charset.CharacterCodingException failure) {
      throw invalid(number + 1, "UTF-8 파일로 저장해 주세요.");
    }
    if (rows.isEmpty()) throw invalid(Math.max(1, number), "세액표 데이터가 없습니다.");
    return rows;
  }

  /** 수치 전용 CSV의 기본 인용부호와 필드 밖 공백을 제거한다. */
  private static String cell(String value) {
    String trimmed = value.strip();
    return trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")
        ? trimmed.substring(1, trimmed.length() - 1).strip() : trimmed;
  }

  private static int integer(String value, int line) {
    try {
      int parsed = Integer.parseInt(value);
      if (parsed >= 0) return parsed;
    } catch (NumberFormatException ignored) {
      // 셀 원문은 오류 응답에 포함하지 않는다.
    }
    throw invalid(line, "0 이상의 정수를 입력하세요.");
  }

  static RuleProblem invalid(int line, String reason) {
    var failure = new RuleProblem(HttpStatus.BAD_REQUEST, "INVALID_CSV", "간이세액표 CSV를 확인하세요.");
    failure.getBody().setProperty("line", line);
    failure.getBody().setProperty("reason", reason);
    return failure;
  }
}
