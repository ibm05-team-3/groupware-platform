package com.goodlifecoder.groupware.hr.employee;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** hr.storage.bucket 이 있으면 사진을 S3 에 {tenant_id}/profile/... 키로 저장·읽기·삭제하고 로컬 폴더는 쓰지 않는다 */
class ProfileImageStorageS3Test {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};

    @TempDir
    Path dir;

    @Test
    void savesLoadsAndDeletesInBucketUnderTenantPrefix() throws Exception {
        S3Client s3 = mock(S3Client.class);
        ProfileImageStorage storage = new ProfileImageStorage(dir, s3, "hr-bucket");
        UUID tenant = UUID.randomUUID();

        String key = storage.save(tenant, new MockMultipartFile("file", "a.png", "image/png", PNG));
        ArgumentCaptor<PutObjectRequest> put = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(put.capture(), any(RequestBody.class));
        assertThat(key).startsWith(tenant + "/profile/").endsWith(".png");
        assertThat(put.getValue().bucket()).isEqualTo("hr-bucket");
        assertThat(put.getValue().key()).isEqualTo(key);
        assertThat(put.getValue().contentType()).isEqualTo("image/png");
        try (var files = Files.list(dir)) {
            assertThat(files).isEmpty(); // 로컬 폴더에는 안 남김
        }

        when(s3.getObjectAsBytes(GetObjectRequest.builder().bucket("hr-bucket").key(key).build()))
                .thenReturn(ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), PNG));
        ProfileImageStorage.StoredImage image = storage.load(key);
        assertThat(image.bytes()).isEqualTo(PNG);
        assertThat(image.mediaType()).isEqualTo(MediaType.IMAGE_PNG);

        storage.deleteAfterCommit(key); // 트랜잭션 밖 → 바로 삭제
        verify(s3).deleteObject(DeleteObjectRequest.builder().bucket("hr-bucket").key(key).build());
    }

    @Test
    void missingObjectIsNull() {
        S3Client s3 = mock(S3Client.class);
        when(s3.getObjectAsBytes(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().statusCode(404).build());
        assertThat(new ProfileImageStorage(dir, s3, "hr-bucket").load(UUID.randomUUID() + "/profile/x.png")).isNull();

        // 403(권한 설정 오류)은 숨기지 않는다
        when(s3.getObjectAsBytes(any(GetObjectRequest.class))).thenThrow(S3Exception.builder().statusCode(403).build());
        assertThatThrownBy(() -> new ProfileImageStorage(dir, s3, "hr-bucket").load("t/profile/x.png")).isInstanceOf(S3Exception.class);
    }
}
