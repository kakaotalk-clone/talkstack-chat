package com.kakaoclone.chat.consumer.push;

import com.kakaoclone.protocol.event.PushRequired;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 미접속자에게 보낼 Web Push 요청을 발행합니다.
 *
 * <p>실제 발송은 talkstack-api 가 합니다 — 구독 정보(endpoint·키)가 {@code kakao_core} 에
 * 있고, 저장소를 넘나들지 않는다는 규칙 때문입니다. 여기서는 "누구에게 보내야 하는가"
 * 만 판단합니다. 그 판단에 필요한 세션 레지스트리는 이미 fanout 이 들고 있습니다.
 *
 * <p>알림 문구에 필요한 방 제목·발신자 이름도 {@code kakao_core} 에만 있으므로
 * id 만 실어 보내고 talkstack-api 가 완성합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PushRequestPublisher {

    public static final String TOPIC = "push.required";

    private final KafkaTemplate<String, byte[]> kafkaTemplate;

    public void publish(List<Long> offlineUserIds, long roomId, long senderId,
                        long seq, String preview) {
        if (offlineUserIds.isEmpty()) {
            return;
        }

        offlineUserIds.forEach(userId -> {
            byte[] payload = PushRequired.newBuilder()
                    .setUserId(userId)
                    .setRoomId(roomId)
                    .setSenderId(senderId)
                    .setSeq(seq)
                    .setPreview(preview == null ? "" : preview)
                    .setOccurredAt(System.currentTimeMillis())
                    .build()
                    .toByteArray();

            // 파티션 키가 userId 입니다 — 메시지 fanout(roomId)과 다릅니다.
            // 같은 사람에게 가는 알림이 순서대로 처리돼야 "안 읽은 개수" 가 뒤집히지 않습니다.
            kafkaTemplate.send(TOPIC, String.valueOf(userId), payload)
                    .whenComplete((r, ex) -> {
                        if (ex != null) {
                            log.error("push.required 발행 실패: user={}, room={}", userId, roomId, ex);
                        }
                    });
        });
    }
}
