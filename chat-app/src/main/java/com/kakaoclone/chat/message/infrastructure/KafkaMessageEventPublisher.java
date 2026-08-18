package com.kakaoclone.chat.message.infrastructure;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code message.created} 토픽으로 발행합니다.
 *
 * <p>파티션 키를 {@code roomId} 로 두면 같은 방의 이벤트가 같은 파티션에 들어가
 * <b>순서가 보장</b>됩니다. 이게 fanout 순서 역전을 막습니다.
 *
 * <p>{@code send()} 의 Future 를 기다리지 않습니다. 기다리면 요청 스레드가
 * 브로커 왕복(수십 ms) 동안 묶여 처리량이 그만큼 떨어집니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaMessageEventPublisher implements MessageEventPublisher {

    public static final String TOPIC_MESSAGE_CREATED = "message.created";
    public static final String TOPIC_READ_UPDATED = "read.updated";
    public static final String TOPIC_MESSAGE_DELETED = "message.deleted";

    private final KafkaTemplate<String, byte[]> kafkaTemplate;
    private final MessageEventSerializer serializer;

    @Override
    public void publishMessageDeleted(long roomId, long seq, long deletedBy,
                                      java.util.List<Long> memberIds) {
        byte[] payload = com.kakaoclone.protocol.event.MessageDeleted.newBuilder()
                .setRoomId(roomId)
                .setSeq(seq)
                .setDeletedBy(deletedBy)
                .addAllMemberIds(memberIds)
                .setOccurredAt(System.currentTimeMillis())
                .build()
                .toByteArray();

        kafkaTemplate.send(TOPIC_MESSAGE_DELETED, String.valueOf(roomId), payload)
                .whenComplete((r, ex) -> {
                    if (ex != null) {
                        log.error("message.deleted 발행 실패: room={}, seq={}", roomId, seq, ex);
                    }
                });
    }

    @Override
    public void publishReadUpdated(long roomId, long userId, long seq, long minReadSeq,
                                   java.util.List<Long> memberIds) {
        // 파티션 키도 roomId — 같은 방의 메시지·읽음이 같은 파티션에 들어가
        // 컨슈머에서 순서가 뒤집히지 않습니다.
        byte[] payload = com.kakaoclone.protocol.event.ReadUpdatedEvent.newBuilder()
                .setRoomId(roomId)
                .setUserId(userId)
                .setSeq(seq)
                .setMinReadSeq(minReadSeq)
                .addAllMemberIds(memberIds)
                .setOccurredAt(System.currentTimeMillis())
                .build()
                .toByteArray();

        kafkaTemplate.send(TOPIC_READ_UPDATED, String.valueOf(roomId), payload)
                .whenComplete((r, ex) -> {
                    if (ex != null) {
                        log.error("read.updated 발행 실패: room={}, user={}", roomId, userId, ex);
                    }
                });
    }

    @Override
    public void publishMessageCreated(Message message, java.util.List<Long> memberIds) {
        String partitionKey = String.valueOf(message.roomId());

        kafkaTemplate.send(TOPIC_MESSAGE_CREATED, partitionKey, serializer.serialize(message, memberIds))
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        // 발행 실패는 메시지 저장 자체를 되돌리지 않습니다.
                        // 수신자에게 실시간 전달이 안 될 뿐, 재접속 sync 로 복구됩니다.
                        log.error("message.created 발행 실패: room={}, seq={}",
                                message.roomId(), message.seq(), ex);
                    }
                });
    }
}
