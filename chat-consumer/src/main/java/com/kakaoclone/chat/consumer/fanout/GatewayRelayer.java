package com.kakaoclone.chat.consumer.fanout;

import com.kakaoclone.common.redis.RedisKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.Set;

/**
 * 게이트웨이 노드별 Redis Pub/Sub 채널({@code gw.{gatewayId}})로 릴레이합니다.
 *
 * <p>Kafka 가 아니라 Redis Pub/Sub 인 이유:
 * 이 구간은 <b>영속성이 필요 없습니다.</b> 수신자가 그 순간 접속해 있지 않으면
 * 어차피 의미가 없고, 재접속하면 delta sync 로 따라잡습니다.
 * at-most-once 로 충분한 대신 지연이 훨씬 낮습니다.
 *
 * <p>반대로 {@code message.created} 는 Kafka 입니다 — 재처리·순서 보장·백프레셔가
 * 필요하기 때문입니다. 두 구간의 요구가 달라서 다른 도구를 씁니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GatewayRelayer {

    private final StringRedisTemplate redis;

    /**
     * @param payload 게이트웨이가 그대로 소켓에 밀 수 있는 protobuf 바이트.
     *                Redis Pub/Sub 는 문자열 채널이므로 Base64 로 감쌉니다 —
     *                바이너리를 그대로 실으면 인코딩에 따라 깨집니다.
     */
    public void relay(Set<String> gatewayIds, long userId, byte[] payload) {
        String encoded = userId + ":" + Base64.getEncoder().encodeToString(payload);

        gatewayIds.forEach(gatewayId -> {
            Long received = redis.convertAndSend(RedisKeys.gatewayChannel(gatewayId), encoded);
            if (received == null || received == 0) {
                // 구독자가 없다 = 그 사이 게이트웨이가 내려갔다.
                // TTL 로 정리되기 전의 유령 엔트리이므로 오류가 아닙니다.
                log.debug("릴레이 구독자 없음: gw={}, user={}", gatewayId, userId);
            }
        });
    }
}
