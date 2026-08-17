package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageRepository;
import com.kakaoclone.chat.domain.message.MessageType;
import com.kakaoclone.chat.support.ChatIntegrationTestSupport;
import com.kakaoclone.common.redis.RedisKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * seq 발번의 동시성·복구를 검증합니다.
 *
 * <p>seq 는 이 시스템 전체의 기준점입니다. 중복되면 메시지가 덮어써지고,
 * 되돌아가면 클라이언트의 delta sync 가 통째로 깨집니다.
 */
@DisplayName("seq 발번")
class SeqAllocatorConcurrencyTest extends ChatIntegrationTestSupport {

    private static final long ROOM_ID = 42L;

    @Autowired
    SeqAllocator seqAllocator;
    @Autowired
    StringRedisTemplate redis;
    @Autowired
    MongoTemplate mongoTemplate;
    @Autowired
    MessageRepository messageRepository;

    @BeforeEach
    void clean() {
        redis.delete(RedisKeys.roomSeq(ROOM_ID));
        redis.delete(RedisKeys.roomSeq(99L));
        mongoTemplate.remove(new Query(Criteria.where("r").in(ROOM_ID, 99L)), "messages");
    }

    @Test
    void 동시에_1000번_발번해도_중복도_누락도_없다() throws Exception {
        int total = 1000;
        ExecutorService pool = Executors.newFixedThreadPool(50);
        CountDownLatch latch = new CountDownLatch(total);
        List<Long> results = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < total; i++) {
            pool.submit(() -> {
                try {
                    results.add(seqAllocator.next(ROOM_ID));
                } finally {
                    latch.countDown();
                }
            });
        }
        assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        pool.shutdown();

        assertThat(results).hasSize(total);
        assertThat(Set.copyOf(results)).hasSize(total);              // 중복 없음
        assertThat(results).containsExactlyInAnyOrderElementsOf(     // 누락 없음
                LongStream.rangeClosed(1, total).boxed().toList());
    }

    /**
     * ★ Redis 가 재시작되면 INCR 이 1부터 다시 시작합니다.
     *
     * <p>그대로 두면 seq 가 되돌아가 히스토리가 깨지는데, 개발 중에는 절대
     * 재현되지 않습니다. seq_allocate.lua 의 복구 분기를 검증합니다.
     */
    @Test
    void Redis_가_초기화되어도_저장된_마지막_seq_부터_이어간다() {
        seed(ROOM_ID, 500L);
        redis.delete(RedisKeys.roomSeq(ROOM_ID));      // Redis 재시작 시뮬레이션

        assertThat(seqAllocator.next(ROOM_ID)).isEqualTo(501L);   // 1 이 아니라 501
        assertThat(seqAllocator.next(ROOM_ID)).isEqualTo(502L);
    }

    @Test
    void 새_방은_1부터_시작한다() {
        assertThat(seqAllocator.next(ROOM_ID)).isEqualTo(1L);
        assertThat(seqAllocator.next(ROOM_ID)).isEqualTo(2L);
    }

    @Test
    void 방마다_seq_가_독립적이다() {
        seqAllocator.next(ROOM_ID);
        seqAllocator.next(ROOM_ID);

        assertThat(seqAllocator.next(99L)).isEqualTo(1L);   // 다른 방은 영향 없음
    }

    private void seed(long roomId, long seq) {
        messageRepository.save(Message.create(
                roomId, seq, 7L, MessageType.TEXT, "seed", null, "seed-" + seq));
    }
}
