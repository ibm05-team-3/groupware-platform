package com.goodlifecoder.groupware.messenger.controller;

import com.goodlifecoder.groupware.security.CurrentTenantUser;
import com.goodlifecoder.groupware.messenger.dto.room.InviteMembersRequest;
import com.goodlifecoder.groupware.messenger.dto.room.RoomResponse;
import com.goodlifecoder.groupware.messenger.service.RoomMemberService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 그룹 대화방 멤버 관리 REST API. 게이트웨이를 거치면 /approval-service/messenger/rooms/{roomId}/members 이다.
 *
 * 권한: hr:getMyEmployee (직원). 방 접근은 참여자 여부로 확인한다.
 */
@RestController
@RequestMapping("/messenger/rooms/{roomId}/members")
@RequiredArgsConstructor
public class RoomMemberController {

    private final RoomMemberService roomMemberService;
    private final CurrentTenantUser currentTenantUser;

    /** 직원 초대. 이미 있는 직원은 무시하고, 모두 이미 있으면 409. 바뀐 방 정보를 돌려준다. */
    @PostMapping
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee')")
    public RoomResponse invite(
            @PathVariable("roomId") Long roomId,
            @Valid @RequestBody InviteMembersRequest request
    ) {
        return roomMemberService.invite(currentTenantUser.require(), roomId, request);
    }

    /** 내가 방에서 나가기. 그룹방만 가능하다. */
    @DeleteMapping("/me")
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee')")
    public ResponseEntity<Void> leave(@PathVariable("roomId") Long roomId) {
        roomMemberService.leave(currentTenantUser.require(), roomId);
        return ResponseEntity.noContent().build();
    }
}
