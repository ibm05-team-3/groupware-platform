package com.goodlifecoder.groupware.hr.favorite;

import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * 내 즐겨찾기. 추가·삭제는 한 건씩 한다 → 탭 두 개에서 따로 눌러도 서로 덮어쓰지 않는다.
 * 추가는 바뀐 뒤 목록 전체를 돌려줘 화면이 서버에 실제 남은 목록을 그대로 그린다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FavoriteService {

    static final int MAX_FAVORITES = 50;

    private final FavoriteRepository favoriteRepository;

    public List<String> list(UUID userId) {
        return paths(find(TenantContext.getTenantId(), userId));
    }

    /** 이미 있으면 그대로 (두 번 눌러도 같은 결과) */
    @Transactional
    public List<String> add(UUID userId, String path) {
        UUID tenantId = TenantContext.getTenantId();
        List<Favorite> favorites = find(tenantId, userId);
        if (favorites.stream().anyMatch(f -> f.getPath().equals(path))) {
            return paths(favorites);
        }
        // shortcut: 회원 단위 잠금이 없어 두 탭에서 동시에 추가하면 50개를 조금 넘을 수 있음, 엄격한 한도가 필요해지면 잠금 추가
        if (favorites.size() >= MAX_FAVORITES) {
            throw new BusinessException("즐겨찾기는 " + MAX_FAVORITES + "개까지입니다.");
        }
        int sortOrder = favorites.isEmpty() ? 0 : favorites.getLast().getSortOrder() + 1; // 메뉴 맨 아래에 붙인다
        favoriteRepository.insertIfAbsent(tenantId, userId, path, sortOrder);
        return list(userId);
    }

    /** 없으면 그대로 */
    @Transactional
    public void remove(UUID userId, String path) {
        favoriteRepository.deleteByPath(TenantContext.getTenantId(), userId, path);
    }

    private List<Favorite> find(UUID tenantId, UUID userId) {
        return favoriteRepository.findAllByTenantIdAndUserIdOrderBySortOrderAscIdAsc(tenantId, userId);
    }

    private static List<String> paths(List<Favorite> favorites) {
        return favorites.stream().map(Favorite::getPath).toList();
    }
}
