package com.goodlifecoder.groupware.run;

import com.goodlifecoder.groupware.attendance.AttendanceQueryPort;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * [클래스] RunAttendanceImport — RunController → 정산 기간·포함 직원 조회 → 근태 포트 → RunEdits 저장.
 * 근태 HTTP 호출은 정산 행 잠금과 저장 트랜잭션 전에 끝낸다.
 */
@Service
class RunAttendanceImport {
  private final RunRepository repository;
  private final AttendanceQueryPort attendance;
  private final RunEdits edits;

  RunAttendanceImport(RunRepository repository, AttendanceQueryPort attendance, RunEdits edits) {
    this.repository = repository;
    this.attendance = attendance;
    this.edits = edits;
  }

  /** 토큰 회사의 정산 ID → 외부 합계 → 반영·제외·누락 결과. 조회 실패 시 저장을 시작하지 않는다. */
  RunEdits.Imported importAttendance(UUID tenant, long id) {
    // 1) 잠금 없이 정산 버전과 포함 직원을 읽고, 지원하지 않는 단계는 HTTP 호출 전에 거절한다.
    var run = repository.find(tenant, id, false);
    RunValidation.attendanceImport(run);
    var employees = repository.lines(tenant, id).stream().filter(RunData.Line::included)
        .map(RunData.Line::employeeId).toList();
    // 2) 포함 직원이 없으면 외부 호출을 생략한다. 저장 쪽에서 현재 버전과 제외 수를 확인한다.
    var summaries = employees.isEmpty() ? Map.<Long, AttendanceQueryPort.Summary>of()
        : attendance.periodSummaries(run.from(), run.to(), employees);
    return edits.applyAttendanceImport(tenant, id, run.version(), summaries);
  }
}
