package com.goodlifecoder.groupware.hr.favorite;

import com.goodlifecoder.groupware.hr.common.security.CurrentUser;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.favorite.dto.FavoriteRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 제목 옆 ☆ 즐겨찾기 (로그인 회원별). 회원은 토큰 sub 로만 정한다.
 * 추가 응답(201) = 바뀐 뒤 내 즐겨찾기 전체 (메뉴 순서). 삭제는 204.
 */
@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;
    private final CurrentUser currentUser;

    @GetMapping("/favorites")
    @RequirePermission("hr:listFavorites")
    public List<String> list() {
        return favoriteService.list(currentUser.id());
    }

    @PostMapping("/favorites")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission("hr:createFavorite")
    public List<String> add(@Valid @RequestBody FavoriteRequest request) {
        return favoriteService.add(currentUser.id(), request.path());
    }

    @DeleteMapping("/favorites")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:deleteFavorite")
    public void remove(@RequestParam("path") String path) {
        favoriteService.remove(currentUser.id(), path);
    }
}
