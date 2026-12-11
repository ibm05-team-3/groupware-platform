package com.goodlifecoder.groupware.common.client.hr;

import com.goodlifecoder.groupware.common.client.hr.HrEmployeeApi.HrEmployee;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * hr-service 연동 직원 조회 구현체.
 * 호출자의 Bearer 토큰을 그대로 전달하므로 테넌트 경계는 hr-service 가 토큰의 tenant_id 로 지킨다.
 */
@Component
@RequiredArgsConstructor
public class HrEmployeeDirectoryClient implements EmployeeDirectoryClient {

    /** hr-service 직원 찾기의 한 쪽 최대 크기 */
    static final int PAGE_SIZE = 200;

    private final HrEmployeeApi hrApi;

    @Override
    public EmployeeInfo getMe(Principal principal) {
        try {
            HrEmployee me = hrApi.me(principal.rawBearerToken());
            if (me == null || me.id() == null || me.name() == null) {
                throw notLinked();
            }
            return toInfo(me);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw notLinked();
            }
            throw translate(ex);
        } catch (ResourceAccessException ex) {
            throw translate(ex);
        }
    }

    @Override
    public Map<Long, EmployeeInfo> getByIds(Principal principal, Collection<Long> employeeIds) {
        Map<Long, EmployeeInfo> result = new LinkedHashMap<>();
        if (employeeIds == null || employeeIds.isEmpty()) {
            return result;
        }
        Set<Long> remaining = new HashSet<>(employeeIds);
        try {
            int page = 0;
            int totalPages;
            // 필요한 직원을 모두 찾으면 멈춘다. 퇴사자·없는 id 가 있으면 마지막 쪽까지 읽는다.
            do {
                HrEmployeeApi.HrEmployeePage found = hrApi.directory(principal.rawBearerToken(), page, PAGE_SIZE);
                if (found == null || found.content() == null) {
                    break;
                }
                for (HrEmployee employee : found.content()) {
                    if (employee.name() != null && remaining.remove(employee.id())) {
                        result.put(employee.id(), toInfo(employee));
                    }
                }
                totalPages = found.totalPages();
                page++;
            } while (!remaining.isEmpty() && page < totalPages);
        } catch (RestClientResponseException | ResourceAccessException ex) {
            throw translate(ex);
        }
        return result;
    }

    private static EmployeeInfo toInfo(HrEmployee e) {
        return new EmployeeInfo(e.id(), e.name(), e.departmentName(), e.positionName());
    }

    private static ApiException notLinked() {
        return ApiException.notFound("EMPLOYEE_NOT_LINKED", "계정에 연결된 직원 정보가 없습니다.");
    }

    /** hr-service 호출 실패를 화면이 구분할 수 있는 ApiException 으로 바꾼다. */
    private static ApiException translate(RuntimeException ex) {
        if (ex instanceof RestClientResponseException response) {
            int status = response.getStatusCode().value();
            if (status == HttpStatus.UNAUTHORIZED.value()) {
                return new ApiException(HttpStatus.UNAUTHORIZED, "HR_UNAUTHORIZED", "로그인이 만료되었습니다. 다시 로그인해 주세요.");
            }
            if (status == HttpStatus.FORBIDDEN.value()) {
                return ApiException.forbidden("HR_FORBIDDEN", "직원 정보를 조회할 권한이 없습니다. 관리자에게 문의해 주세요.");
            }
        }
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "HR_UNAVAILABLE",
                "인사 서비스에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
