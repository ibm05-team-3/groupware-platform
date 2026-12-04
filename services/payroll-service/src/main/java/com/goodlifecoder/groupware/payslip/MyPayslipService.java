package com.goodlifecoder.groupware.payslip;

import static com.goodlifecoder.groupware.payslip.PayslipData.*;

import com.goodlifecoder.groupware.employee.EmployeeQueryPort;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** 토큰 사용자와 HR 직원 연결에서 직접 직원 ID를 확인하고 공개된 본인 명세서만 조회한다. */
@Service
class MyPayslipService {
  private final EmployeeQueryPort employees;
  private final PayslipRepository repository;
  private final JsonMapper json;
  private final TransactionTemplate transactions;

  MyPayslipService(EmployeeQueryPort employees, PayslipRepository repository, JsonMapper json,
      PlatformTransactionManager manager) {
    this.employees = employees;
    this.repository = repository;
    this.json = json;
    this.transactions = new TransactionTemplate(manager);
  }

  /** 직원 연결을 확인한 뒤 공개 상태만 읽는다. 목록을 조회해도 열람 시각은 기록하지 않는다. */
  public MyList list(UUID tenant, String subject, Integer year) {
    if (year != null && (year < 1 || year > 9999)) throw PayslipProblem.invalid("year", "INVALID_VALUE");
    return repository.mine(tenant, employee(tenant, subject), year);
  }

  /** 최초 열람은 교부 확인 근거다. 본인 공개 명세서의 첫 시각만 DB에 기록하고 본문은 그대로 읽는다. */
  public Detail open(UUID tenant, String subject, long slip) {
    long employee = employee(tenant, subject);
    return transactions.execute(tx -> {
      var value = repository.open(tenant, employee, slip);
      return new Detail(value.id(), json.readValue(value.json(), Snapshot.class));
    });
  }

  private long employee(UUID tenant, String subject) {
    return employees.findMe(tenant, subject).orElseThrow(() -> new PayslipProblem(HttpStatus.NOT_FOUND,
        "MY_EMPLOYEE_NOT_LINKED", "내 계정에 연결된 직원 정보를 찾을 수 없습니다.")).id();
  }
}
