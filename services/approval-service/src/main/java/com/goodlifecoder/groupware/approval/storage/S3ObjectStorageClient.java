package com.goodlifecoder.groupware.approval.storage;

import com.goodlifecoder.groupware.common.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * AWS SDK v2 S3Client 기반 ObjectStorageClient 구현체.
 * 로컬에서는 Garage, 배포 환경에서는 AWS S3와 통신한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class S3ObjectStorageClient implements ObjectStorageClient {

    private final S3Client s3Client;
    private final StorageProperties storageProperties;

    @Override
    public void upload(String key, byte[] content, String contentType) {
        try {
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(storageProperties.bucket())
                    .key(key)
                    .contentType(contentType)
                    .contentLength((long) content.length)
                    .build();

            s3Client.putObject(request, RequestBody.fromBytes(content));
        } catch (S3Exception ex) {
            log.error("오브젝트 스토리지 업로드 실패. bucket={}, key={}", storageProperties.bucket(), key, ex);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "STORAGE_UPLOAD_FAILED",
                    "첨부파일을 스토리지에 저장하지 못했습니다.");
        }
    }

    @Override
    public byte[] download(String key) {
        try {
            GetObjectRequest request = GetObjectRequest.builder()
                    .bucket(storageProperties.bucket())
                    .key(key)
                    .build();

            return s3Client.getObjectAsBytes(request).asByteArray();
        } catch (NoSuchKeyException ex) {
            throw ApiException.notFound("ATTACHMENT_FILE_MISSING", "스토리지에서 첨부파일을 찾을 수 없습니다.");
        } catch (S3Exception ex) {
            log.error("오브젝트 스토리지 다운로드 실패. bucket={}, key={}", storageProperties.bucket(), key, ex);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "STORAGE_DOWNLOAD_FAILED",
                    "첨부파일을 불러오지 못했습니다.");
        }
    }

    @Override
    public void delete(String key) {
        try {
            DeleteObjectRequest request = DeleteObjectRequest.builder()
                    .bucket(storageProperties.bucket())
                    .key(key)
                    .build();

            s3Client.deleteObject(request);
        } catch (S3Exception ex) {
            log.warn("오브젝트 스토리지 삭제 실패. bucket={}, key={}", storageProperties.bucket(), key, ex);
        }
    }
}