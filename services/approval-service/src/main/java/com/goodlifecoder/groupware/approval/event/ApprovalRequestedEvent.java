package com.goodlifecoder.groupware.approval.event;

import java.util.UUID;

/**
 * 결재 차례가 된 결재자에게 알리기 위한 스프링 내부 도메인 이벤트.
 * 상신 직후 1단계 결재자에게, 중간 승인 직후 다음 단계 결재자에게 한 번씩 발행한다.
 * 이름·부서는 결재선에 저장된 스냅샷이다. 수신 쪽(메신저)이 다른 서비스를 다시 부르지 않아도 되게 담아 둔다.
 *
 * @param tenantId                 회사(테넌트) 식별자
 * @param documentId               결재 문서 ID
 * @param docNo                    문서번호 (예: VAC-202612-0001)
 * @param formName                 양식 이름 (예: 휴가 신청서)
 * @param title                    문서 제목
 * @param drafterEmployeeId        기안자 직원 ID
 * @param drafterName              기안자 이름
 * @param drafterDepartmentName    기안자 부서 (없으면 null)
 * @param approverEmployeeId       결재 차례가 된 결재자 직원 ID (알림 받는 사람)
 * @param approverName             결재자 이름
 * @param approverDepartmentName   결재자 부서 (없으면 null)
 */
public record ApprovalRequestedEvent(
        UUID tenantId,
        Long documentId,
        String docNo,
        String formName,
        String title,
        Long drafterEmployeeId,
        String drafterName,
        String drafterDepartmentName,
        Long approverEmployeeId,
        String approverName,
        String approverDepartmentName
) {
}
