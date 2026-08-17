package com.kakaoclone.chat.read.application;

import com.kakaoclone.chat.domain.read.ReadReceiptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 읽음 처리.
 *
 * <p>이 프로젝트에서 <b>트래픽이 가장 많은 경로</b>입니다. 메시지 1건당 참여자 수만큼
 * 읽음 이벤트가 발생하므로, 억제하지 않으면 메시지보다 읽음이 더 많아집니다.
 *
 * <p>세 가지로 억제합니다.
 * <ol>
 *   <li>클라이언트가 300ms 디바운스 후 <b>최대 seq 1건만</b> 전송</li>
 *   <li>서버는 개인별 읽음을 전부 뿌리지 않고 방의 {@code minReadSeq} 만 브로드캐스트</li>
 *   <li>{@code markRead} 가 false(오래된 이벤트)면 브로드캐스트 자체를 생략</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class ReadReceiptService {

    private final ReadReceiptRepository readReceiptRepository;

    /**
     * @return 갱신됐으면 새 {@code minReadSeq}, 오래된 이벤트라 무시했으면 비어 있음
     */
    public ReadResult markRead(long roomId, long userId, long seq) {
        boolean changed = readReceiptRepository.markRead(roomId, userId, seq);
        if (!changed) {
            // 순서가 뒤바뀌어 도착한 이벤트 — 브로드캐스트하지 않습니다
            return ReadResult.ignored();
        }
        return ReadResult.updated(readReceiptRepository.minReadSeq(roomId));
    }

    /** 이 메시지를 아직 안 읽은 인원 수 — 말풍선 옆의 그 숫자 */
    public long unreadCount(long roomId, long seq) {
        return readReceiptRepository.unreadCount(roomId, seq);
    }

    public void onJoin(long roomId, long userId) {
        readReceiptRepository.initMember(roomId, userId);
    }

    public void onLeave(long roomId, long userId) {
        // 나간 사람이 미읽음 카운트에 계속 잡히면 "1"이 영영 사라지지 않습니다
        readReceiptRepository.removeMember(roomId, userId);
    }

    public record ReadResult(boolean changed, long minReadSeq) {

        static ReadResult ignored() {
            return new ReadResult(false, 0L);
        }

        static ReadResult updated(long minReadSeq) {
            return new ReadResult(true, minReadSeq);
        }
    }
}
