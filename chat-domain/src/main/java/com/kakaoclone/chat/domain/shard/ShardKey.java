package com.kakaoclone.chat.domain.shard;

/**
 * 샤드 라우팅.
 *
 * <p>샤드 키는 {@code roomId} 입니다. 한 방의 모든 메시지가 한 샤드에 모여 있어야
 * {@code WHERE room_id = ? AND seq BETWEEN ? AND ?} 범위 조회가 단일 샤드에서 끝납니다.
 * 유저 기준으로 나누면 방 하나를 읽는 데 모든 샤드를 뒤져야 합니다.
 *
 * <p>샤드 개수는 <b>처음부터 4로 고정</b>합니다. 물리적으로는 Phase 4까지
 * MySQL 한 대에 스키마 4개로 두다가, 그때 서버만 분리하면 코드 변경이 없습니다.
 * 나중에 개수를 바꾸면 기존 방의 위치가 전부 달라지므로 리샤딩이 필요합니다.
 */
public final class ShardKey {

    public static final int SHARD_COUNT = 4;

    private ShardKey() {
    }

    public static int of(long roomId) {
        // roomId 가 음수일 일은 없지만, Math.abs(Long.MIN_VALUE) 함정을 피합니다
        return (int) Math.floorMod(roomId, SHARD_COUNT);
    }

    /** DataSource 라우팅 키 (예: "shard-2") */
    public static String dataSourceKey(long roomId) {
        return "shard-" + of(roomId);
    }
}
