package com.kakaoclone.chat.message.infrastructure;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageType;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

/**
 * MongoDB 저장 표현.
 *
 * <p>도메인 {@link Message} 와 분리한 이유: 도메인은 {@code chat-domain} 모듈에
 * 있고 Spring 도 저장소도 모릅니다. 매핑은 infrastructure 의 몫입니다.
 *
 * <h3>인덱스</h3>
 * <ul>
 *   <li>{@code {roomId:1, seq:-1}} unique — 방 안에서 seq 는 유일하고,
 *       {@code seq DESC} 정렬이 "최근 메시지부터" 조회와 정확히 맞습니다</li>
 *   <li>{@code {roomId:1, clientMsgId:1}} unique — <b>멱등성의 최종 방어선.</b>
 *       애플리케이션의 사전 조회는 빠른 경로일 뿐이고, 동시 재전송은 이 인덱스가 막습니다</li>
 * </ul>
 *
 * <h3>샤드 키: {@code {roomId: "hashed"}}</h3>
 * 해시여야 합니다. {@code roomId} 가 단조 증가하므로 range 샤딩을 쓰면 새 방이
 * 전부 마지막 청크로 몰려 핫스팟이 됩니다. 해시는 고르게 퍼뜨리면서도
 * <b>한 방의 메시지를 한 샤드에 모아둡니다</b> — 범위 조회가 단일 샤드에서 끝나야 하니까요.
 *
 * <h3>필드 이름을 줄인 이유</h3>
 * MongoDB 는 도큐먼트마다 필드 이름을 저장합니다. 1억 건이면 이름 자체가 GB 단위가
 * 됩니다. 자주 쓰는 필드만 짧게 줄였습니다.
 */
@Document(collection = "messages")
@CompoundIndexes({
        @CompoundIndex(name = "idx_room_seq", def = "{'r': 1, 's': -1}", unique = true),
        @CompoundIndex(name = "uk_room_client_msg", def = "{'r': 1, 'c': 1}", unique = true)
})
public class MessageDocument {

    @Id
    private String id;

    @Field("r")
    private long roomId;

    @Field("s")
    private long seq;

    @Field("u")
    private long senderId;

    @Field("t")
    private String type;

    /** TEXT 가 아니면 없을 수 있습니다 — 도큐먼트라 컬럼을 비워두지 않고 아예 생략됩니다 */
    @Field("m")
    private String content;

    /** 이미지·파일 메타(JSON). 타입마다 모양이 다른데, 이게 도큐먼트의 이점입니다 */
    @Field("a")
    private String attachment;

    @Field("c")
    private String clientMsgId;

    @Field("ts")
    private Instant createdAt;

    @Field("del")
    private Instant deletedAt;

    protected MessageDocument() {
    }

    public static MessageDocument from(Message message) {
        MessageDocument doc = new MessageDocument();
        doc.roomId = message.roomId();
        doc.seq = message.seq();
        doc.senderId = message.senderId();
        doc.type = message.type().name();
        doc.content = message.content();
        doc.attachment = message.attachment();
        doc.clientMsgId = message.clientMessageId();
        doc.createdAt = message.createdAt();
        doc.deletedAt = message.deletedAt();
        return doc;
    }

    public Message toDomain() {
        return Message.restore(roomId, seq, senderId, MessageType.valueOf(type),
                content, attachment, clientMsgId, createdAt, deletedAt);
    }

    public long getSeq() {
        return seq;
    }
}
