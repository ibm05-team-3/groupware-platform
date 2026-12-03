package com.goodlifecoder.groupware.approval.repository;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 결재선 템플릿(approval_lines) 저장소.
 */
public interface ApprovalLineRepository extends JpaRepository<ApprovalLine, Long> {

    /** 테넌트 내 활성(use_yn = 'Y') 결재선 단건 조회 */
    Optional<ApprovalLine> findByTenantIdAndIdAndUseYn(UUID tenantId, Long id, String useYn);

    /**
     * 직원이 결재선 관리·작성 화면에서 볼 수 있는 전체 목록 조회.
     * 회사 공용 결재선(ownerEmployeeId IS NULL)이 먼저 나오고, 그 아래 내 개인 결재선이 최신순으로 정렬된다.
     */
    @Query("""
            select line
            from ApprovalLine line
            where line.tenantId = :tenantId
              and line.useYn = 'Y'
              and (line.ownerEmployeeId is null or line.ownerEmployeeId = :employeeId)
            order by case when line.ownerEmployeeId is null then 0 else 1 end asc,
                     line.updatedAt desc,
                     line.id desc
            """)
    List<ApprovalLine> findAccessibleLines(
            @Param("tenantId") UUID tenantId,
            @Param("employeeId") Long employeeId
    );

    /** 회사 공용 결재선 목록만 조회 (양식 기본 결재선 연결 드롭다운용) */
    List<ApprovalLine> findByTenantIdAndOwnerEmployeeIdIsNullAndUseYnOrderByUpdatedAtDescIdDesc(
            UUID tenantId,
            String useYn
    );

    /** 특정 직원의 개인 결재선 목록만 조회 */
    List<ApprovalLine> findByTenantIdAndOwnerEmployeeIdAndUseYnOrderByUpdatedAtDescIdDesc(
            UUID tenantId,
            Long ownerEmployeeId,
            String useYn
    );
}