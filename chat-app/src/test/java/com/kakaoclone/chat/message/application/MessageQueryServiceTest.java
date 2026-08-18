package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageRepository;
import com.kakaoclone.chat.domain.message.MessageType;
import com.kakaoclone.chat.support.ChatIntegrationTestSupport;
import com.kakaoclone.common.error.BusinessException;
import com.kakaoclone.common.error.ErrorCode;
import com.kakaoclone.common.redis.RedisKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 과거 메시지 페이징.
 *
 * <p><b>이게 없으면 200건 넘게 밀린 방은 영영 빈 화면입니다.</b>
 * {@code sync} 가 {@code requiresFullReload=true} 와 함께 메시지 0건을 주는데,
 * 클라이언트가 과거를 가져올 수단이 없기 때문입니다.
 * 마지막 테스트가 그 회복 경로를 통째로 검증합니다.
 */
@DisplayName("메시지 페이징")
class MessageQueryServiceTest extends ChatIntegrationTestSupport {

    private static final long ROOM_ID = 777L;
    private static final long MEMBER = 10L;
    private static final long OUTSIDER = 99L;

    @Autowired
    MessageQueryService queryService;
    @Autowired
    MessageRepository messageRepository;
    @Autowired
    StringRedisTemplate redis;
    @Autowired
    MongoTemplate mongo;

    @BeforeEach
    void clean() {
        mongo.getCollection("messages").deleteMany(new org.bson.Document("r", ROOM_ID));

        // 방 멤버를 캐시에 심습니다. 없으면 talkstack-api gRPC 를 부르려다 실패합니다.
        redis.delete(RedisKeys.roomMembers(ROOM_ID));
        redis.opsForSet().add(RedisKeys.roomMembers(ROOM_ID), String.valueOf(MEMBER));
    }

    private void given(int count) {
        for (int seq = 1; seq <= count; seq += 1) {
            messageRepository.save(Message.create(
                    ROOM_ID, seq, MEMBER, MessageType.TEXT, "m" + seq, null, "c-" + seq));
        }
    }

    @Test
    void 커서가_0이면_최신부터_내려온다() {
        given(120);

        var page = queryService.loadHistory(ROOM_ID, MEMBER, 0, 50);

        // seq DESC — 위로 스크롤하는 UI 는 앞쪽부터 붙이므로 이 순서가 자연스럽습니다
        assertThat(page.messages()).hasSize(50);
        assertThat(page.messages().get(0).seq()).isEqualTo(120);
        assertThat(page.messages().get(49).seq()).isEqualTo(71);
        assertThat(page.hasMore()).isTrue();
    }

    @Test
    void 커서로_그_이전을_이어서_가져온다() {
        given(120);

        var first = queryService.loadHistory(ROOM_ID, MEMBER, 0, 50);
        long cursor = first.messages().get(first.messages().size() - 1).seq();
        var second = queryService.loadHistory(ROOM_ID, MEMBER, cursor, 50);

        // 경계가 겹치거나 비면 화면에 중복/구멍이 생깁니다
        assertThat(second.messages().get(0).seq()).isEqualTo(cursor - 1);
        assertThat(second.messages()).extracting(Message::seq).doesNotContain(cursor);
    }

    @Test
    void 마지막_페이지에서는_hasMore_가_false() {
        given(30);

        var page = queryService.loadHistory(ROOM_ID, MEMBER, 0, 50);

        assertThat(page.messages()).hasSize(30);
        assertThat(page.hasMore()).isFalse();
    }

    /**
     * ★ 조회 경로에 참여자 검증이 빠지기 쉽습니다.
     *
     * <p>전송에는 있는데 조회에는 없으면, roomId 를 바꿔가며 남의 대화를
     * 그대로 읽을 수 있습니다.
     */
    @Test
    void 방_참여자가_아니면_거부된다() {
        given(10);

        assertThatThrownBy(() -> queryService.loadHistory(ROOM_ID, OUTSIDER, 0, 50))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.NOT_ROOM_MEMBER);
    }

    @Test
    void limit_은_SYNC_LIMIT_을_넘지_못한다() {
        given(210);

        // 클라이언트가 999 를 보내도 서버가 상한을 강제합니다.
        // 안 그러면 프레임 하나가 수 MB 가 됩니다.
        var page = queryService.loadHistory(ROOM_ID, MEMBER, 0, 999);

        assertThat(page.messages()).hasSize(MessageQueryService.SYNC_LIMIT);
    }

    /**
     * ★ 이번 수정의 핵심 — 회복 경로가 실제로 뚫려 있는지.
     */
    @Test
    void sync_가_포기한_방을_페이징으로_따라잡을_수_있다() {
        given(MessageQueryService.SYNC_LIMIT + 10);

        // 새 기기라 로컬 캐시가 비어 있음 → lastSeq 0
        var delta = queryService.sync(ROOM_ID, 0);

        assertThat(delta.requiresFullReload()).isTrue();
        assertThat(delta.messages()).isEmpty();   // 여기서 끝나면 빈 화면입니다

        // 회복: 최신 페이지부터 거슬러 올라가며 전부 받아옵니다
        List<Message> collected = new java.util.ArrayList<>();
        long cursor = 0;
        boolean hasMore = true;
        while (hasMore) {
            var page = queryService.loadHistory(ROOM_ID, MEMBER, cursor, 50);
            collected.addAll(page.messages());
            hasMore = page.hasMore();
            cursor = page.messages().get(page.messages().size() - 1).seq();
        }

        assertThat(collected).hasSize(MessageQueryService.SYNC_LIMIT + 10);
        assertThat(collected).extracting(Message::seq)
                .containsExactlyElementsOf(
                        java.util.stream.LongStream.rangeClosed(1, MessageQueryService.SYNC_LIMIT + 10)
                                .boxed()
                                .sorted(java.util.Comparator.reverseOrder())
                                .toList());
    }
}
