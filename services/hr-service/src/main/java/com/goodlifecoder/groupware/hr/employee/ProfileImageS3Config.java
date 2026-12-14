package com.goodlifecoder.groupware.hr.employee;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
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
 * 직원 사진용 S3 클라이언트. hr.storage.bucket 이 있을 때만 만든다 (없으면 ProfileImageStorage 가 로컬 폴더 사용).
 * 결재 서비스(S3StorageConfig)와 같은 방식: 배포 AWS S3, 개발 Garage(endpoint 지정 시 path-style).
 */
@Configuration
@ConditionalOnExpression("'${hr.storage.bucket:}' != ''")
public class ProfileImageS3Config {

    @Bean(destroyMethod = "close")
    public S3Client profileImageS3Client(@Value("${hr.storage.region:ap-northeast-2}") String region,
                                         @Value("${hr.storage.endpoint:}") String endpoint,
                                         @Value("${hr.storage.access-key:}") String accessKey,
                                         @Value("${hr.storage.secret-key:}") String secretKey) {
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(region))
                // SDK 기본 CRC32 체크섬이 Garage 같은 S3 호환 서버와 충돌하지 않게 필요할 때만
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
        if (StringUtils.hasText(endpoint)) {
            builder.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
        }
        // 키가 없으면 AWS 기본 자격증명 체인(서버 IAM 역할·환경 변수)을 쓴다 → 배포에서는 키를 설정 파일에 두지 않아도 된다
        builder.credentialsProvider(StringUtils.hasText(accessKey) && StringUtils.hasText(secretKey)
                ? StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey))
                : DefaultCredentialsProvider.builder().build());
        return builder.build();
    }
}
