package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.Message;

/**
 * @param unreadCount 이 메시지를 아직 안 읽은 인원 수
 * @param duplicated  재전송이라 기존 메시지를 돌려준 경우 true
 */
public record SendResult(Message message, long unreadCount, boolean duplicated) {

    public long seq() {
        return message.seq();
    }
}
