package com.kakaoclone.chat.domain.message;

import java.util.List;
import java.util.Optional;

public interface MessageRepository {

    /**
     * 저장. {@code UNIQUE(room_id, client_msg_id)} 제약이 최종 방어선입니다.
     *
     * @throws DuplicateMessageException 같은 clientMessageId 가 이미 있을 때
     */
    Message save(Message message);

    Optional<Message> findByClientMessageId(long roomId, String clientMessageId);

    /** delta sync: {@code afterSeq} 초과분을 오름차순으로 최대 limit 건 */
    List<Message> findAfterSeq(long roomId, long afterSeq, int limit);

    /** 과거 메시지 페이징: {@code beforeSeq} 미만을 내림차순으로 최대 limit 건 */
    List<Message> findBeforeSeq(long roomId, long beforeSeq, int limit);

    /** Redis 가 유실됐을 때 seq 를 복구하기 위한 값 */
    long findMaxSeq(long roomId);

    long countByRoomId(long roomId);

    Optional<Message> findBySeq(long roomId, long seq);

    /**
     * 논리 삭제. <b>행을 지우지 않습니다.</b>
     *
     * <p>seq 가 사라지면 delta sync 에 구멍이 생기고, 이미 그 메시지를 받아간
     * 클라이언트와 어긋납니다. 카톡처럼 "삭제된 메시지입니다" 로 대체되는 게 맞습니다.
     *
     * @return 실제로 지워졌으면 true (이미 지워져 있었으면 false)
     */
    boolean markDeleted(long roomId, long seq);
}
