package com.kakaoclone.chat.message.infrastructure;

import com.kakaoclone.chat.domain.message.DuplicateMessageException;
import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageRepository;
import com.kakaoclone.chat.domain.message.MessageType;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * {@code messages} 는 JPA 가 아니라 JdbcTemplate 으로 다룹니다.
 *
 * <p>이유:
 * <ul>
 *   <li>쓰기가 가장 많은 테이블이라 영속성 컨텍스트·더티체킹 오버헤드가 아깝습니다</li>
 *   <li>{@code (room_id, seq)} 복합 PK 에 시퀀스를 직접 주입하므로 JPA 의 ID 생성 전략과 맞지 않습니다</li>
 *   <li>Phase 4 의 샤드 라우팅을 붙일 때 SQL 이 눈에 보이는 편이 낫습니다</li>
 * </ul>
 *
 * <p>Phase 4 에서 {@code AbstractRoutingDataSource} 로 roomId 기반 샤드 라우팅을 붙입니다.
 * 그때 이 클래스는 바뀌지 않습니다 — DataSource 만 교체됩니다.
 */
@Repository
@RequiredArgsConstructor
public class MessageJdbcRepository implements MessageRepository {

    private static final RowMapper<Message> ROW_MAPPER = MessageJdbcRepository::mapRow;

    private final JdbcTemplate jdbcTemplate;

    @Override
    public Message save(Message message) {
        try {
            jdbcTemplate.update("""
                            INSERT INTO messages
                                (room_id, seq, sender_id, type, content, attachment,
                                 client_msg_id, created_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                            """,
                    message.roomId(),
                    message.seq(),
                    message.senderId(),
                    message.type().name(),
                    message.content(),
                    message.attachment(),
                    message.clientMessageId(),
                    Timestamp.from(message.createdAt()));
            return message;

        } catch (DuplicateKeyException e) {
            // UNIQUE(room_id, client_msg_id) 위반 = 동시 재전송.
            // 애플리케이션의 사전 조회는 빠른 경로일 뿐이고, 이 제약이 최종 방어선입니다.
            throw new DuplicateMessageException(message.roomId(), message.clientMessageId());
        }
    }

    @Override
    public Optional<Message> findByClientMessageId(long roomId, String clientMessageId) {
        return jdbcTemplate.query("""
                        SELECT * FROM messages WHERE room_id = ? AND client_msg_id = ?
                        """, ROW_MAPPER, roomId, clientMessageId)
                .stream().findFirst();
    }

    @Override
    public List<Message> findAfterSeq(long roomId, long afterSeq, int limit) {
        return jdbcTemplate.query("""
                        SELECT * FROM messages
                        WHERE room_id = ? AND seq > ?
                        ORDER BY seq ASC
                        LIMIT ?
                        """, ROW_MAPPER, roomId, afterSeq, limit);
    }

    @Override
    public List<Message> findBeforeSeq(long roomId, long beforeSeq, int limit) {
        return jdbcTemplate.query("""
                        SELECT * FROM messages
                        WHERE room_id = ? AND seq < ?
                        ORDER BY seq DESC
                        LIMIT ?
                        """, ROW_MAPPER, roomId, beforeSeq, limit);
    }

    @Override
    public long findMaxSeq(long roomId) {
        Long max = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(seq), 0) FROM messages WHERE room_id = ?",
                Long.class, roomId);
        return max == null ? 0L : max;
    }

    @Override
    public long countByRoomId(long roomId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM messages WHERE room_id = ?", Long.class, roomId);
        return count == null ? 0L : count;
    }

    private static Message mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp deletedAt = rs.getTimestamp("deleted_at");
        return Message.restore(
                rs.getLong("room_id"),
                rs.getLong("seq"),
                rs.getLong("sender_id"),
                MessageType.valueOf(rs.getString("type")),
                rs.getString("content"),
                rs.getString("attachment"),
                rs.getString("client_msg_id"),
                rs.getTimestamp("created_at").toInstant(),
                deletedAt == null ? null : deletedAt.toInstant());
    }
}
