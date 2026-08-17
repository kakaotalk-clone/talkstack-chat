package com.kakaoclone.chat.domain.message;

import com.kakaoclone.common.error.BusinessException;
import com.kakaoclone.common.error.ErrorCode;

import java.time.Instant;
import java.util.Objects;

/**
 * 채팅 메시지.
 *
 * <p>JPA 엔티티가 아닙니다. {@code messages} 테이블은 쓰기가 가장 많고
 * {@code (room_id, seq)} 복합 PK 에 샤딩까지 걸리므로 JdbcTemplate 으로 직접
 * 다룹니다. 영속성 프레임워크 없이 순수 자바 객체로 두는 편이 명확합니다.
 *
 * <p>{@code seq} 는 방 단위로 단조 증가합니다. 순서·읽음·delta sync 가 모두
 * 이 값을 기준으로 동작하므로 절대 되돌아가서는 안 됩니다.
 */
public final class Message {

    public static final int PREVIEW_MAX = 200;
    public static final int CONTENT_MAX = 5000;

    private final long roomId;
    private final long seq;
    private final long senderId;
    private final MessageType type;
    private final String content;
    private final String attachment;
    private final String clientMessageId;
    private final Instant createdAt;
    private final Instant deletedAt;

    private Message(long roomId, long seq, long senderId, MessageType type, String content,
                    String attachment, String clientMessageId, Instant createdAt, Instant deletedAt) {
        this.roomId = roomId;
        this.seq = seq;
        this.senderId = senderId;
        this.type = type;
        this.content = content;
        this.attachment = attachment;
        this.clientMessageId = clientMessageId;
        this.createdAt = createdAt;
        this.deletedAt = deletedAt;
    }

    public static Message create(long roomId, long seq, long senderId, MessageType type,
                                 String content, String attachment, String clientMessageId) {
        if (seq <= 0) {
            throw new IllegalArgumentException("seq 는 1 이상이어야 합니다: " + seq);
        }
        Objects.requireNonNull(type, "type");
        if (clientMessageId == null || clientMessageId.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "clientMessageId 가 필요합니다");
        }
        validateContent(type, content);

        return new Message(roomId, seq, senderId, type, content, attachment,
                clientMessageId, Instant.now(), null);
    }

    /** DB 에서 복원할 때 사용합니다. */
    public static Message restore(long roomId, long seq, long senderId, MessageType type,
                                  String content, String attachment, String clientMessageId,
                                  Instant createdAt, Instant deletedAt) {
        return new Message(roomId, seq, senderId, type, content, attachment,
                clientMessageId, createdAt, deletedAt);
    }

    /**
     * 채팅방 목록에 보여줄 한 줄 요약.
     *
     * <p>이 값은 kakao_core 의 {@code chat_rooms.last_message_preview} 로 복제됩니다.
     * kakao_api 가 메시지 테이블을 직접 못 보기 때문입니다.
     */
    public String preview() {
        if (isDeleted()) {
            return "삭제된 메시지입니다";
        }
        return switch (type) {
            case TEXT -> truncate(content);
            case IMAGE -> "사진";
            case VIDEO -> "동영상";
            case FILE -> "파일";
            case SYSTEM -> truncate(content);
        };
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    private static void validateContent(MessageType type, String content) {
        if (type == MessageType.TEXT) {
            if (content == null || content.isBlank()) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST, "메시지 내용이 비어 있습니다");
            }
            if (content.length() > CONTENT_MAX) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST,
                        "메시지는 " + CONTENT_MAX + "자를 넘을 수 없습니다");
            }
        }
    }

    private static String truncate(String text) {
        if (text == null) {
            return "";
        }
        // 줄바꿈이 목록을 깨뜨리므로 공백으로 바꿉니다
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= PREVIEW_MAX ? flat : flat.substring(0, PREVIEW_MAX);
    }

    public long roomId() {
        return roomId;
    }

    public long seq() {
        return seq;
    }

    public long senderId() {
        return senderId;
    }

    public MessageType type() {
        return type;
    }

    public String content() {
        return content;
    }

    public String attachment() {
        return attachment;
    }

    public String clientMessageId() {
        return clientMessageId;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant deletedAt() {
        return deletedAt;
    }
}
