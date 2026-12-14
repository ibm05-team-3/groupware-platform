package com.goodlifecoder.groupware.approval.event;

import java.util.UUID;

/**
 * 결재 문서가 최종 승인 또는 반려되어 기안자에게 결과를 알리기 위한 스프링 내부 도메인 이벤트.
 * Kafka 로 나가는 {@link DocumentApprovedEvent} 와는 별개다. (그쪽은 구독 서비스용 페이로드라 건드리지 않는다)
 *
 * @param tenantId              회사(테넌트) 식별자
 * @param documentId            결재 문서 ID
 * @param docNo                 문서번호
 * @param formName              양식 이름
 * @param title                 문서 제목
 * @param drafterEmployeeId     기안자 직원 ID (알림 받는 사람)
 * @param drafterName           기안자 이름
 * @param drafterDepartmentName 기안자 부서 (없으면 null)
 * @param decision              최종 결과
 * @param actorName             마지막으로 처리한 결재자 이름
 * @param comment               처리 의견. 반려는 사유(필수), 승인은 없을 수 있다.
 */
public record DocumentDecidedEvent(
        UUID tenantId,
        Long documentId,
        String docNo,
        String formName,
        String title,
        Long drafterEmployeeId,
        String drafterName,
        String drafterDepartmentName,
        Decision decision,
        String actorName,
        String comment
) {

    /** 결재 결과. approval.domain 의 enum 에 의존하지 않도록 이벤트 안에 따로 둔다. */
    public enum Decision {
        APPROVED,
        REJECTED
    }
}
