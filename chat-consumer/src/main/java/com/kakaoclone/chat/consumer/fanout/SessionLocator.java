package com.kakaoclone.chat.consumer.fanout;

import com.kakaoclone.common.redis.RedisKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * "이 유저들이 어느 게이트웨이에 붙어 있는가"를 Redis 세션 레지스트리에서 조회합니다.
 *
 * <p>이 조회가 게이트웨이 수평 확장의 핵심입니다. 전체 노드에 브로드캐스트하지 않고
 * <b>실제로 수신자가 붙어 있는 노드에만</b> 릴레이하므로, 게이트웨이를 100대로 늘려도
 * 릴레이 부하가 늘지 않습니다.
 */
@Component
@RequiredArgsConstructor
public class SessionLocator {

    private final StringRedisTemplate redis;

    /**
     * @return 접속 중인 유저 → 그 유저가 붙어 있는 게이트웨이 id 집합.
     *         미접속자는 결과에 없습니다(= Web Push 대상).
     */
    public Map<Long, Set<String>> locate(List<Long> userIds) {
        return userIds.stream()
                .distinct()
                .map(userId -> Map.entry(userId, gatewaysOf(userId)))
                .filter(e -> !e.getValue().isEmpty())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private Set<String> gatewaysOf(long userId) {
        Set<String> entries = redis.opsForSet().members(RedisKeys.userConns(userId));
        if (entries == null || entries.isEmpty()) {
            return Set.of();
        }
        // 엔트리는 "{gatewayId}:{connId}" 형태. 같은 노드에 여러 기기가 붙어 있으면
        // 노드 기준으로 한 번만 보냅니다 — 게이트웨이가 자기 로컬 맵에서 펼칩니다.
        return entries.stream()
                .map(SessionLocator::gatewayIdOf)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static String gatewayIdOf(String entry) {
        int idx = entry.indexOf(':');
        return idx < 0 ? entry : entry.substring(0, idx);
    }
}
