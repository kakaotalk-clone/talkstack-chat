package com.kakaoclone.chat.consumer.fanout;

import com.google.protobuf.InvalidProtocolBufferException;
import com.kakaoclone.protocol.event.MessageCreated;
import com.kakaoclone.protocol.ws.FrameType;
import com.kakaoclone.protocol.ws.Msg;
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
 * {@code message.created} → 수신자가 붙어 있는 게이트웨이로 릴레이.
 *
 * <p>이 프로세스가 chat-app 과 분리된 이유는 <b>부하 특성이 다르기</b> 때문입니다.
 * 메시지 저장은 1건당 1회지만 fanout 은 참여자 수만큼 일이 늘어납니다.
 * 200명 방에 메시지 하나가 오면 여기서는 200배의 일이 생깁니다.
 * 따로 떼어놔야 독립적으로 스케일할 수 있습니다.
 *
 * <p>파티션 키가 {@code roomId} 라 같은 방의 이벤트는 같은 파티션에 들어갑니다.
 * 한 파티션은 컨슈머 하나가 순서대로 처리하므로 <b>방 안에서 메시지 순서가 뒤집히지 않습니다.</b>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MessageCreatedConsumer {

    private final SessionLocator sessionLocator;
    private final GatewayRelayer relayer;

    @KafkaListener(topics = "message.created", groupId = "chat-fanout")
    public void onMessageCreated(ConsumerRecord<String, byte[]> record, Acknowledgment ack) {
        MessageCreated event;
        try {
            event = MessageCreated.parseFrom(record.value());
        } catch (InvalidProtocolBufferException e) {
            // 해석 못 하는 이벤트를 재시도해봐야 영원히 실패합니다.
            // ack 하고 넘어가되 로그는 ERROR 로 남깁니다 (스키마 불일치 신호).
            log.error("message.created 파싱 실패 — 건너뜁니다: offset={}", record.offset(), e);
            ack.acknowledge();
            return;
        }

        try {
            fanout(event);
            ack.acknowledge();
        } catch (RuntimeException e) {
            // ack 하지 않으면 재처리됩니다. Redis 일시 장애 같은 경우 재시도가 맞습니다.
            log.error("fanout 실패 — 재처리 대상: room={}, seq={}",
                    event.getMessage().getRoomId(), event.getMessage().getSeq(), e);
            throw e;
        }
    }

    private void fanout(MessageCreated event) {
        var message = event.getMessage();

        // 접속 중인 수신자만 남습니다. 미접속자는 Web Push 대상 (Phase 3).
        Map<Long, Set<String>> online = sessionLocator.locate(event.getMemberIdsList());

        if (online.isEmpty()) {
            log.debug("접속 중인 수신자 없음: room={}, seq={}", message.getRoomId(), message.getSeq());
            return;
        }

        // 프레임은 한 번만 만들어 재사용합니다.
        // 수신자마다 만들면 200명 방에서 직렬화를 200번 하게 됩니다.
        byte[] payload = WsFrame.newBuilder()
                .setV(1)
                .setT(FrameType.MSG)
                .setMsg(Msg.newBuilder()
                        .setMessage(message)
                        // 미읽음 수는 게이트웨이가 채웁니다 — 수신자마다 다르고,
                        // 여기서 계산하면 Redis 왕복이 수신자 수만큼 늘어납니다.
                        .setUnreadCount(0))
                .build()
                .toByteArray();

        online.forEach((userId, gatewayIds) -> {
            // 발신자에게는 이미 ACK 를 보냈으므로 MSG 를 또 보내지 않습니다.
            // 보내면 클라이언트에 같은 메시지가 두 번 그려집니다.
            if (userId == message.getSenderId()) {
                return;
            }
            relayer.relay(gatewayIds, userId, payload);
        });

        log.debug("fanout 완료: room={}, seq={}, 대상 {}명",
                message.getRoomId(), message.getSeq(), online.size());
    }
}
