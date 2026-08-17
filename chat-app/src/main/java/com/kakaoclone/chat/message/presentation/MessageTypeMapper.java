package com.kakaoclone.chat.message.presentation;

import com.kakaoclone.chat.domain.message.MessageType;
import com.kakaoclone.common.error.BusinessException;
import com.kakaoclone.common.error.ErrorCode;
import org.springframework.stereotype.Component;

/** 프로토콜 enum ↔ 도메인 enum. 도메인이 전송 포맷에 묶이지 않도록 여기서만 변환합니다. */
@Component
public class MessageTypeMapper {

    public MessageType toDomain(com.kakaoclone.protocol.common.MessageType type) {
        return switch (type) {
            case TEXT -> MessageType.TEXT;
            case IMAGE -> MessageType.IMAGE;
            case VIDEO -> MessageType.VIDEO;
            case FILE -> MessageType.FILE;
            case SYSTEM -> MessageType.SYSTEM;
            // proto3 는 0번이 기본값이라 "설정 안 함"과 구분되지 않습니다.
            // UNRECOGNIZED 는 서버가 모르는 새 타입(구버전 서버 + 신버전 클라)입니다.
            case MESSAGE_TYPE_UNSPECIFIED, UNRECOGNIZED ->
                    throw new BusinessException(ErrorCode.INVALID_REQUEST,
                            "메시지 타입이 지정되지 않았습니다");
        };
    }
}
