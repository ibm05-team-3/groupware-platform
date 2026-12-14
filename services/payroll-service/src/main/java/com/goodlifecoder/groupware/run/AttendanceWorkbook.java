package com.goodlifecoder.groupware.run;

import static com.goodlifecoder.groupware.run.RunData.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.web.multipart.MultipartFile;

/** 근태 엑셀을 만들고, 저장 전에 파일 구조와 숫자 셀을 모두 검증한다. */
final class AttendanceWorkbook {
  private static final int MAX_ROWS = 2000;
  private static final long MAX_FILE = 5 * 1024 * 1024;
  private static final List<String> HEADER = List.of("사번", "이름", "근무일", "근무시간", "연장", "야간", "휴일");

  private AttendanceWorkbook() {}

  /** 포함된 줄의 사번·이름과 현재 근태를 넣은 편집 가능한 한 시트 양식을 만든다. */
  static byte[] template(List<Line> lines) {
    try (var book = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
      var sheet = book.createSheet("근태");
      var header = sheet.createRow(0);
      for (int i = 0; i < HEADER.size(); i++) header.createCell(i).setCellValue(HEADER.get(i));
      int index = 1;
      for (var line : lines) {
        if (!line.included()) continue;
        var row = sheet.createRow(index++);
        row.createCell(0).setCellValue(line.person().empNo());
        row.createCell(1).setCellValue(line.person().name());
        var a = line.attendance();
        BigDecimal[] values = {a.workDays(), a.workHours(), a.overtimeHours(), a.nightHours(), a.holidayHours()};
        for (int i = 0; i < values.length; i++) {
          if (values[i] != null) row.createCell(i + 2).setCellValue(values[i].doubleValue());
        }
      }
      book.write(bytes);
      return bytes.toByteArray();
    } catch (IOException failure) {
      throw new IllegalStateException("근태 양식을 생성할 수 없습니다.");
    }
  }

  /** 첫 시트에 한해 실제 엑셀 행 번호로 오류를 모은다. 수식은 실행하지 않는다. */
  static List<Row> read(MultipartFile file) {
    String name = file == null ? null : file.getOriginalFilename();
    if (file == null || file.isEmpty() || name == null || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
      throw invalid(List.of(error(1, "file", "INVALID_FORMAT")));
    }
    if (file.getSize() > MAX_FILE) throw invalid(List.of(error(1, "file", "FILE_TOO_LARGE")));
    // POI의 압축 폭탄 보호는 기본값을 유지한다.
    try (var input = file.getInputStream(); var book = new XSSFWorkbook(input)) {
      if (book.getNumberOfSheets() == 0) throw invalid(List.of(error(1, "header", "INVALID_HEADER")));
      var sheet = book.getSheetAt(0);
      var header = sheet.getRow(0);
      if (header == null || header.getLastCellNum() != HEADER.size()) {
        throw invalid(List.of(error(1, "header", "INVALID_HEADER")));
      }
      for (int i = 0; i < HEADER.size(); i++) {
        var cell = header.getCell(i);
        if (cell == null || cell.getCellType() != CellType.STRING || !HEADER.get(i).equals(cell.getStringCellValue())) {
          throw invalid(List.of(error(1, "header", "INVALID_HEADER")));
        }
      }
      if (sheet.getLastRowNum() > MAX_ROWS) throw invalid(List.of(error(MAX_ROWS + 2, "file", "TOO_MANY_ROWS")));

      var errors = new ArrayList<RunProblem.FieldError>();
      var rows = new ArrayList<Row>();
      var seen = new HashSet<String>();
      var formatter = new DataFormatter(Locale.ROOT);
      for (int i = 1; i <= sheet.getLastRowNum(); i++) {
        var row = sheet.getRow(i);
        if (row == null || !hasInput(row)) continue;
        int number = i + 1;
        var identity = row.getCell(0);
        String empNo = !blank(identity) && (identity.getCellType() == CellType.STRING
            || identity.getCellType() == CellType.NUMERIC) ? formatter.formatCellValue(identity).strip() : "";
        if (empNo.isEmpty()) errors.add(error(number, "empNo", "REQUIRED"));
        else if (!seen.add(empNo)) errors.add(error(number, "empNo", "DUPLICATE_EMP_NO"));
        BigDecimal[] values = new BigDecimal[5];
        for (int field = 0; field < values.length; field++) {
          XSSFCell cell = row.getCell(field + 2);
          if (blank(cell)) continue;
          String key = RunValidation.ATTENDANCE_FIELDS.get(field);
          if (cell.getCellType() != CellType.NUMERIC || org.apache.poi.ss.usermodel.DateUtil.isCellDateFormatted(cell)) {
            errors.add(error(number, key, "INVALID_VALUE"));
            continue;
          }
          try {
            values[field] = new BigDecimal(cell.getRawValue());
            if (RunValidation.invalidAttendance(values[field], field)) errors.add(error(number, key, "INVALID_VALUE"));
          } catch (NumberFormatException failure) {
            errors.add(error(number, key, "INVALID_VALUE"));
          }
        }
        rows.add(new Row(number, empNo, values));
      }
      if (!errors.isEmpty()) throw invalid(errors);
      return rows;
    } catch (RunProblem failure) {
      throw failure;
    } catch (IOException | RuntimeException failure) {
      throw invalid(List.of(error(1, "file", "INVALID_FORMAT")));
    }
  }

  private static boolean hasInput(org.apache.poi.xssf.usermodel.XSSFRow row) {
    for (int i = 0; i < HEADER.size(); i++) if (i != 1 && !blank(row.getCell(i))) return true;
    return false;
  }

  private static boolean blank(XSSFCell cell) {
    return cell == null || cell.getCellType() == CellType.BLANK
        || cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank();
  }

  static RunProblem invalid(List<RunProblem.FieldError> errors) {
    var failure = RunProblem.bad("INVALID_EXCEL", "근태 엑셀의 형식과 입력값을 확인하세요.");
    failure.getBody().setProperty("errors", errors);
    return failure;
  }

  private static RunProblem.FieldError error(int row, String key, String code) {
    return new RunProblem.FieldError(row, key, code);
  }

  record Row(int number, String empNo, BigDecimal[] values) {
    boolean hasValues() { return java.util.Arrays.stream(values).anyMatch(java.util.Objects::nonNull); }

    Attendance merge(Attendance a) {
      return new Attendance(orOld(0, a.workDays()), orOld(1, a.workHours()), orOld(2, a.overtimeHours()),
          orOld(3, a.nightHours()), orOld(4, a.holidayHours()));
    }

    private BigDecimal orOld(int index, BigDecimal old) {
      return values[index] == null ? old : values[index];
    }
  }
}
