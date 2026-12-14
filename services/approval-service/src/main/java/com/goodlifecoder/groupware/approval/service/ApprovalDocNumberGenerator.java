package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocSequence;
import com.goodlifecoder.groupware.approval.repository.ApprovalDocSequenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 결재 문서번호 채번 서비스.
 * 형식: "{양식코드}-{YYYYMM}-{4자리 순번}" (예: VAC-202612-0001)
 *
 * 동시 상신 시에도 중복 번호가 발급되지 않도록
 * 1) ON CONFLICT DO NOTHING으로 월별 카운터 행을 보장하고,
 * 2) SELECT ... FOR UPDATE 비관적 락으로 순번을 안전하게 1 증가시킨다.
 */
@Service
@RequiredArgsConstructor
public class ApprovalDocNumberGenerator {

    private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter YEAR_MONTH_FORMAT = DateTimeFormatter.ofPattern("yyyyMM");

    private final ApprovalDocSequenceRepository sequenceRepository;

    /**
     * 호출자의 트랜잭션 안에서 다음 문서번호를 발급한다.
     *
     * @param tenantId    회사(테넌트) 식별자
     * @param formCode    양식 코드 (예: VAC)
     * @param submittedAt 상신 시각 (한국 표준시 기준 YYYYMM 계산)
     * @return 발급된 문서번호
     */
    @Transactional
    public String nextDocNo(UUID tenantId, String formCode, Instant submittedAt) {
        String yearMonth = YEAR_MONTH_FORMAT.format(submittedAt.atZone(SEOUL_ZONE));

        // 1) 해당 월 첫 상신이면 last_seq = 0 행을 생성 (동시 요청이 들어와도 충돌 없이 무시됨)
        sequenceRepository.initSequenceIfAbsent(tenantId, formCode, yearMonth);

        // 2) 행 잠금(FOR UPDATE) 후 순번 +1
        ApprovalDocSequence sequence = sequenceRepository.findForUpdate(tenantId, formCode, yearMonth)
                .orElseThrow(() -> new IllegalStateException("문서번호 채번 행 초기화에 실패했습니다."));

        return sequence.issueNextDocNo();
    }
}