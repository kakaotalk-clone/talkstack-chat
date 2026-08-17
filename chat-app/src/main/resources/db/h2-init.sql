-- local 프로파일(H2)용 스키마.
-- 운영 스키마 원본은 db/migration/V1__init.sql 이고, 이 파일은 그 H2 방언 사본입니다.
-- Docker 가 준비되면 local 대신 docker 프로파일을 쓰고 Flyway 가 처리합니다.

CREATE TABLE IF NOT EXISTS messages (
    room_id       BIGINT       NOT NULL,
    seq           BIGINT       NOT NULL,
    sender_id     BIGINT       NOT NULL,
    type          VARCHAR(10)  NOT NULL,
    content       CLOB         NULL,
    attachment    CLOB         NULL,
    client_msg_id VARCHAR(64)  NOT NULL,
    reply_to_seq  BIGINT       NULL,
    created_at    TIMESTAMP(6) NOT NULL,
    deleted_at    TIMESTAMP(6) NULL,
    PRIMARY KEY (room_id, seq),
    CONSTRAINT uk_room_client_msg UNIQUE (room_id, client_msg_id)
);
