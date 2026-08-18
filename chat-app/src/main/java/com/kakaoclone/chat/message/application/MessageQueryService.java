package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageRepository;
import com.kakaoclone.chat.domain.room.RoomMemberPort;
import com.kakaoclone.common.error.BusinessException;
import com.kakaoclone.common.error.ErrorCode;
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
     * 수 MB 가 됩니다. 이 값을 넘으면 {@code requiresFullReload} 를 세워
     * 클라이언트가 {@link #loadHistory} 로 최신 페이지부터 받아가게 합니다.
     */
    public static final int SYNC_LIMIT = 200;

    /** 페이징 기본 크기. 화면 한 번 채우고 조금 남는 정도 */
    public static final int DEFAULT_PAGE_SIZE = 50;

    private final MessageRepository messageRepository;
    private final RoomMemberPort roomMemberPort;

    public RoomDelta sync(long roomId, long lastSeq) {
        long maxSeq = messageRepository.findMaxSeq(roomId);
        long behind = maxSeq - lastSeq;

        if (behind > SYNC_LIMIT) {
            return RoomDelta.requiresFullReload(roomId, maxSeq);
        }
        List<Message> messages = messageRepository.findAfterSeq(roomId, lastSeq, SYNC_LIMIT);
        return new RoomDelta(roomId, messages, maxSeq, false);
    }

    /**
     * 과거 메시지 페이징. 최신순(seq DESC)으로 내려주고 클라이언트가 뒤집습니다.
     *
     * <p><b>방 참여자만</b> 볼 수 있습니다. 이 검증이 없으면 roomId 를 바꿔가며
     * 남의 대화를 그대로 읽을 수 있습니다 — 전송 경로에는 있는 검증이
     * 조회 경로에는 없기 쉬운 종류의 구멍입니다.
     *
     * @param beforeSeq 이 seq 미만을 가져옵니다. 0 이면 최신부터
     */
    public Page loadHistory(long roomId, long userId, long beforeSeq, int limit) {
        if (!roomMemberPort.findActiveMemberIds(roomId).contains(userId)) {
            throw new BusinessException(ErrorCode.NOT_ROOM_MEMBER);
        }
        int size = limit <= 0 ? DEFAULT_PAGE_SIZE : Math.min(limit, SYNC_LIMIT);

        // 0 은 "최신부터" 를 뜻합니다. 그대로 넘기면 seq < 0 이라 항상 빈 결과가 됩니다.
        long cursor = beforeSeq <= 0 ? Long.MAX_VALUE : beforeSeq;

        List<Message> messages = messageRepository.findBeforeSeq(roomId, cursor, size);

        // 정확한 개수를 세지 않습니다. 방이 커질수록 count 가 비싸지고,
        // 무한스크롤에 필요한 건 "더 있나" 뿐입니다.
        return new Page(messages, messages.size() == size);
    }

    public record Page(List<Message> messages, boolean hasMore) {
    }

    public record RoomDelta(long roomId, List<Message> messages, long lastSeq,
                            boolean requiresFullReload) {

        static RoomDelta requiresFullReload(long roomId, long lastSeq) {
            return new RoomDelta(roomId, List.of(), lastSeq, true);
        }
    }
}
