package com.goodlifecoder.groupware.hr.common.security;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

/** 지금 요청한 로그인 회원 id(토큰 sub). 클라이언트가 보낸 값(바디·쿼리)은 쓰지 않는다 */
@Component
@RequiredArgsConstructor
public class CurrentUser {

    private final ObjectProvider<CurrentUserResolver> resolvers; // 운영 구현이 아직 없어 0개일 수 있음

    public UUID id() {
        var request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        return resolvers.orderedStream()
                .map(resolver -> resolver.resolve(request))
                .flatMap(Optional::stream)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 정보가 없습니다. 인증되지 않은 요청입니다."));
    }
}
