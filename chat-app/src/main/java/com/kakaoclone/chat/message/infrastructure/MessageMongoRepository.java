package com.kakaoclone.chat.message.infrastructure;

import com.kakaoclone.chat.domain.message.DuplicateMessageException;
import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 메시지 저장소 (MongoDB).
 *
 * <p><b>트랜잭션이 없습니다.</b> 메시지 저장은 단일 도큐먼트 쓰기이고 MongoDB 는
 * 도큐먼트 단위 원자성을 보장합니다. 초당 6,000건이 지나가는 이 경로에
 * 커넥션 풀 경합이 아예 없다는 뜻입니다 — ARCHITECTURE.md §6-A 에서 계산했던
 * HikariCP 고갈 문제가 이 경로에서는 발생하지 않습니다.
 *
 * <p>{@code MongoTemplate} 을 직접 씁니다. {@code MongoRepository} 인터페이스를
 * 상속하면 편하지만, 어떤 쿼리가 어떤 인덱스를 타는지가 코드에서 사라집니다.
 * 쓰기가 가장 많은 컬렉션이라 그게 보이는 편이 낫습니다.
 */
@Repository
@RequiredArgsConstructor
public class MessageMongoRepository implements MessageRepository {

    private static final String FIELD_ROOM = "r";
    private static final String FIELD_SEQ = "s";
    private static final String FIELD_CLIENT_MSG = "c";

    private final MongoTemplate mongoTemplate;

    @Override
    public Message save(Message message) {
        try {
            mongoTemplate.insert(MessageDocument.from(message));
            return message;
        } catch (DuplicateKeyException e) {
            // uk_room_client_msg 위반 = 동시 재전송.
            // 애플리케이션의 사전 조회는 빠른 경로일 뿐, 이 인덱스가 최종 방어선입니다.
            throw new DuplicateMessageException(message.roomId(), message.clientMessageId());
        }
    }

    @Override
    public Optional<Message> findByClientMessageId(long roomId, String clientMessageId) {
        Query query = Query.query(Criteria
                .where(FIELD_ROOM).is(roomId)
                .and(FIELD_CLIENT_MSG).is(clientMessageId));

        return Optional.ofNullable(mongoTemplate.findOne(query, MessageDocument.class))
                .map(MessageDocument::toDomain);
    }

    /** delta sync — {@code idx_room_seq} 를 그대로 탑니다 */
    @Override
    public List<Message> findAfterSeq(long roomId, long afterSeq, int limit) {
        Query query = Query.query(Criteria
                        .where(FIELD_ROOM).is(roomId)
                        .and(FIELD_SEQ).gt(afterSeq))
                .with(Sort.by(Sort.Direction.ASC, FIELD_SEQ))
                .limit(limit);

        return mongoTemplate.find(query, MessageDocument.class).stream()
                .map(MessageDocument::toDomain)
                .toList();
    }

    /**
     * 과거 메시지 무한 스크롤.
     *
     * <p>인덱스가 {@code seq: -1} 이라 이 방향 정렬에 추가 비용이 없습니다.
     * 클라이언트가 화면에 그릴 때 뒤집습니다.
     */
    @Override
    public List<Message> findBeforeSeq(long roomId, long beforeSeq, int limit) {
        Query query = Query.query(Criteria
                        .where(FIELD_ROOM).is(roomId)
                        .and(FIELD_SEQ).lt(beforeSeq))
                .with(Sort.by(Sort.Direction.DESC, FIELD_SEQ))
                .limit(limit);

        return mongoTemplate.find(query, MessageDocument.class).stream()
                .map(MessageDocument::toDomain)
                .toList();
    }

    /**
     * Redis 유실 시 seq 를 복구하기 위한 값.
     *
     * <p>인덱스 선두가 {@code roomId} 이고 그 안이 {@code seq DESC} 로 정렬돼 있으므로,
     * 정렬 없이 첫 항목만 읽는 것과 같습니다. 매 메시지마다 호출되지만 부담이 없습니다.
     */
    @Override
    public long findMaxSeq(long roomId) {
        Query query = Query.query(Criteria.where(FIELD_ROOM).is(roomId))
                .with(Sort.by(Sort.Direction.DESC, FIELD_SEQ))
                .limit(1);
        query.fields().include(FIELD_SEQ);

        return Optional.ofNullable(mongoTemplate.findOne(query, MessageDocument.class))
                .map(MessageDocument::getSeq)
                .orElse(0L);
    }

    @Override
    public Optional<Message> findBySeq(long roomId, long seq) {
        Query query = Query.query(Criteria.where(FIELD_ROOM).is(roomId).and(FIELD_SEQ).is(seq));
        return Optional.ofNullable(mongoTemplate.findOne(query, MessageDocument.class))
                .map(MessageDocument::toDomain);
    }

    /**
     * 논리 삭제. 본문도 함께 비웁니다 — 삭제했는데 DB 에 내용이 남아 있으면
     * 나중에 어떤 경로로든 새어 나갈 수 있습니다.
     */
    @Override
    public boolean markDeleted(long roomId, long seq) {
        Query query = Query.query(Criteria
                .where(FIELD_ROOM).is(roomId)
                .and(FIELD_SEQ).is(seq)
                .and("del").is(null));

        var update = new org.springframework.data.mongodb.core.query.Update()
                .set("del", java.time.Instant.now())
                .unset("m")
                .unset("a");

        return mongoTemplate.updateFirst(query, update, MessageDocument.class)
                .getModifiedCount() > 0;
    }

    @Override
    public long countByRoomId(long roomId) {
        return mongoTemplate.count(
                Query.query(Criteria.where(FIELD_ROOM).is(roomId)), MessageDocument.class);
    }
}
