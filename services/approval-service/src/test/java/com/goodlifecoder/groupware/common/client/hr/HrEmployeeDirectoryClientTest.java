package com.goodlifecoder.groupware.common.client.hr;

import com.goodlifecoder.groupware.common.client.hr.HrEmployeeApi.HrEmployee;
import com.goodlifecoder.groupware.common.client.hr.HrEmployeeApi.HrEmployeePage;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HrEmployeeDirectoryClientTes {

    private static final Principal PRINCIPAL = new Principal(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            UUID.fromString("00000000-0000-0000-0000-000000000011"),
            List.of("approval:*"), "Bearer token-1");

    private final HrEmployeeApi hrApi = mock(HrEmployeeApi.class);
    private final HrEmployeeDirectoryClient client = new HrEmployeeDirectoryClient(hrApi);

    @Test
    void 내_직원정보를_받은_토큰으로_조회해_매핑한다() {
        when(hrApi.me("Bearer token-1")).thenReturn(new HrEmployee(7L, "김결재", "영업본부", "팀장"));

        EmployeeInfo me = client.getMe(PRINCIPAL);

        assertThat(me).isEqualTo(new EmployeeInfo(7L, "김결재", "영업본부", "팀장"));
    }

    @Test
    void 직원에_연결되지_않은_계정은_404_EMPLOYEE_NOT_LINKED() {
        when(hrApi.me(any())).thenThrow(HttpClientErrorException.create(
                HttpStatus.NOT_FOUND, "Not Found", null, new byte[0], null));

        assertThatThrownBy(() -> client.getMe(PRINCIPAL))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(((ApiException) ex).getCode()).isEqualTo("EMPLOYEE_NOT_LINKED");
                });
    }

    @Test
    void hr_권한이_없으면_403_HR_FORBIDDEN() {
        when(hrApi.me(any())).thenThrow(HttpClientErrorException.create(
                HttpStatus.FORBIDDEN, "Forbidden", null, new byte[0], null));

        assertThatThrownBy(() -> client.getMe(PRINCIPAL))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getCode()).isEqualTo("HR_FORBIDDEN"));
    }

    @Test
    void hr에_연결할_수_없으면_503_HR_UNAVAILABLE() {
        when(hrApi.directory(any(), anyInt(), anyInt())).thenThrow(new ResourceAccessException("connect timed out"));

        assertThatThrownBy(() -> client.getByIds(PRINCIPAL, List.of(1L)))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(((ApiException) ex).getCode()).isEqualTo("HR_UNAVAILABLE");
                });
    }

    @Test
    void 직원_찾기_결과에서_요청한_직원만_고른다() {
        when(hrApi.directory("Bearer token-1", 0, 200)).thenReturn(new HrEmployeePage(List.of(
                new HrEmployee(1L, "이수진", "인사팀", "대리"),
                new HrEmployee(9L, "박다른", "총무팀", "사원")), 1));

        Map<Long, EmployeeInfo> result = client.getByIds(PRINCIPAL, List.of(1L, 3L, 1L));

        assertThat(result).containsOnlyKeys(1L);
    }

    @Test
    void 다음_쪽까지_읽고_모두_찾으면_멈춘다() {
        when(hrApi.directory("Bearer token-1", 0, 200)).thenReturn(new HrEmployeePage(List.of(
                new HrEmployee(1L, "이수진", "인사팀", "대리")), 3));
        when(hrApi.directory("Bearer token-1", 1, 200)).thenReturn(new HrEmployeePage(List.of(
                new HrEmployee(2L, "최둘째", "인사팀", "과장")), 3));

        Map<Long, EmployeeInfo> result = client.getByIds(PRINCIPAL, List.of(1L, 2L));

        assertThat(result).containsOnlyKeys(1L, 2L);
        verify(hrApi, times(2)).directory(any(), anyInt(), anyInt());
    }
}
