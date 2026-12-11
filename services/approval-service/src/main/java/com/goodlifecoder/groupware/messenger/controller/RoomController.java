package com.goodlifecoder.groupware.messenger.controller;

import com.goodlifecoder.groupware.security.CurrentTenantUser;
import com.goodlifecoder.groupware.messenger.dto.room.CreateRoomRequest;
import com.goodlifecoder.groupware.messenger.dto.room.RoomResponse;
import com.goodlifecoder.groupware.messenger.service.RoomService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 대화방 REST API. 게이트웨이를 거치면 /approval-service/messenger/rooms 이다.
 *
 * 권한 (서비스명:API명, docs/서비스-공통-규칙.md 1):
 * 권한: hr:getMyEmployee (직원). 방 접근은 참여자 여부로 확인한다.
 */
@RestController
@RequestMapping("/messenger/rooms")
@RequiredArgsConstructor
public class RoomController {

    private final RoomService roomService;
    private final CurrentTenantUser currentTenantUser;

    /** 내 대화방 목록 (최근 메시지 순, 안 읽은 수 포함). */
    @GetMapping
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee')")
    public List<RoomResponse> listRooms() {
        return roomService.listMyRooms(currentTenantUser.require());
    }

    @GetMapping("/{roomId}")
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee')")
    public RoomResponse getRoom(@PathVariable("roomId") Long roomId) {
        return roomService.getRoom(currentTenantUser.require(), roomId);
    }

    /** 방 만들기. 이미 있는 1:1 방이면 새로 만들지 않고 200 으로 기존 방을 돌려준다. */
    @PostMapping
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee')")
    public ResponseEntity<RoomResponse> createRoom(@Valid @RequestBody CreateRoomRequest request) {
        RoomService.CreateResult result = roomService.createRoom(currentTenantUser.require(), request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.room());
    }
}
