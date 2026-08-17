package com.kakaoclone.chat.read.application;

import com.kakaoclone.chat.support.ChatIntegrationTestSupport;
import com.kakaoclone.common.redis.RedisKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 카톡의 그 "1" 을 만드는 로직.
 *
 * <p>미읽음 인원 수는 Redis Sorted Set 의 {@code ZCOUNT} 로 O(log N) 에 구합니다.
 * 멤버를 순회하지 않으므로 200명 방에서도 비용이 같습니다.
 */
@DisplayName("읽음 처리")
class ReadReceiptServiceTest extends ChatIntegrationTestSupport {

    private static final long ROOM_ID = 42L;
    private static final long ALICE = 10L;
    private static final long BOB = 20L;
    private static final long CAROL = 30L;

    @Autowired
    ReadReceiptService service;
    @Autowired
    StringRedisTemplate redis;

    @BeforeEach
    void clean() {
        redis.delete(RedisKeys.roomRead(ROOM_ID));

        // 방 멤버를 캐시에 심어둡니다. 이게 없으면 읽음 전파가 kakao-api gRPC 를
        // 호출하려다 실패합니다 — 전파 실패는 읽음 처리를 막지 않도록 되어 있지만,
        // 여기서는 전파 경로까지 정상적으로 도는 상태를 만들어 검증합니다.
        redis.delete(RedisKeys.roomMembers(ROOM_ID));
        redis.opsForSet().add(RedisKeys.roomMembers(ROOM_ID),
                String.valueOf(ALICE), String.valueOf(BOB), String.valueOf(CAROL));
    }

    @Test
    void 미읽음_인원은_읽음위치가_해당_seq_보다_작은_멤버_수다() {
        service.markRead(ROOM_ID, ALICE, 100);
        service.markRead(ROOM_ID, BOB, 95);
        service.markRead(ROOM_ID, CAROL, 90);

        assertThat(service.unreadCount(ROOM_ID, 91)).isEqualTo(1);    // CAROL 만
        assertThat(service.unreadCount(ROOM_ID, 96)).isEqualTo(2);    // BOB, CAROL
        assertThat(service.unreadCount(ROOM_ID, 101)).isEqualTo(3);   // 전원
    }

    @Test
    void 자기가_읽은_위치의_메시지는_미읽음에서_빠진다() {
        service.markRead(ROOM_ID, ALICE, 100);

        // seq 100 을 읽었으므로 100 번 메시지는 이미 본 것
        assertThat(service.unreadCount(ROOM_ID, 100)).isZero();
        // 101 번은 아직 못 봄
        assertThat(service.unreadCount(ROOM_ID, 101)).isEqualTo(1);
    }

    /**
     * ★ 실전에서 실제로 터지는 케이스.
     *
     * <p>모바일 네트워크에서는 읽음 이벤트가 순서가 뒤바뀌어 도착합니다.
     * 단순 ZADD 로 짰다면 읽음 표시가 되돌아가는 버그가 납니다.
     */
    @Test
    void 늦게_도착한_오래된_읽음_이벤트는_무시된다() {
        service.markRead(ROOM_ID, ALICE, 100);

        var result = service.markRead(ROOM_ID, ALICE, 50);

        assertThat(result.changed()).isFalse();
        assertThat(service.unreadCount(ROOM_ID, 51)).isZero();   // 여전히 읽은 상태
    }

    @Test
    void 무시된_이벤트는_브로드캐스트하지_않는다() {
        service.markRead(ROOM_ID, ALICE, 100);

        // changed=false 면 gateway 는 READ_UPDATED 프레임을 보내지 않습니다.
        // 이게 읽음 이벤트 폭증을 억제하는 세 번째 장치입니다.
        assertThat(service.markRead(ROOM_ID, ALICE, 99).changed()).isFalse();
        assertThat(service.markRead(ROOM_ID, ALICE, 101).changed()).isTrue();
    }

    @Test
    void 방의_최소_읽음위치를_반환한다() {
        service.markRead(ROOM_ID, ALICE, 100);
        service.markRead(ROOM_ID, BOB, 95);
        service.markRead(ROOM_ID, CAROL, 90);

        assertThat(service.markRead(ROOM_ID, CAROL, 97).minReadSeq()).isEqualTo(95);
    }

    @Test
    void 방을_나가면_미읽음_계산에서_빠진다() {
        service.markRead(ROOM_ID, ALICE, 100);
        service.markRead(ROOM_ID, BOB, 10);
        assertThat(service.unreadCount(ROOM_ID, 50)).isEqualTo(1);   // BOB 이 안 읽음

        service.onLeave(ROOM_ID, BOB);

        // 나간 사람이 계속 잡히면 "1" 이 영영 사라지지 않습니다
        assertThat(service.unreadCount(ROOM_ID, 50)).isZero();
    }

    @Test
    void 재입장해도_읽음위치가_0으로_되돌아가지_않는다() {
        service.markRead(ROOM_ID, ALICE, 100);

        service.onJoin(ROOM_ID, ALICE);   // addIfAbsent 라 덮어쓰지 않음

        assertThat(service.unreadCount(ROOM_ID, 100)).isZero();
    }
}
