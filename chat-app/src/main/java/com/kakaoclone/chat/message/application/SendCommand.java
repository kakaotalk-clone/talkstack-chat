package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.MessageType;

public record SendCommand(
        long roomId,
        long senderId,
        String clientMessageId,
        MessageType type,
        String content,
        String attachment) {
}
