package com.goodlifecoder.groupware.hr.common.tenant;

/** 요청에 테넌트 정보가 없을 때 (= 인증되지 않은 요청) → 401 */
public class MissingTenantException extends RuntimeException {
    public MissingTenantException() {
        super("테넌트 정보가 없습니다. 인증되지 않은 요청입니다.");
    }
}
