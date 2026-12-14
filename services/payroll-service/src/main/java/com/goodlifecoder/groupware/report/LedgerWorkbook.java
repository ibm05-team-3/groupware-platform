
package com.goodlifecoder.groupware.report;

import com.goodlifecoder.groupware.report.ReportData.Ledger;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** 급여 조회의 장부 응답으로 다운로드용 급여대장과 부서 소계 시트를 만든다. */
final class LedgerWorkbook {
  private LedgerWorkbook() {}

  /** 셀에 표시하는 급여 원문을 로그에 기록하지 않는다. */
  static byte[] write(Ledger ledger) throws IOException {
    try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
      var ledgerSheet = workbook.createSheet("급여대장");
      var departmentSheet = workbook.createSheet("부서별 소계");
      var money = workbook.createCellStyle();
      money.setDataFormat(workbook.createDataFormat().getFormat("#,##0"));

      // 1) 동적 항목을 색인으로 연결해 값이 있는 셀만 만들고, 마지막 줄의 항목 합계도 낸다.
      header(ledgerSheet.createRow(0), List.of("귀속월", "정산", "사번", "이름", "부서"));
      var headings = ledgerSheet.getRow(0);
      var columns = new HashMap<Long, Integer>();
      int col = 5;
      for (var element : ledger.elements()) {
        columns.put(element.elementId(), col);
        text(headings, col++, element.name());
      }
      int totalColumn = col;
      text(headings, col++, "지급 합계");
      text(headings, col++, "공제 합계");
      text(headings, col, "실지급");

      var amountTotals = new HashMap<Integer, BigDecimal>();
      int index = 1;
      for (var line : ledger.rows()) {
        var row = ledgerSheet.createRow(index++);
        text(row, 0, line.payMonth().toString());
        text(row, 1, line.runName());
        text(row, 2, line.empNo());
        text(row, 3, line.employeeName());
        text(row, 4, line.departmentName());
        line.amounts().forEach((id, amount) -> {
          int column = columns.get(id);
          var value = BigDecimal.valueOf(amount);
          number(row, column, value, money);
          amountTotals.merge(column, value, BigDecimal::add);
        });
        number(row, totalColumn, BigDecimal.valueOf(line.totalPayment()), money);
        number(row, totalColumn + 1, BigDecimal.valueOf(line.totalDeduction()), money);
        number(row, totalColumn + 2, BigDecimal.valueOf(line.totalNet()), money);
      }
      var totalRow = ledgerSheet.createRow(index);
      text(totalRow, 0, "합계");
      amountTotals.forEach((column, total) -> number(totalRow, column, total, money));
      number(totalRow, totalColumn, ledger.total().totalPayment(), money);
      number(totalRow, totalColumn + 1, ledger.total().totalDeduction(), money);
      number(totalRow, totalColumn + 2, ledger.total().totalNet(), money);

      // 2) 부서 시트에서는 같은 조건을 적용한 SQL 소계를 그대로 사용한다.
      header(departmentSheet.createRow(0), List.of("부서", "인원", "지급", "공제", "실지급"));
      index = 1;
      for (var subtotal : ledger.departmentSubtotals()) {
        var row = departmentSheet.createRow(index++);
        text(row, 0, subtotal.departmentName());
        number(row, 1, BigDecimal.valueOf(subtotal.headcount()), money);
        number(row, 2, subtotal.totalPayment(), money);
        number(row, 3, subtotal.totalDeduction(), money);
        number(row, 4, subtotal.totalNet(), money);
      }
      workbook.write(output);
      return output.toByteArray();
    }
  }

  private static void header(XSSFRow row, List<String> labels) {
    for (int index = 0; index < labels.size(); index++) text(row, index, labels.get(index));
  }

  private static void text(XSSFRow row, int column, String value) {
    if (value == null) return;
    String safe = !value.isEmpty() && "=+-@".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
    row.createCell(column, CellType.STRING).setCellValue(safe);
  }

  /** XLSX 숫자 셀의 원 단위 값을 십진 문자열로 기록해 자바 부동소수 변환을 피한다. */
  private static void number(XSSFRow row, int column, BigDecimal value, CellStyle style) {
    var cell = row.createCell(column, CellType.NUMERIC);
    cell.getCTCell().setV(value.toPlainString());
    cell.setCellStyle(style);
  }
}
