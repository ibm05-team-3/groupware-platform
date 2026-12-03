package com.goodlifecoder.groupware.approval.repository;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocSequence;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * 문서번호 채번 카운터(approval_doc_sequences) 저장소.
 *
 * 동시 상신 시 번호 중복을 막는 2단계 패턴:
 * 1) initSequenceIfAbsent()로 해당 월 카운터 행이 없을 때만 안전하게 초기화 (ON CONFLICT DO NOTHING)
 * 2) findForUpdate()로 행에 배타적 락(SELECT ... FOR UPDATE)을 걸고 last_seq를 1 증가
 */
public interface ApprovalDocSequenceRepository extends JpaRepository<ApprovalDocSequence, Long> {

    /** 해당 테넌트·양식·연월의 채번 행이 없으면 last_seq = 0으로 생성한다. 이미 있으면 무시한다. */
    @Modifying
    @Query(value = """
            INSERT INTO approval_doc_sequences (tenant_id, form_code, year_month, last_seq, updated_at)
            VALUES (:tenantId, :formCode, :yearMonth, 0, now())
            ON CONFLICT (tenant_id, form_code, year_month) DO NOTHING
            """, nativeQuery = true)
    void initSequenceIfAbsent(
            @Param("tenantId") UUID tenantId,
            @Param("formCode") String formCode,
            @Param("yearMonth") String yearMonth
    );

    /** 비관적 쓰기 락(FOR UPDATE)으로 카운터 행을 조회한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select seq
            from ApprovalDocSequence seq
            where seq.tenantId = :tenantId
              and seq.formCode = :formCode
              and seq.yearMonth = :yearMonth
            """)
    Optional<ApprovalDocSequence> findForUpdate(
            @Param("tenantId") UUID tenantId,
            @Param("formCode") String formCode,
            @Param("yearMonth") String yearMonth
    );
}