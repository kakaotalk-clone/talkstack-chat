package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 재접속 시 증분 동기화.
 *
 * <p>클라이언트가 IndexedDB 에 가진 마지막 seq 를 보내면 그 이후만 돌려줍니다.
 * 전체 히스토리를 매번 내려주지 않으므로 서버 읽기 트래픽이 크게 줄어듭니다.
 */
@Service
@RequiredArgsConstructor
public class MessageQueryService {

    /**
     * WebSocket 프레임 하나로 밀 수 있는 상한.
     *
     * <p>오래 미접속한 유저가 돌아왔을 때 밀린 메시지를 전부 밀면 프레임 하나가
     * 수 MB 가 됩니다. 이 값을 넘으면 REST 페이징으로 받으라고 지시합니다.
     */
    public static final int SYNC_LIMIT = 200;

    private final MessageRepository messageRepository;

    public RoomDelta sync(long roomId, long lastSeq) {
        long maxSeq = messageRepository.findMaxSeq(roomId);
        long behind = maxSeq - lastSeq;

        if (behind > SYNC_LIMIT) {
            return RoomDelta.requiresFullReload(roomId, maxSeq);
        }
        List<Message> messages = messageRepository.findAfterSeq(roomId, lastSeq, SYNC_LIMIT);
        return new RoomDelta(roomId, messages, maxSeq, false);
    }

    /** 과거 메시지 무한 스크롤. 최신순으로 내려주고 클라이언트가 뒤집습니다 */
    public List<Message> loadBefore(long roomId, long beforeSeq, int limit) {
        return messageRepository.findBeforeSeq(roomId, beforeSeq, Math.min(limit, SYNC_LIMIT));
    }

    public record RoomDelta(long roomId, List<Message> messages, long lastSeq,
                            boolean requiresFullReload) {

        static RoomDelta requiresFullReload(long roomId, long lastSeq) {
            return new RoomDelta(roomId, List.of(), lastSeq, true);
        }
    }
}
