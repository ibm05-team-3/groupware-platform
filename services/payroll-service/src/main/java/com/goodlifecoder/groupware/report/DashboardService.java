
package com.goodlifecoder.groupware.report;

import static com.goodlifecoder.groupware.report.DashboardData.*;

import com.goodlifecoder.groupware.assignment.AssignmentService;
import com.goodlifecoder.groupware.common.PayrollChangeRate;
import com.goodlifecoder.groupware.employee.EmployeeQueryPort;
import com.goodlifecoder.groupware.report.ConfirmedPayroll.MonthTotals;
import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.security.concurrent.DelegatingSecurityContextCallable;
import org.springframework.stereotype.Service;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.client.RestClientException;

/** SQL 지표와 HR 배정 할 일을 합쳐 Controller에 전달한다. HR 장애가 SQL 결과를 막지 않는다. */
@Service
class DashboardService {
  private final DashboardRepository repository;
  private final AssignmentService assignments;
  private final EmployeeQueryPort employees;
  private final ExecutorService hrRequests = Executors.newVirtualThreadPerTaskExecutor();

  DashboardService(DashboardRepository repository, AssignmentService assignments, EmployeeQueryPort employees) {
    this.repository = repository;
    this.assignments = assignments;
    this.employees = employees;
  }

  /** 조회월까지 12개월을 채우고, 현재 할 일의 HR 부분은 정산 SQL 트랜잭션이 끝난 후 계산한다. */
  Dashboard read(UUID tenant, YearMonth month) {
    var months = ConfirmedPayroll.Scope.months(month.minusMonths(11), 12);
    var db = repository.read(tenant, month, months);
    var current = db.monthly().get(month);
    var previous = db.monthly().get(month.minusMonths(1));
    var kpi = kpi(current, previous);
    var trend = months.stream().map(value -> new Trend(value, laborCost(db.monthly().get(value)))).toList();
    var departments = db.departments().stream().map(department -> {
      var cost = department.totals().totalPayment();
      var total = kpi.totalLaborCost();
      var ratio = total == null || total.signum() == 0 ? null : cost.movePointRight(2).divide(total, 1, RoundingMode.HALF_UP);
      return new DepartmentCost(department.departmentName(), cost, ratio);
    }).sorted(Comparator.comparing(DepartmentCost::totalLaborCost).reversed()
        .thenComparing(DepartmentCost::departmentName)).toList();

    var ids = employeeIdsWithinLimit(tenant);
    Todo todo;
    if (ids == null) {
      todo = new Todo(null, null, db.openRuns(), List.of("HR_UNAVAILABLE"));
    } else {
      var statuses = assignments.countCurrentStatuses(tenant, ids);
      todo = new Todo(statuses.unassigned(), statuses.missingInfo(), db.openRuns(), List.of());
    }
    return new Dashboard(month, db.currentRun(), kpi, trend, departments, todo);
  }

  private Kpi kpi(MonthTotals current, MonthTotals previous) {
    if (current == null) return new Kpi(null, null, null, null);
    var cost = laborCost(current);
    long count = current.distinctEmployees();
    var average = count == 0 ? null : cost.divide(BigDecimal.valueOf(count), 0, RoundingMode.DOWN);
    return new Kpi(cost, count, average, PayrollChangeRate.between(cost, laborCost(previous)));
  }

  private BigDecimal laborCost(MonthTotals totals) {
    return totals == null ? null : totals.totals().totalPayment();
  }

  /** 여러 HR 페이지에 총 3초를 적용한다. 작업 스레드에도 기존 사용자 인증을 전달한다. */
  private List<Long> employeeIdsWithinLimit(UUID tenant) {
    var result = hrRequests.submit(new DelegatingSecurityContextCallable<>(() -> employeeIds(tenant)));
    try {
      return result.get(3, TimeUnit.SECONDS);
    } catch (TimeoutException failure) {
      result.cancel(true);
      return null;
    } catch (InterruptedException failure) {
      result.cancel(true);
      Thread.currentThread().interrupt();
      return null;
    } catch (ExecutionException failure) {
      if (failure.getCause() instanceof ErrorResponseException || failure.getCause() instanceof RestClientException) {
        return null;
      }
      throw new IllegalStateException("대시보드 직원 조회에 실패했습니다.", failure.getCause());
    }
  }

  private List<Long> employeeIds(UUID tenant) {
    var ids = new LinkedHashSet<Long>();
    var filter = new EmployeeQueryPort.Filter(null, null, null);
    int page = 0;
    EmployeeQueryPort.Page result;
    do {
      result = employees.list(tenant, filter, page++, EmployeeQueryPort.MAX_REQUEST_SIZE);
      for (var employee : result.content()) {
        if ("ACTIVE".equals(employee.status()) || "ON_LEAVE".equals(employee.status())) ids.add(employee.id());
      }
    } while (page < result.totalPages() && !Thread.currentThread().isInterrupted());
    return List.copyOf(ids);
  }

  @PreDestroy
  void stopHrRequests() {
    hrRequests.shutdownNow();
  }
}
