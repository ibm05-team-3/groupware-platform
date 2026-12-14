package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * 매일 새벽 퇴사 보관 기간이 지난 직원을 정리한다 (팀 답 Q6: 일단 hr 가 직접 실행).
 * 팀 규칙 "배치는 tenant_id 를 받아 그 안에서만" → 회사 목록을 고른 뒤 회사 하나씩 TenantContext 안에서 처리.
 * 한 회사가 실패해도 다른 회사는 계속한다 (다음 날 다시 시도).
 * shortcut: 서버를 여러 대 띄우면 각자 같은 작업을 한다(결과는 같아 해는 없음), 여러 대 운영이 정해지면 ShedLock 같은 실행 잠금 추가
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmployeeRetentionJob {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    private final EmployeeRetentionService retentionService;

    @Value("${hr.retention.resigned-years:5}")
    private int resignedYears;

    // 서버 시간대(컨테이너는 보통 UTC)와 상관없이 한국 시간 새벽 3시·한국 날짜 기준
    @Scheduled(cron = "${hr.retention.cron:0 0 3 * * *}", zone = "Asia/Seoul")
    public void run() {
        LocalDate cutoff = LocalDate.now(KOREA).minusYears(resignedYears);
        for (UUID tenantId : retentionService.tenantsToPurge(cutoff)) {
            try {
                int[] count = new int[1];
                TenantContext.runAs(tenantId, () -> count[0] = retentionService.purgeExpired(cutoff));
                log.info("퇴사 보관 기간 지난 직원 정리: tenant={}, {}명", tenantId, count[0]); // 개인정보는 남기지 않는다
            } catch (RuntimeException e) {
                log.error("퇴사 보관 기간 지난 직원 정리 실패: tenant={}", tenantId, e);
            }
        }
    }
}
