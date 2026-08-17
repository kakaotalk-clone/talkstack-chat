package com.kakaoclone.chat.consumer.fanout;

import com.google.protobuf.InvalidProtocolBufferException;
import com.kakaoclone.protocol.event.ReadUpdatedEvent;
import com.kakaoclone.protocol.ws.FrameType;
import com.kakaoclone.protocol.ws.ReadUpdated;
import com.kakaoclone.protocol.ws.WsFrame;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * {@code read.updated} → 다른 참여자에게 릴레이.
 *
 * <p>이걸 해야 발신자 화면의 "1" 이 사라집니다. 읽은 사람 본인은 gateway 가
 * 이미 응답으로 알려줬으므로 제외합니다.
 *
 * <p>메시지 fanout 과 같은 경로를 씁니다 — 세션 레지스트리로 접속자를 찾고
 * 해당 게이트웨이 채널로만 보냅니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReadUpdatedConsumer {

    private final SessionLocator sessionLocator;
    private final GatewayRelayer relayer;

    @KafkaListener(topics = "read.updated", groupId = "chat-fanout")
    public void onReadUpdated(ConsumerRecord<String, byte[]> record, Acknowledgment ack) {
        ReadUpdatedEvent event;
        try {
            event = ReadUpdatedEvent.parseFrom(record.value());
        } catch (InvalidProtocolBufferException e) {
            log.error("read.updated 파싱 실패 — 건너뜁니다: offset={}", record.offset(), e);
            ack.acknowledge();
            return;
        }

        try {
            fanout(event);
            ack.acknowledge();
        } catch (RuntimeException e) {
            log.error("읽음 fanout 실패 — 재처리 대상: room={}, user={}",
                    event.getRoomId(), event.getUserId(), e);
            throw e;
        }
    }

    private void fanout(ReadUpdatedEvent event) {
        Map<Long, Set<String>> online = sessionLocator.locate(event.getMemberIdsList());
        if (online.isEmpty()) {
            return;
        }

        byte[] payload = WsFrame.newBuilder()
                .setV(1)
                .setT(FrameType.READ_UPDATED)
                .setReadUpdated(ReadUpdated.newBuilder()
                        .setRoomId(event.getRoomId())
                        .setUserId(event.getUserId())
                        .setSeq(event.getSeq())
                        .setMinReadSeq(event.getMinReadSeq()))
                .build()
                .toByteArray();

        online.forEach((userId, gatewayIds) -> {
            // 읽은 본인에게는 보내지 않습니다 — gateway 가 이미 응답으로 알려줬습니다
            if (userId == event.getUserId()) {
                return;
            }
            relayer.relay(gatewayIds, userId, payload);
        });
    }
}
