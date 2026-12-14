package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;

/**
 * 직원 사진 파일 저장소. DB(employees.profile_image_key)에는 여기서 만든 키만 저장한다.
 * 키 = {tenantId}/profile/{UUID}.{확장자} → 서버가 만들기 때문에 다른 회사 파일이나 경로를 가리킬 수 없다.
 * 회사별 분리는 이 키 앞부분(tenant_id)으로 한다 (2026-12-09 팀장님 확인, 결재 첨부파일과 같은 방식).
 *
 * 저장 위치: hr.storage.bucket 이 있으면 S3(배포 AWS S3·개발 Garage — ProfileImageS3Config), 없으면 로컬 폴더(hr.storage.dir).
 */
@Slf4j
@Component
public class ProfileImageStorage {

    /** 파일 앞부분(매직 넘버)으로 이미지 종류를 판단한다. 브라우저가 보낸 Content-Type·파일명은 바꿔 보낼 수 있어 믿지 않는다 */
    private enum ImageType {
        PNG("png", MediaType.IMAGE_PNG, new byte[]{(byte) 0x89, 'P', 'N', 'G'}),
        JPEG("jpg", MediaType.IMAGE_JPEG, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}),
        GIF("gif", MediaType.IMAGE_GIF, new byte[]{'G', 'I', 'F', '8'});

        final String extension;
        final MediaType mediaType;
        final byte[] signature;

        ImageType(String extension, MediaType mediaType, byte[] signature) {
            this.extension = extension;
            this.mediaType = mediaType;
            this.signature = signature;
        }

        static ImageType detect(byte[] bytes) {
            return Arrays.stream(values())
                    .filter(t -> bytes.length >= t.signature.length
                            && Arrays.equals(bytes, 0, t.signature.length, t.signature, 0, t.signature.length))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException("사진은 JPG·PNG·GIF 파일만 등록할 수 있습니다."));
        }

        static ImageType ofKey(String key) {
            return Arrays.stream(values()).filter(t -> key.endsWith("." + t.extension)).findFirst().orElse(PNG);
        }
    }

    public record StoredImage(byte[] bytes, MediaType mediaType) {
    }

    private final Path root;
    private final S3Client s3; // null 이면 로컬 폴더
    private final String bucket;

    @Autowired
    public ProfileImageStorage(@Value("${hr.storage.dir:build/storage}") String dir,
                               @Value("${hr.storage.bucket:}") String bucket,
                               ObjectProvider<S3Client> s3) {
        this(Path.of(dir), StringUtils.hasText(bucket) ? s3.getObject() : null, bucket);
    }

    ProfileImageStorage(Path dir, S3Client s3, String bucket) {
        this.root = dir.toAbsolutePath().normalize();
        this.s3 = s3;
        this.bucket = bucket;
    }

    /** 이미지인지 확인하고 저장한 뒤 키를 돌려준다 */
    public String save(UUID tenantId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("사진 파일을 선택해 주세요.");
        }
        try {
            byte[] bytes = file.getBytes();
            ImageType type = ImageType.detect(bytes);
            String key = tenantId + "/profile/" + UUID.randomUUID() + "." + type.extension;
            write(key, bytes, type.mediaType);
            deleteOnRollback(key); // DB 저장이 실패하면 아무도 안 쓰는 파일이 남지 않게
            return key;
        } catch (IOException e) {
            throw new UncheckedIOException("사진 저장 실패", e);
        }
    }

    /** 파일이 없으면 null (DB 만 남고 파일이 지워진 경우 등) */
    public StoredImage load(String key) {
        byte[] bytes = read(key);
        return bytes == null ? null : new StoredImage(bytes, ImageType.ofKey(key).mediaType);
    }

    /**
     * 트랜잭션이 커밋된 뒤에 파일을 지운다 (사진 교체·퇴사).
     * 먼저 지우면 DB 저장이 실패해 롤백됐을 때 DB 키는 남고 파일만 사라진다.
     */
    public void deleteAfterCommit(String key) {
        if (key == null) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) { // 트랜잭션 밖에서 부르면 바로 지운다
            delete(key);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                delete(key);
            }
        });
    }

    private void deleteOnRollback(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    delete(key);
                }
            }
        });
    }

    private void write(String key, byte[] bytes, MediaType mediaType) throws IOException {
        if (s3 != null) {
            s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(mediaType.toString()).build(),
                    RequestBody.fromBytes(bytes));
            return;
        }
        Path path = resolve(key);
        Files.createDirectories(path.getParent());
        Files.write(path, bytes);
    }

    /** 없으면 null */
    private byte[] read(String key) {
        if (s3 != null) {
            try {
                return s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build()).asByteArray();
            } catch (S3Exception e) {
                // 없는 키 = 404 (NoSuchKey, Garage 등 S3 호환 서버 포함). AWS 는 s3:ListBucket 권한이 없으면 403 을 주므로 배포 역할에 그 권한을 준다
                if (e.statusCode() == 404) {
                    return null;
                }
                throw e;
            }
        }
        Path path = resolve(key);
        if (!Files.exists(path)) {
            return null;
        }
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw new UncheckedIOException("사진 읽기 실패", e);
        }
    }

    private void delete(String key) {
        try {
            if (s3 != null) {
                s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
            } else {
                Files.deleteIfExists(resolve(key));
            }
        } catch (IOException | SdkException e) {
            log.warn("사진 파일 삭제 실패: {}", key, e); // 파일만 남고 DB 에는 영향 없음 (커밋 뒤·롤백 뒤라 예외를 밖으로 던지지 않는다)
        }
    }

    private Path resolve(String key) {
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root)) { // 키는 서버가 만들지만, DB 값이 잘못돼도 저장 폴더 밖은 못 읽게 한다
            throw new IllegalStateException("잘못된 사진 키: " + key);
        }
        return path;
    }
}
