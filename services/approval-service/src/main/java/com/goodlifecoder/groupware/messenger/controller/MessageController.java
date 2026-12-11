package com.goodlifecoder.groupware.messenger.controller;

import com.goodlifecoder.groupware.security.CurrentTenantUser;
import com.goodlifecoder.groupware.messenger.dto.message.MarkReadRequest;
import com.goodlifecoder.groupware.messenger.dto.message.MessagePageResponse;
import com.goodlifecoder.groupware.messenger.dto.message.MessageResponse;
import com.goodlifecoder.groupware.messenger.dto.message.SendMessageRequest;
import com.goodlifecoder.groupware.messenger.service.MessageService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 메시지 REST API.
 *
 * 권한: hr:getMyEmployee (직원). 방 접근은 참여자 여부로 확인한다.
 */
@RestController
@RequestMapping("/messenger/rooms/{roomId}")
@RequiredArgsConstructor
public class MessageController {

    private final MessageService messageService;
    private final CurrentTenantUser currentTenantUser;

    /** 메시지 목록. ?before=id(위로 스크롤) 또는 ?after=id(재연결 뒤 보충), ?limit=1~100 */
    @GetMapping("/messages")
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee')")
    public MessagePageResponse listMessages(
            @PathVariable("roomId") Long roomId,
            @RequestParam(name = "before", required = false) Long before,
            @RequestParam(name = "after", required = false) Long after,
            @RequestParam(name = "limit", required = false) Integer limit
    ) {
        return messageService.list(currentTenantUser.require(), roomId, before, after, limit);
    }

    @PostMapping("/messages")
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee')")
    public ResponseEntity<MessageResponse> sendMessage(
            @PathVariable("roomId") Long roomId,
            @Valid @RequestBody SendMessageRequest request
    ) {
        MessageResponse response = messageService.send(currentTenantUser.require(), roomId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /** 읽음 위치 올리기. */
    @PostMapping("/read")
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee')")
    public ResponseEntity<Void> markRead(
            @PathVariable("roomId") Long roomId,
            @Valid @RequestBody MarkReadRequest request
    ) {
        messageService.markRead(currentTenantUser.require(), roomId, request);
        return ResponseEntity.noContent().build();
    }
}
