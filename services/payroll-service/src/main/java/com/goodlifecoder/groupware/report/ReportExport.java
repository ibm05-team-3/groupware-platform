
package com.goodlifecoder.groupware.report;

import com.goodlifecoder.groupware.report.ReportFilters.LedgerQuery;
import java.io.IOException;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 장부 조회를 재사용하고 감사 이력을 저장한 뒤 Controller에 완성된 엑셀을 건넨다. */
@Service
class ReportExport {
  private final ReportService reports;
  private final ReportRepository repository;
  private final JsonMapper json;

  ReportExport(ReportService reports, ReportRepository repository, JsonMapper json) {
    this.reports = reports;
    this.repository = repository;
    this.json = json;
  }

  /** 파일 생성이나 감사 저장이 실패하면 예외가 먼저 전달되므로 파일 응답을 만들 수 없다. */
  @Transactional(isolation = Isolation.REPEATABLE_READ)
  public byte[] ledger(UUID tenant, String subject, LedgerQuery query) {
    UUID actor;
    try {
      actor = UUID.fromString(subject);
    } catch (IllegalArgumentException | NullPointerException failure) {
      throw new AccessDeniedException("검증된 사용자 식별자가 필요합니다.");
    }
    var ledger = reports.ledger(tenant, query);
    var conditions = json.createObjectNode()
        .put("fromMonth", query.fromMonth().toString()).put("toMonth", query.toMonth().toString());
    var filter = query.filter();
    if (filter.runType() != null) conditions.put("runType", filter.runType());
    if (filter.departmentId() != null) conditions.put("departmentId", filter.departmentId());
    if (filter.employeeId() != null) conditions.put("employeeId", filter.employeeId());
    try {
      byte[] file = LedgerWorkbook.write(ledger);
      repository.recordExport(tenant, actor, json.writeValueAsString(conditions));
      return file;
    } catch (IOException | DataAccessException failure) {
      throw ReportProblem.exportFailed();
    }
  }
}
