package com.goodlifecoder.groupware.hr.common.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 채용 사번 부분 UNIQUE 는 PostgreSQL 에만 있어 API 테스트(H2)로는 못 일으킨다 → 처리기만 직접 확인 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("채용 사번 중복 제약 위반은 안내 문구, 그 밖의 제약 위반은 고정 문구 (둘 다 409)")
    void dataIntegrityMessages() {
        var hireDup = handler.handleDataIntegrity(new DataIntegrityViolationException("x", new RuntimeException(
                "ERROR: duplicate key value violates unique constraint \"uq_appointment_items_pending_hire_emp_no\"")));
        assertEquals(409, hireDup.getStatus());
        assertTrue(hireDup.getDetail().startsWith("같은 사번을 쓰는 다른 채용 대상자가 있습니다"));

        var other = handler.handleDataIntegrity(new DataIntegrityViolationException("x", new RuntimeException("uq_jobs_tenant_code")));
        assertEquals(409, other.getStatus());
        assertEquals("다른 요청과 충돌했습니다. 다시 시도해 주세요.", other.getDetail());

        var noCause = handler.handleDataIntegrity(new DataIntegrityViolationException("x"));
        assertEquals("다른 요청과 충돌했습니다. 다시 시도해 주세요.", noCause.getDetail());
    }

    @Test
    @DisplayName("직원 행 잠금 대기 시간 초과는 500 이 아니라 409 안내")
    void lockTimeout() {
        var lock = handler.handleLockTimeout(new CannotAcquireLockException("Timeout trying to lock table"));
        assertEquals(409, lock.getStatus());
        assertTrue(lock.getDetail().startsWith("다른 처리가 같은 데이터를 바꾸는 중입니다"));
    }
}
