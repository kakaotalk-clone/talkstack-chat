package com.kakaoclone.chat.domain.message;

/**
 * 메시지 종류.
 *
 * <p>프로토콜의 {@code kakaoclone.common.MessageType} 과 이름은 같지만 별개 타입입니다.
 * 도메인이 전송 포맷에 묶이지 않도록 presentation 에서 변환합니다.
 */
public enum MessageType {
    TEXT,
    IMAGE,
    VIDEO,
    FILE,
    /** 입장·퇴장 안내 등 시스템이 생성한 메시지 */
    SYSTEM
}
