package com.kakaoclone.chat.message.presentation;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.protocol.common.ChatMessage;
import com.kakaoclone.protocol.common.MessageType;
import org.springframework.stereotype.Component;

/**
 * 도메인 {@link Message} → gRPC {@link ChatMessage}.
 *
 * <p>Kafka 쪽에도 비슷한 변환이 있지만 <b>일부러 공유하지 않습니다.</b>
 * 공용 serializer 를 하나 두면 presentation 이 infrastructure 를 참조하게 되어
 * 레이어가 무너집니다(ArchUnit 이 실제로 잡아냈습니다). 각 어댑터가 자기 wire
 * 포맷을 소유하는 편이 맞습니다 — gRPC 응답과 Kafka 이벤트는 애초에 별개
 * 메시지 타입이고, 앞으로도 각자 이유로 달라집니다.
 */
@Component
public class ChatMessageMapper {

    public ChatMessage toProto(Message message) {
        ChatMessage.Builder builder = ChatMessage.newBuilder()
                .setRoomId(message.roomId())
                .setSeq(message.seq())
                .setSenderId(message.senderId())
                .setType(toProtoType(message.type()))
                .setCreatedAt(message.createdAt().toEpochMilli())
                .setClientMsgId(message.clientMessageId());

        // protobuf 는 null 을 허용하지 않습니다
        if (message.content() != null) {
            builder.setContent(message.content());
        }
        if (message.attachment() != null) {
            builder.setAttachment(message.attachment());
        }
        return builder.build();
    }

    private MessageType toProtoType(com.kakaoclone.chat.domain.message.MessageType type) {
        return switch (type) {
            case TEXT -> MessageType.TEXT;
            case IMAGE -> MessageType.IMAGE;
            case VIDEO -> MessageType.VIDEO;
            case FILE -> MessageType.FILE;
            case SYSTEM -> MessageType.SYSTEM;
        };
    }
}
