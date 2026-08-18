package com.kakaoclone.chat.domain.read;

public interface ReadReceiptRepository {

    /**
     * 읽음 위치를 갱신합니다. <b>뒤로 가지 않습니다.</b>
     *
     * <p>모바일 네트워크에서는 읽음 이벤트가 순서가 뒤바뀌어 도착합니다.
     * 단순 덮어쓰기로 짜면 읽음 표시가 되돌아가는 버그가 납니다.
     *
     * @return 실제로 갱신됐으면 true, 오래된 이벤트라 무시했으면 false
     */
    boolean markRead(long roomId, long userId, long seq);

    /**
     * {@code seq} 번 메시지를 아직 읽지 않은 인원 수 — 카톡의 그 숫자.
     *
     * <p>Redis Sorted Set 의 {@code ZCOUNT} 로 O(log N) 에 구합니다.
     * 멤버를 순회하지 않으므로 200명 방에서도 비용이 같습니다.
     */
    long unreadCount(long roomId, long seq);

    /** 방 참여자 중 가장 뒤처진 읽음 위치. 이 값만 브로드캐스트합니다 */
    long minReadSeq(long roomId);

    long readSeqOf(long roomId, long userId);

    /** 방 입장 시 참여자를 0으로 등록 (미읽음 계산에 포함되도록) */
    void initMember(long roomId, long userId);

    void removeMember(long roomId, long userId);

    /** 읽음 집합에 등록된 인원 수. 멤버 수와 다르면 초기화가 필요합니다 */
    long memberCount(long roomId);
}
