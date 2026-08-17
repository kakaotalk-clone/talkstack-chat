-- ═══════════════════════════════════════════════════════════════
--  kakao_msg  — kakao-chat 이 단독 소유하는 스키마
--
--  샤딩 키는 room_id 입니다. 한 방의 모든 메시지가 한 샤드에 모여 있어야
--  WHERE room_id = ? AND seq BETWEEN ? AND ? 범위 조회가 단일 샤드에서 끝납니다.
--
--  Phase 4 에서 이 스키마를 kakao_msg_0 ~ kakao_msg_3 으로 복제하고
--  AbstractRoutingDataSource 를 붙이면 물리 분리가 됩니다.
-- ═══════════════════════════════════════════════════════════════

CREATE TABLE messages (
    room_id       BIGINT       NOT NULL,
    -- 방 단위 단조 증가. 순서·읽음·delta sync 가 모두 이 값을 기준으로 동작합니다.
    seq           BIGINT       NOT NULL,
    sender_id     BIGINT       NOT NULL,
    type          VARCHAR(10)  NOT NULL,
    content       TEXT         NULL,
    attachment    TEXT         NULL,
    -- 발신자가 만든 UUID. 네트워크 재시도로 인한 중복 저장을 막는 최종 방어선.
    client_msg_id VARCHAR(64)  NOT NULL,
    reply_to_seq  BIGINT       NULL,
    created_at    DATETIME(6)  NOT NULL,
    deleted_at    DATETIME(6)  NULL,

    -- (room_id, seq) 복합 PK. InnoDB 는 PK 순으로 클러스터링하므로
    -- 한 방의 메시지가 디스크에 연속 배치되어 범위 조회가 빠릅니다.
    PRIMARY KEY (room_id, seq),

    -- ★ 멱등성의 최종 방어선. 애플리케이션 사전 조회는 빠른 경로일 뿐입니다.
    UNIQUE KEY uk_room_client_msg (room_id, client_msg_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
