package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.MessageRepository;
import com.kakaoclone.common.redis.RedisKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 방 단위 메시지 순번 발번.
 *
 * <p>{@code INCR room:{roomId}:seq} 는 원자적이고, <b>방 단위</b>라 Redis Cluster 에서
 * 자연스럽게 분산됩니다. 전역 단일 카운터가 아니므로 병목이 생기지 않습니다.
 *
 * <p>문제는 Redis 재시작입니다. 키가 사라지면 {@code INCR} 이 1부터 다시 시작하고,
 * seq 가 되돌아가면 클라이언트의 delta sync 가 통째로 깨집니다. 그래서
 * "첫 발번일 때만 DB 의 마지막 seq 에서 이어받는" 복구 로직이 필요한데,
 * 판단과 갱신 사이에 경쟁이 생기므로 Lua 로 원자화했습니다.
 *
 * @see com.kakaoclone.common.redis.LuaScripts#SEQ_ALLOCATE
 */
@Component
@RequiredArgsConstructor
public class SeqAllocator {

    private final StringRedisTemplate redis;
    private final RedisScript<Long> seqAllocateScript;
    private final MessageRepository messageRepository;

    public long next(long roomId) {
        // 복구용 값. chat_rooms 단일 행 조회라 0.2ms 수준입니다.
        // Phase 4 에서 로컬 캐시를 붙여 제거할 수 있습니다.
        long recovered = messageRepository.findMaxSeq(roomId);

        Long seq = redis.execute(seqAllocateScript,
                List.of(RedisKeys.roomSeq(roomId)),
                String.valueOf(recovered));

        if (seq == null) {
            throw new IllegalStateException("seq 발번 실패: roomId=" + roomId);
        }
        return seq;
    }
}
