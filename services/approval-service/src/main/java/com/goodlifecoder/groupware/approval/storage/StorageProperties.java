package com.goodlifecoder.groupware.approval.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * app.storage.* 오브젝트 스토리지 설정 바인딩.
 * - 로컬: compose.yaml의 Garage (endpoint=http://localhost:3900, region=garage, bucket=groupware-dev)
 * - 배포: AWS S3 (endpoint를 비우면 AWS 표준 S3 엔드포인트 사용)
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(
        String endpoint,
        String region,
        String bucket,
        String accessKey,
        String secretKey
) {
}