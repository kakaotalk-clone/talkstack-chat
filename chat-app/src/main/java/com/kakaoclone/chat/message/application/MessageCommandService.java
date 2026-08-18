package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.DuplicateMessageException;
import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageEventPublisher;
import com.kakaoclone.chat.domain.message.MessageRepository;
import com.kakaoclone.chat.domain.room.RoomMemberPort;
import com.kakaoclone.chat.read.application.ReadReceiptService;
import com.kakaoclone.common.error.BusinessException;
import com.kakaoclone.common.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 메시지 전송 유스케이스.
 *
 * <p><b>이 경로에는 트랜잭션이 없습니다.</b> 메시지 저장은 MongoDB 단일 도큐먼트
 * 쓰기이고, 도큐먼트 단위 원자성은 Mongo 가 보장합니다. 초당 6,000건이 지나가는
 * 이 경로에 커넥션 풀 경합이 아예 없다는 뜻입니다.
 *
 * <p>관계형에 뒀다면 seq 발번(Redis) · 이벤트 발행(Kafka) · 미읽음 계산(Redis)이
 * 전부 외부 호출이라, 이들을 트랜잭션 밖으로 빼내는 설계가 필요했습니다.
 * 저장소를 바꾸면서 그 문제 자체가 사라졌습니다.
 * (ARCHITECTURE.md §6-A — 이제 그 계산은 talkstack-api 에만 적용됩니다)
 *
 * <p>멱등성은 2중입니다. 아래 사전 조회가 빠른 경로이고, 동시 재전송은
 * {@code uk_room_client_msg} 유니크 인덱스가 막습니다.
 */
@Service
@RequiredArgsConstructor
public class MessageCommandService {

    private final SeqAllocator seqAllocator;
    private final MessageRepository messageRepository;
    private final MessageEventPublisher eventPublisher;
    private final ReadReceiptService readReceiptService;
    private final RoomMemberPort roomMemberPort;

    public SendResult send(SendCommand command) {
        // 0) 방 참여자 확인 — 남의 방에 못 쓰게 막고, 동시에 fanout 대상을 얻습니다
        List<Long> memberIds = roomMemberPort.findActiveMemberIds(command.roomId());
        if (!memberIds.contains(command.senderId())) {
            throw new BusinessException(ErrorCode.NOT_ROOM_MEMBER);
        }

        // 1) 멱등성 빠른 경로 — 재전송이면 기존 결과를 그대로 돌려줍니다
        var existing = messageRepository.findByClientMessageId(
                command.roomId(), command.clientMessageId());
        if (existing.isPresent()) {
            return duplicated(existing.get());
        }

        // 2) seq 발번 (Redis Lua, 원자적)
        long seq = seqAllocator.next(command.roomId());

        Message message = Message.create(
                command.roomId(), seq, command.senderId(), command.type(),
                command.content(), command.attachment(), command.clientMessageId());

        // 3) 저장 — 단일 도큐먼트 insert
        try {
            messageRepository.save(message);
        } catch (DuplicateMessageException e) {
            // 동시 재전송이 유니크 인덱스에 걸린 경우. 발번한 seq 는 버려집니다.
            // seq 에 구멍이 생기지만 단조 증가는 유지되므로 delta sync 에 문제없습니다.
            return messageRepository
                    .findByClientMessageId(command.roomId(), command.clientMessageId())
                    .map(this::duplicated)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR));
        }

        // 4) 참여자 전원이 읽음 집합에 있어야 미읽음 수가 맞습니다.
        //    한 번도 읽지 않은 사람이 빠지면 그만큼 적게 세어집니다.
        readReceiptService.ensureMembers(command.roomId(), memberIds);

        //    발신자를 읽은 것으로 처리합니다.
        //    이벤트 발행보다 먼저 해야 아래 unreadCount 에서 발신자가 빠집니다.
        readReceiptService.markSelfRead(command.roomId(), command.senderId(), seq);

        // 5) 이벤트 발행 (Kafka, 논블로킹)
        //    발행이 실패해도 저장을 되돌리지 않습니다 — 실시간 전달만 못 할 뿐,
        //    수신자가 재접속하면 delta sync 로 따라잡습니다.
        eventPublisher.publishMessageCreated(message, memberIds);

        long unread = readReceiptService.unreadCount(command.roomId(), seq);
        return new SendResult(message, unread, false);
    }

    private SendResult duplicated(Message message) {
        long unread = readReceiptService.unreadCount(message.roomId(), message.seq());
        return new SendResult(message, unread, true);
    }
}
