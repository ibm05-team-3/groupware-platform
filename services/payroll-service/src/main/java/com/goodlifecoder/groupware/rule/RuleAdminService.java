package com.goodlifecoder.groupware.rule;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceRate;
import com.goodlifecoder.groupware.rule.RuleSnapshot.InsuranceType;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** 본사 운영자가 모든 회사의 공통 기준표를 시행일·기간 단위로 등록한다. */
@Service
public class RuleAdminService {
  private static final long MAX_BASE = 999_999_999_999_999L;
  private final RuleRepository repository;

  public RuleAdminService(RuleRepository repository) {
    this.repository = repository;
  }

  /** CSV 전체 검증 → 시행일 중복 검사 → 모두 삽입. 초과 식 미등록 시행분은 경고를 반환한다. */
  @Transactional
  public UploadResult upload(LocalDate date, MultipartFile file) {
    if (date == null) throw RuleProblem.invalid(List.of(new RuleProblem.FieldError("effectiveDate", "REQUIRED")));
    try {
      var rows = TaxTableCsv.parse(file.getInputStream());
      if (repository.taxDateExistsForWrite(date)) throw taxTableExists();
      repository.insertTaxRows(date, rows);
      var warnings = TaxBracketFormulas.describe(date).isEmpty()
          ? List.of("해당 시행일의 10,000천원 초과 계산식이 등록되지 않았습니다.") : List.<String>of();
      return new UploadResult(date, rows.size(), warnings);
    } catch (IOException failure) {
      throw TaxTableCsv.invalid(1, "CSV 파일을 읽을 수 없습니다.");
    } catch (DuplicateKeyException conflict) {
      throw taxTableExists();
    }
  }

  /** 변경을 적용한 최종 보험 기간을 검사한 다음 각 행을 원자적으로 저장한다. */
  @Transactional
  public BatchResult saveRates(RateBatch batch) {
    var changes = parseRates(batch);

    // 1) 테이블 쓰기를 직렬화해 다른 요청의 신규 기간도 검사 이후 끼어들 수 없게 한다.
    var original = new HashMap<Long, InsuranceRate>();
    repository.lockInsuranceRates().forEach(rate -> original.put(rate.id(), rate));
    validateFinalRates(original, changes);

    // 2) 삭제와 보험·시작일 키 이동을 먼저 처리한다. 이동한 행은 원래 ID·생성 시각을 이어받는다.
    var moved = new HashMap<Long, OffsetDateTime>();
    int deleted = 0;
    int created = 0;
    int updated = 0;
    try {
      for (var change : changes) {
        if ("D".equals(change.action())) {
          repository.removeInsuranceRate(change.id());
          deleted++;
        } else if ("U".equals(change.action()) && !key(original.get(change.id())).equals(key(change.rate()))) {
          moved.put(change.id(), repository.removeInsuranceRate(change.id()));
        }
      }
      // 3) 키가 비워진 뒤 변경과 신규 행을 써 배치 내 키 교환도 최종 상태에 맞게 반영한다.
      for (var change : changes) {
        if ("C".equals(change.action())) {
          repository.insertInsuranceRate(change.rate(), null);
          created++;
        } else if ("U".equals(change.action())) {
          if (moved.containsKey(change.id())) repository.insertInsuranceRate(change.rate(), moved.get(change.id()));
          else repository.updateInsuranceRate(change.rate());
          updated++;
        }
      }
    } catch (DuplicateKeyException conflict) {
      throw duplicateRate();
    }
    return new BatchResult(created, updated, deleted);
  }

