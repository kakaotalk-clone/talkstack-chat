package com.kakaoclone.chat.consumer.fanout;

import com.google.protobuf.InvalidProtocolBufferException;
import com.kakaoclone.protocol.event.MessageDeleted;
import com.kakaoclone.protocol.ws.Deleted;
import com.kakaoclone.protocol.ws.FrameType;
import com.kakaoclone.protocol.ws.WsFrame;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * {@code message.deleted} → 방 참여자에게 릴레이.
 *
 * <p>받은 쪽은 그 seq 의 말풍선을 "삭제된 메시지입니다" 로 바꿉니다.
 * 지운 본인에게는 보내지 않습니다 — 이미 화면을 갱신했습니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MessageDeletedConsumer {

    private final SessionLocator sessionLocator;
    private final GatewayRelayer relayer;

    @KafkaListener(topics = "message.deleted", groupId = "chat-fanout")
    public void onMessageDeleted(ConsumerRecord<String, byte[]> record, Acknowledgment ack) {
        MessageDeleted event;
        try {
            event = MessageDeleted.parseFrom(record.value());
        } catch (InvalidProtocolBufferException e) {
            log.error("message.deleted 파싱 실패 — 건너뜁니다: offset={}", record.offset(), e);
            ack.acknowledge();
            return;
        }

        byte[] payload = WsFrame.newBuilder()
                .setV(1)
                .setT(FrameType.DELETED)
                .setDeleted(Deleted.newBuilder()
                        .setRoomId(event.getRoomId())
                        .setSeq(event.getSeq()))
                .build()
                .toByteArray();

        sessionLocator.locate(event.getMemberIdsList()).forEach((userId, gatewayIds) -> {
            if (userId == event.getDeletedBy()) {
                return;
            }
            relayer.relay(gatewayIds, userId, payload);
        });
        ack.acknowledge();
    }
}
