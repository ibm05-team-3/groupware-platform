package com.goodlifecoder.groupware.approval.storage;

/**
 * 오브젝트 스토리지(Garage / AWS S3) 접근 추상화 인터페이스.
 * 비즈니스 로직(ApprovalAttachmentService)이 AWS SDK 구현에 직접 묶이지 않도록 분리한다.
 */
public interface ObjectStorageClient {

    /**
     * 지정된 키로 파일 바이트를 업로드한다.
     *
     * @param key         버킷 내부 객체 키 (반드시 tenantId 접두사를 포함해야 함)
     * @param content     업로드할 파일 바이트 배열
     * @param contentType MIME 타입 (예: application/pdf)
     */
    void upload(String key, byte[] content, String contentType);

    /**
     * 지정된 키의 파일 바이트를 다운로드한다.
     *
     * @param key 버킷 내부 객체 키
     * @return 파일 바이트 배열
     */
    byte[] download(String key);

    /**
     * 지정된 키의 객체를 삭제한다. (DB 저장 실패 시 보상 정리 등에 사용)
     *
     * @param key 버킷 내부 객체 키
     */
    void delete(String key);
}