package com.goodlifecoder.groupware.tenant.repository;

import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 테넌트. slug 는 로그인 본문이 회사를 가리키는 값이다.
 */
public interface TenantRepository extends JpaRepository<TenantEntity, UUID> {

    /** 최근 만든 테넌트부터 읽는다. UUID 는 만든 순서가 아니다. */
    List<TenantEntity> findAllByOrderByCreatedAtDescIdDesc();

    /** slug 가 같은 테넌트. 없으면 비운다. */
    Optional<TenantEntity> findBySlug(String slug);
}
