package com.kakaoclone.chat.message.infrastructure;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.protocol.common.ChatMessage;
import com.kakaoclone.protocol.common.MessageType;
import com.kakaoclone.protocol.event.MessageCreated;
import org.springframework.stereotype.Component;

/**
 * 도메인 {@link Message} → Kafka {@link MessageCreated} 바이트.
 *
 * <p>Kafka 는 처음부터 binary 로 보냅니다 — 사람이 읽을 일이 없고 브라우저
 * 호환성 문제도 없기 때문입니다. WebSocket 만 Phase 4까지 JSON 을 씁니다.
 *
 * <p>gRPC 쪽 {@code ChatMessageMapper} 와 변환 코드가 겹치지만 공유하지 않습니다.
 * 공유하면 presentation → infrastructure 의존이 생겨 레이어가 무너집니다.
 */
@Component
public class MessageEventSerializer {

    public byte[] serialize(Message message, java.util.List<Long> memberIds) {
        return MessageCreated.newBuilder()
                .setMessage(toProto(message))
                .addAllMemberIds(memberIds)
                .setMemberCount(memberIds.size())
                // 채팅 목록용 요약. talkstack-api 가 chat_rooms 에 복제합니다 —
                // 포맷 규칙을 저쪽에서 다시 구현하면 어긋나므로 여기서 계산합니다.
                .setPreview(message.preview())
                .setOccurredAt(message.createdAt().toEpochMilli())
                .build()
                .toByteArray();
    }

    private ChatMessage toProto(Message message) {
        ChatMessage.Builder builder = ChatMessage.newBuilder()
                .setRoomId(message.roomId())
                .setSeq(message.seq())
                .setSenderId(message.senderId())
                .setType(toProtoType(message.type()))
                .setCreatedAt(message.createdAt().toEpochMilli())
                .setClientMsgId(message.clientMessageId());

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
