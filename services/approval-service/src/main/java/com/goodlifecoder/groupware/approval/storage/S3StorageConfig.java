package com.goodlifecoder.groupware.approval.storage;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

import java.net.URI;

/**
 * 로컬 Garage와 배포 AWS S3를 동일한 인터페이스로 다루기 위한 S3Client 빈 설정.
 */
@Configuration
public class S3StorageConfig {

    /**
     * S3Client는 스레드 안전(Thread-safe)하므로 싱글톤 빈으로 등록해 재사용한다.
     */
    @Bean(destroyMethod = "close")
    public S3Client s3Client(StorageProperties properties) {
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(properties.region()))
                // AWS SDK v2.30+ 기본 CRC32 체크섬이 Garage 등 S3 호환 서버와 충돌하지 않도록 제한한다.
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);

        // 커스텀 엔드포인트(로컬 Garage)가 지정된 경우 경로 방식(path-style) 접속을 강제한다.
        if (properties.endpoint() != null && !properties.endpoint().isBlank()) {
            builder.endpointOverride(URI.create(properties.endpoint()))
                    .forcePathStyle(true);
        }

        // 액세스 키가 설정되어 있으면 정적 자격증명을 쓰고, 비어 있으면 AWS 기본 자격증명 체인(IAM Role 등)을 사용한다.
        if (properties.accessKey() != null && !properties.accessKey().isBlank()
                && properties.secretKey() != null && !properties.secretKey().isBlank()) {
            builder.credentialsProvider(StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(properties.accessKey(), properties.secretKey())
            ));
        } else {
            builder.credentialsProvider(DefaultCredentialsProvider.create());
        }

        return builder.build();
    }
}