package com.goodlifecoder.groupware.messenger.service;

import java.util.UUID;

/**
 * 알림방에 넣을 알림 한 건. 결재 말고 다른 곳에서 보낼 때도 이 값만 만들면 된다.
 *
 * @param recipientEmployeeId      받는 직원 (hr-service employee_id)
 * @param recipientName            알림방을 처음 만들 때 멤버 이름 스냅샷으로 쓴다
 * @param recipientDepartmentName  같은 용도. 없으면 null
 * @param senderName               알림 출처 이름 (예: "결재")
 * @param content                  본문. 4000자를 넘으면 잘린다.
 * @param linkPath                 눌렀을 때 이동할 화면 경로. 없으면 null. 앱 안 경로(/ 로 시작)만 허용한다.
 */
public record SystemNotification(
        UUID tenantId,
        Long recipientEmployeeId,
        String recipientName,
        String recipientDepartmentName,
        String senderName,
        String content,
        String linkPath
) {
}
