package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.DuplicateMessageException;
import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageEventPublisher;
import com.kakaoclone.chat.domain.message.MessageRepository;
import com.kakaoclone.chat.read.application.ReadReceiptService;
import com.kakaoclone.common.error.BusinessException;
import com.kakaoclone.common.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 메시지 전송 유스케이스.
 *
 * <p><b>이 클래스에 {@code @Transactional} 이 없는 것은 의도된 설계입니다.</b>
 * seq 발번(Redis) · 이벤트 발행(Kafka) · 미읽음 계산(Redis) 이 모두 외부 호출인데,
 * 이들을 트랜잭션으로 감싸면 DB 커넥션을 그 시간 내내 붙잡습니다.
 * DB 쓰기는 {@link MessageWriter} 안에서만 일어나고 3ms 안에 끝납니다.
 *
 * <pre>
 *   트랜잭션 안에 외부 호출을 넣으면:
 *     DB 점유 3ms → 48ms  ⇒  필요 커넥션 4.5개 → 72개  ⇒  풀 고갈
 * </pre>
 *
 * ArchUnit 의 {@code NO_EXTERNAL_CALL_IN_TRANSACTION} 규칙이 이를 강제합니다.
 * (ARCHITECTURE.md §6-A)
 */
@Service
@RequiredArgsConstructor
public class MessageCommandService {

    private final SeqAllocator seqAllocator;
    private final MessageWriter messageWriter;
    private final MessageRepository messageRepository;
    private final MessageEventPublisher eventPublisher;
    private final ReadReceiptService readReceiptService;

    public SendResult send(SendCommand command) {
        // 1) 멱등성 빠른 경로 — 재전송이면 기존 결과를 그대로 돌려줍니다
        var existing = messageRepository.findByClientMessageId(
                command.roomId(), command.clientMessageId());
        if (existing.isPresent()) {
            return duplicated(existing.get());
        }

        // 2) seq 발번 (Redis, 트랜잭션 밖)
        long seq = seqAllocator.next(command.roomId());

        Message message = Message.create(
                command.roomId(), seq, command.senderId(), command.type(),
                command.content(), command.attachment(), command.clientMessageId());

        // 3) DB 쓰기 — 여기만 트랜잭션
        try {
            messageWriter.write(message);
        } catch (DuplicateMessageException e) {
            // 동시 재전송이 유니크 제약에 걸린 경우. 발번한 seq 는 버려집니다
            // (seq 에 구멍이 생기지만 단조 증가는 유지되므로 sync 에 문제없습니다)
            return messageRepository
                    .findByClientMessageId(command.roomId(), command.clientMessageId())
                    .map(this::duplicated)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR));
        }

        // 4) 이벤트 발행 (Kafka, 트랜잭션 밖 · 논블로킹)
        eventPublisher.publishMessageCreated(message);

        long unread = readReceiptService.unreadCount(command.roomId(), seq);
        return new SendResult(message, unread, false);
    }

    private SendResult duplicated(Message message) {
        long unread = readReceiptService.unreadCount(message.roomId(), message.seq());
        return new SendResult(message, unread, true);
    }
}