  /** 배치의 각 행의 타입·금액·기간을 확인하고 화면의 행 인덱스로 오류를 반환한다. */
  private List<RateChange> parseRates(RateBatch batch) {
    if (batch.rows() == null) {
      throw RuleProblem.invalid(List.of(new RuleProblem.FieldError("rows", "REQUIRED")));
    }
    var changes = new ArrayList<RateChange>();
    var errors = new ArrayList<RateError>();
    var ids = new HashSet<Long>();
    for (int i = 0; i < batch.rows().size(); i++) {
      var row = batch.rows().get(i);
      if (row == null || row.rowStatus() == null || !Set.of("C", "U", "D").contains(row.rowStatus())) {
        errors.add(new RateError(i, "rowStatus", "INVALID_VALUE"));
        continue;
      }
      if (!"C".equals(row.rowStatus())) {
        if (row.id() == null) errors.add(new RateError(i, "id", "REQUIRED"));
        else if (row.id() <= 0 || !ids.add(row.id())) errors.add(new RateError(i, "id", "INVALID_VALUE"));
      }
      if ("D".equals(row.rowStatus())) {
        changes.add(new RateChange(i, row.rowStatus(), row.id(), null));
        continue;
      }
      InsuranceType type = null;
      if (row.insuranceType() == null) errors.add(new RateError(i, "insuranceType", "REQUIRED"));
      else {
        try {
          type = InsuranceType.valueOf(row.insuranceType());
        } catch (IllegalArgumentException exception) {
          errors.add(new RateError(i, "insuranceType", "INVALID_VALUE"));
        }
      }
      if (row.startDate() == null) errors.add(new RateError(i, "startDate", "REQUIRED"));
      else if (row.endDate() != null && row.endDate().isBefore(row.startDate())) {
        errors.add(new RateError(i, "endDate", "INVALID_VALUE"));
      }
      validateRate(i, "employeeRate", row.employeeRate(), errors);
      validateRate(i, "employerRate", row.employerRate(), errors);
      if (row.baseMin() != null && (row.baseMin() < 0 || row.baseMin() > MAX_BASE)) {
        errors.add(new RateError(i, "baseMin", "INVALID_VALUE"));
      }
      if (row.baseMax() != null && (row.baseMax() < 0 || row.baseMax() > MAX_BASE
          || (row.baseMin() != null && row.baseMax() < row.baseMin()))) {
        errors.add(new RateError(i, "baseMax", "INVALID_VALUE"));
      }
      if (row.remark() != null && (row.remark().codePointCount(0, row.remark().length()) > 500
          || row.remark().indexOf(0) >= 0)) {
        errors.add(new RateError(i, "remark", "INVALID_VALUE"));
      }
      var rate = new InsuranceRate(row.id(), type, row.startDate(), row.endDate(), row.employeeRate(),
          row.employerRate(), row.baseMin(), row.baseMax(), row.remark());
      changes.add(new RateChange(i, row.rowStatus(), row.id(), rate));
    }
    if (!errors.isEmpty()) throw rateErrors(errors);
    return changes;
  }

  private void validateRate(int index, String field, BigDecimal number, List<RateError> errors) {
    if (number == null) {
      errors.add(new RateError(index, field, "REQUIRED"));
      return;
    }
    var normalized = number.stripTrailingZeros();
    if (normalized.signum() < 0 || normalized.scale() > 5
        || (long) normalized.precision() - normalized.scale() > 3) {
      errors.add(new RateError(index, field, "INVALID_VALUE"));
    }
  }

  /** DB 변경 전 전체 기간을 모의 반영하고 키 중복과 종료일을 포함한 기간 겹침을 확인한다. */
  private void validateFinalRates(Map<Long, InsuranceRate> original, List<RateChange> changes) {
    var remaining = new HashMap<>(original);
    var finalRows = new ArrayList<RateChange>();
    for (var change : changes) {
      if (!"C".equals(change.action()) && remaining.remove(change.id()) == null) {
        throw new RuleProblem(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "요율을 찾을 수 없습니다.");
      }
      if (!"D".equals(change.action())) finalRows.add(change);
    }
    remaining.values().forEach(rate -> finalRows.add(new RateChange(null, null, rate.id(), rate)));
    var keys = new HashSet<RateKey>();
    for (var row : finalRows) {
      if (!keys.add(key(row.rate()))) throw duplicateRate();
    }
    finalRows.sort(Comparator.comparing((RateChange row) -> row.rate().insuranceType())
        .thenComparing(row -> row.rate().startDate()));
    for (int i = 1; i < finalRows.size(); i++) {
      var previous = finalRows.get(i - 1);
      var current = finalRows.get(i);
      if (previous.rate().insuranceType() == current.rate().insuranceType()
          && (previous.rate().endDate() == null || !previous.rate().endDate().isBefore(current.rate().startDate()))) {
        Integer index = current.index() != null ? current.index() : previous.index();
        throw rateErrors(List.of(new RateError(index, "startDate", "PERIOD_OVERLAP")));
      }
    }
  }

  private RateKey key(InsuranceRate rate) {
    return new RateKey(rate.insuranceType(), rate.startDate());
  }

  private RuleProblem rateErrors(List<RateError> errors) {
    var problem = new RuleProblem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "보험 요율 입력값을 확인하세요.");
    problem.getBody().setProperty("errors", errors);
    return problem;
  }

  private RuleProblem taxTableExists() {
    return new RuleProblem(HttpStatus.CONFLICT, "TAX_TABLE_EXISTS", "같은 시행일의 간이세액표가 이미 있습니다.");
  }

  private RuleProblem duplicateRate() {
    return new RuleProblem(HttpStatus.CONFLICT, "DUPLICATE_RATE", "같은 보험과 시작일의 요율이 이미 있습니다.");
  }

  record RateError(Integer rowIndex, String field, String code) {}
  private record RateKey(InsuranceType type, LocalDate from) {}
  private record RateChange(Integer index, String action, Long id, InsuranceRate rate) {}

  public record UploadResult(LocalDate effectiveDate, int rows, List<String> warnings) {}
  public record BatchResult(int created, int updated, int deleted) {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record RateBatch(List<RateInput> rows) {}

  /** 본사 단일 운영자 전제의 전량 폼. 수정·삭제 키는 버전 없는 요율 ID다. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record RateInput(String rowStatus, Long id, String insuranceType, LocalDate startDate,
      LocalDate endDate, BigDecimal employeeRate, BigDecimal employerRate, Long baseMin, Long baseMax, String remark) {}
}
