package com.kakaoclone.chat.read.application;

import com.kakaoclone.chat.domain.message.MessageEventPublisher;
import com.kakaoclone.chat.domain.read.ReadReceiptRepository;
import com.kakaoclone.chat.domain.room.RoomMemberPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
@Slf4j
@Service
@RequiredArgsConstructor
public class ReadReceiptService {

    private final ReadReceiptRepository readReceiptRepository;
    private final RoomMemberPort roomMemberPort;
    private final MessageEventPublisher eventPublisher;

    /**
     * @return 갱신됐으면 새 {@code minReadSeq}, 오래된 이벤트라 무시했으면 비어 있음
     */
    public ReadResult markRead(long roomId, long userId, long seq) {
        // 최소값이 맞으려면 전원이 집합에 있어야 합니다
        ensureMembers(roomId, roomMemberPort.findActiveMemberIds(roomId));

        boolean changed = readReceiptRepository.markRead(roomId, userId, seq);
        if (!changed) {
            // 순서가 뒤바뀌어 도착한 이벤트 — 발행조차 하지 않습니다.
            // 이 걸러내기가 읽음 트래픽 폭증을 막는 세 장치 중 하나입니다.
            return ReadResult.ignored();
        }

        long minReadSeq = readReceiptRepository.minReadSeq(roomId);

        // 다른 참여자에게 알려야 발신자 화면의 "1" 이 사라집니다.
        // 메시지와 같은 fanout 파이프라인을 그대로 씁니다.
        //
        // ★ 전파 실패가 읽음 처리 자체를 실패시키면 안 됩니다.
        //   읽음 상태는 이미 Redis 에 반영됐고, 실패한 건 알림뿐입니다.
        //   여기서 예외를 던지면 방 멤버 조회가 잠깐 안 될 때 사용자가
        //   "읽음이 안 됩니다" 를 겪습니다 — 실제로는 읽은 것으로 저장돼 있는데도요.
        //   상대 화면의 "1" 은 그 사람이 재접속하면 sync 로 맞춰집니다.
        try {
            eventPublisher.publishReadUpdated(
                    roomId, userId, seq, minReadSeq, roomMemberPort.findActiveMemberIds(roomId));
        } catch (RuntimeException e) {
            log.warn("읽음 전파 실패(읽음 자체는 반영됨): room={}, user={}, seq={}",
                    roomId, userId, seq, e);
        }

        return ReadResult.updated(minReadSeq);
    }

    /**
     * 방 참여자 전원이 읽음 집합에 들어 있도록 보장합니다.
     *
     * <p><b>이게 없으면 미읽음 계산이 조용히 틀립니다.</b> 한 번도 읽지 않은 사람은
     * Sorted Set 에 아예 없어서 {@code ZCOUNT}·최소값 계산에서 통째로 빠집니다.
     * 5명 방에서 1명만 읽어도 {@code minReadSeq} 가 최신으로 올라가
     * 발신자 화면의 "1" 이 사라져 버립니다.
     *
     * <p>매번 전원을 넣지 않고 <b>인원 수만 먼저 비교</b>합니다 —
     * 평소에는 ZCARD 한 번으로 끝나고, 실제 초기화는 방이 만들어진 직후나
     * 새 멤버가 들어온 직후에만 일어납니다.
     */
    public void ensureMembers(long roomId, java.util.List<Long> memberIds) {
        if (readReceiptRepository.memberCount(roomId) >= memberIds.size()) {
            return;
        }
        memberIds.forEach(id -> readReceiptRepository.initMember(roomId, id));
    }

    /**
     * 발신자를 자기 메시지의 "읽은 사람"으로 올립니다.
     *
     * <p><b>왜 필요한가:</b> 이걸 안 하면 두 가지가 동시에 틀립니다.
     * <ul>
     *   <li>미읽음 수에 발신자 자신이 포함됩니다 (1:1 방에서 "2" 가 뜹니다)</li>
     *   <li>{@code minReadSeq} 를 발신자의 낡은 읽음 위치가 끌어내려,
     *       상대가 읽어도 발신자 화면의 "1" 이 사라지지 않습니다</li>
     * </ul>
     *
     * <p>브로드캐스트하지 않습니다 — 자기가 쓴 걸 읽었다는 사실은
     * 다른 참여자의 화면을 바꾸지 않으므로 알릴 이유가 없습니다.
     */
    public void markSelfRead(long roomId, long senderId, long seq) {
        readReceiptRepository.markRead(roomId, senderId, seq);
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
