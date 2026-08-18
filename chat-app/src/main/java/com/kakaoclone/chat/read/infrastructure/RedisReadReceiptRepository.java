package com.kakaoclone.chat.read.infrastructure;

import com.kakaoclone.chat.domain.read.ReadReceiptRepository;
import com.kakaoclone.common.redis.RedisKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;

/**
 * 읽음 상태를 Redis Sorted Set 으로 관리합니다.
 *
 * <pre>
 *   room:{roomId}:read   member = userId,  score = 마지막으로 읽은 seq
 * </pre>
 *
 * <p>이 자료구조 덕분에 <b>미읽음 인원 수를 O(log N)</b> 에 구합니다.
 * {@code ZCOUNT key -inf (seq} 한 번이면 끝이라 200명 방에서도 멤버를 순회하지 않습니다.
 */
@Repository
@RequiredArgsConstructor
public class RedisReadReceiptRepository implements ReadReceiptRepository {

    private final StringRedisTemplate redis;
    private final RedisScript<Long> markReadScript;

    @Override
    public boolean markRead(long roomId, long userId, long seq) {
        Long changed = redis.execute(markReadScript,
                List.of(RedisKeys.roomRead(roomId)),
                String.valueOf(userId), String.valueOf(seq));
        return changed != null && changed == 1L;
    }

    /**
     * {@code seq} 를 아직 읽지 않은 인원 = score 가 {@code seq} 미만인 멤버 수.
     *
     * <p>score {@code >= seq} 인 사람은 이미 그 메시지를 봤다는 뜻입니다.
     */
    @Override
    public long unreadCount(long roomId, long seq) {
        Long count = redis.opsForZSet().count(
                RedisKeys.roomRead(roomId),
                Double.NEGATIVE_INFINITY,
                (double) seq - 1);          // [-inf, seq-1] = seq 미만
        return count == null ? 0L : count;
    }

    @Override
    public long minReadSeq(long roomId) {
        Set<ZSetOperations.TypedTuple<String>> lowest =
                redis.opsForZSet().rangeWithScores(RedisKeys.roomRead(roomId), 0, 0);

        if (lowest == null || lowest.isEmpty()) {
            return 0L;
        }
        Double score = lowest.iterator().next().getScore();
        return score == null ? 0L : score.longValue();
    }

    @Override
    public long readSeqOf(long roomId, long userId) {
        Double score = redis.opsForZSet().score(RedisKeys.roomRead(roomId), String.valueOf(userId));
        return score == null ? 0L : score.longValue();
    }

    @Override
    public void initMember(long roomId, long userId) {
        // 이미 있으면 덮어쓰지 않습니다 — 재입장 시 읽음 위치가 0으로 되돌아가면 안 됩니다
        redis.opsForZSet().addIfAbsent(RedisKeys.roomRead(roomId), String.valueOf(userId), 0d);
    }

    @Override
    public long memberCount(long roomId) {
        Long size = redis.opsForZSet().size(RedisKeys.roomRead(roomId));
        return size == null ? 0L : size;
    }

    @Override
    public void removeMember(long roomId, long userId) {
        redis.opsForZSet().remove(RedisKeys.roomRead(roomId), String.valueOf(userId));
    }
}
