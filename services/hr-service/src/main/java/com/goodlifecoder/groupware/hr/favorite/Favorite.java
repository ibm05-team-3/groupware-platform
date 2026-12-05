package com.goodlifecoder.groupware.hr.favorite;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** 로그인 회원(토큰 sub)이 즐겨찾기한 화면 주소. 왼쪽 메뉴 맨 위 "즐겨찾기"에 sort_order 순서로 나온다 */
@Getter
@Entity
@Table(name = "user_favorites",
        uniqueConstraints = @UniqueConstraint(name = "uq_user_favorites_tenant_user_path",
                columnNames = {"tenant_id", "user_id", "path"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Favorite extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "path", nullable = false, length = 200)
    private String path;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    // 추가는 FavoriteRepository.insertIfAbsent(INSERT ... ON CONFLICT DO NOTHING)로만 한다
}
