package com.kakaoclone.chat.consumer.fanout;

import com.google.protobuf.InvalidProtocolBufferException;
import com.kakaoclone.chat.consumer.push.PushRequestPublisher;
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

import java.util.List;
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
    private final PushRequestPublisher pushPublisher;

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

        // 접속 중인 수신자만 남습니다.
        Map<Long, Set<String>> online = sessionLocator.locate(event.getMemberIdsList());

        if (online.isEmpty()) {
            log.debug("접속 중인 수신자 없음: room={}, seq={}", message.getRoomId(), message.getSeq());
            notifyOffline(event, online);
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

        // ★ 실시간 릴레이를 <b>끝낸 뒤에</b> 푸시를 발행합니다.
        //   순서를 바꾸면 푸시 발행이 실패했을 때 예외가 위로 올라가
        //   접속 중인 사람에게 갈 메시지까지 못 가고, 재처리되면서
        //   같은 메시지가 두 번 그려집니다. 실시간 전달이 우선입니다.
        notifyOffline(event, online);
    }

    /**
     * 미접속자에게 Web Push 요청을 발행합니다.
     *
     * <p>발신자는 제외합니다 — 자기가 보낸 메시지를 알림으로 받으면 이상합니다.
     * 판단에 쓰는 세션 레지스트리는 fanout 이 이미 조회했으므로 추가 비용이 없습니다.
     *
     * <p>실패해도 예외를 올리지 않습니다. 알림은 늦으면 가치가 없어서 재처리할 이유가
     * 없고, 여기서 던지면 이미 성공한 실시간 릴레이까지 되돌아갑니다.
     */
    private void notifyOffline(MessageCreated event, Map<Long, Set<String>> online) {
        var message = event.getMessage();
        List<Long> offline = event.getMemberIdsList().stream()
                .filter(id -> id != message.getSenderId())
                .filter(id -> !online.containsKey(id))
                .toList();
        try {
            pushPublisher.publish(offline, message.getRoomId(), message.getSenderId(),
                    message.getSeq(), event.getPreview());
        } catch (RuntimeException e) {
            log.error("push.required 발행 실패(메시지 전달에는 영향 없음): room={}, seq={}",
                    message.getRoomId(), message.getSeq(), e);
        }
    }
}
