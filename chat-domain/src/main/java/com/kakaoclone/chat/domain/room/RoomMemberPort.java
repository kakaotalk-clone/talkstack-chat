package com.kakaoclone.chat.domain.room;

import java.util.List;

/**
 * 방 참여자 조회 (포트).
 *
 * <p>chat 은 {@code kakao_core}(MySQL)를 직접 읽지 않습니다. 저장소가 분리돼 있으므로
 * Redis 캐시를 먼저 보고, 미스일 때만 talkstack-api 의 RoomService gRPC 를 호출합니다.
 * 구현은 infrastructure 의 어댑터가 맡습니다.
 *
 * <p>메시지 1건당 한 번 불리는 경로라 캐시가 필수입니다 — 6,000 msg/s 에서
 * 매번 gRPC → MySQL 을 타면 그대로 병목이 됩니다.
 */
public interface RoomMemberPort {

    /** 나가지 않은 참여자의 userId 목록 (발신자 포함) */
    List<Long> findActiveMemberIds(long roomId);
}
