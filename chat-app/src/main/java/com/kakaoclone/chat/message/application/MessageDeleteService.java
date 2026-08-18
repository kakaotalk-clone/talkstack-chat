package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageEventPublisher;
import com.kakaoclone.chat.domain.message.MessageRepository;
import com.kakaoclone.chat.domain.room.RoomMemberPort;
import com.kakaoclone.common.error.BusinessException;
import com.kakaoclone.common.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 메시지 삭제.
 *
 * <p><b>행을 지우지 않고 {@code deletedAt} 만 채웁니다.</b> seq 가 사라지면
 * delta sync 에 구멍이 생기고, 이미 그 메시지를 받아간 클라이언트와 어긋납니다.
 * 카톡처럼 "삭제된 메시지입니다" 로 대체되는 게 맞습니다.
 *
 * <p>본인 메시지만 지울 수 있습니다. 남의 말을 지우는 건 전혀 다른 기능(신고·차단)입니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MessageDeleteService {

    private final MessageRepository messageRepository;
    private final MessageEventPublisher eventPublisher;
    private final RoomMemberPort roomMemberPort;

    public void delete(long roomId, long seq, long requesterId) {
        Message message = messageRepository.findBySeq(roomId, seq)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REQUEST,
                        "메시지를 찾을 수 없습니다"));

        if (message.senderId() != requesterId) {
            throw new BusinessException(ErrorCode.NOT_ROOM_MEMBER, "본인이 보낸 메시지만 삭제할 수 있습니다");
        }

        // 이미 지워져 있으면 조용히 넘어갑니다 — 재시도해도 같은 결과여야 합니다
        if (!messageRepository.markDeleted(roomId, seq)) {
            return;
        }

        // 전파 실패가 삭제를 되돌리지는 않습니다. 이미 지워졌고, 상대는
        // 재접속 sync 로 "삭제된 메시지입니다" 를 보게 됩니다.
        try {
            eventPublisher.publishMessageDeleted(
                    roomId, seq, requesterId, roomMemberPort.findActiveMemberIds(roomId));
        } catch (RuntimeException e) {
            log.warn("삭제 전파 실패(삭제 자체는 반영됨): room={}, seq={}", roomId, seq, e);
        }
    }
}
