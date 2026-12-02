package com.goodlifecoder.groupware.approval.repository;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalForm;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 결재 양식(approval_forms) 저장소.
 */
public interface ApprovalFormRepository extends JpaRepository<ApprovalForm, Long> {

    /** 테넌트 내 양식 단건 조회 */
    Optional<ApprovalForm> findByTenantIdAndId(UUID tenantId, Long id);

    /**
     * 관리자 양식 관리 화면용: 전체 양식 목록 조회.
     * 활성 양식(use_yn = 'Y')이 미사용 양식('N')보다 항상 위에 오고, 같은 상태에서는 등록순(id ASC)으로 정렬한다.
     */
    List<ApprovalForm> findByTenantIdOrderByUseYnDescIdAsc(UUID tenantId);

    /** 직원 결재 작성 화면용: 사용 중(use_yn = 'Y') 양식 목록만 조회 */
    List<ApprovalForm> findByTenantIdAndUseYnOrderByIdAsc(UUID tenantId, String useYn);

    /** 신규 양식 등록 시 양식 코드 중복 검사 */
    boolean existsByTenantIdAndCode(UUID tenantId, String code);

    /** 양식 수정 시 자기 자신을 제외한 양식 코드 중복 검사 */
    boolean existsByTenantIdAndCodeAndIdNot(UUID tenantId, String code, Long id);

    /** 특정 결재선을 기본 결재선으로 사용 중인 양식이 존재하는지 확인 */
    boolean existsByTenantIdAndDefaultLineIdAndUseYn(UUID tenantId, Long defaultLineId, String useYn);
}