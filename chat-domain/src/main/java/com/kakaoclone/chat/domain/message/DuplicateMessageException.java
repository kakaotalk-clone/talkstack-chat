package com.kakaoclone.chat.domain.message;

/**
 * 같은 {@code clientMessageId} 로 이미 저장된 메시지가 있을 때.
 *
 * <p>에러가 아니라 <b>정상 흐름</b>입니다. 클라이언트가 네트워크 불안으로
 * 재전송한 경우이므로, 기존 메시지를 찾아 그대로 돌려주면 됩니다.
 */
public class DuplicateMessageException extends RuntimeException {

    private final long roomId;
    private final String clientMessageId;

    public DuplicateMessageException(long roomId, String clientMessageId) {
        super("이미 저장된 메시지입니다: room=" + roomId + ", clientMsgId=" + clientMessageId,
                null, false, false);
        this.roomId = roomId;
        this.clientMessageId = clientMessageId;
    }

    public long roomId() {
        return roomId;
    }

    public String clientMessageId() {
        return clientMessageId;
    }
}
