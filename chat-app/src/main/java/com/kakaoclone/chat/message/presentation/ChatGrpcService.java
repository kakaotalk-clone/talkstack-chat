package com.kakaoclone.chat.message.presentation;

import com.kakaoclone.chat.message.application.MessageCommandService;
import com.kakaoclone.chat.message.application.MessageDeleteService;
import com.kakaoclone.chat.message.application.MessageQueryService;
import com.kakaoclone.chat.message.application.SendCommand;
import com.kakaoclone.chat.message.application.SendResult;
import com.kakaoclone.chat.read.application.ReadReceiptService;
import com.kakaoclone.common.error.BusinessException;
import com.kakaoclone.protocol.chat.ChatServiceGrpc;
import com.kakaoclone.protocol.chat.DeleteMessageRequest;
import com.kakaoclone.protocol.chat.DeleteMessageResponse;
import com.kakaoclone.protocol.chat.LoadHistoryRequest;
import com.kakaoclone.protocol.chat.LoadHistoryResponse;
import com.kakaoclone.protocol.chat.MarkReadRequest;
import com.kakaoclone.protocol.chat.MarkReadResponse;
import com.kakaoclone.protocol.chat.RoomDelta;
import com.kakaoclone.protocol.chat.SendMessageRequest;
import com.kakaoclone.protocol.chat.SendMessageResponse;
import com.kakaoclone.protocol.chat.SyncRequest;
import com.kakaoclone.protocol.chat.SyncResponse;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import net.devh.boot.grpc.server.service.GrpcService;

/**
 * Gateway 가 호출하는 gRPC 엔드포인트.
 *
 * <p>gRPC 서비스도 presentation 레이어입니다 — 전송 방식만 다를 뿐
 * "외부 요청을 받아 application 에 위임한다"는 역할이 같습니다.
 * 프로토콜 타입 ↔ 도메인 타입 변환도 여기서 끝냅니다.
 */
@GrpcService
@RequiredArgsConstructor
public class ChatGrpcService extends ChatServiceGrpc.ChatServiceImplBase {

    private final MessageCommandService commandService;
    private final MessageQueryService queryService;
    private final ReadReceiptService readReceiptService;
    private final ChatMessageMapper messageMapper;
    private final MessageTypeMapper typeMapper;
    private final MessageDeleteService deleteService;

    @Override
    public void sendMessage(SendMessageRequest request,
                            StreamObserver<SendMessageResponse> observer) {
        try {
            SendResult result = commandService.send(new SendCommand(
                    request.getRoomId(),
                    request.getSenderId(),
                    request.getClientMsgId(),
                    typeMapper.toDomain(request.getType()),
                    request.getContent(),
                    request.getAttachment()));

            observer.onNext(SendMessageResponse.newBuilder()
                    .setMessage(messageMapper.toProto(result.message()))
                    .setUnreadCount((int) result.unreadCount())
                    .setDuplicated(result.duplicated())
                    .build());
            observer.onCompleted();

        } catch (BusinessException e) {
            observer.onError(toStatus(e).asRuntimeException());
        }
    }

    @Override
    public void markRead(MarkReadRequest request, StreamObserver<MarkReadResponse> observer) {
        var result = readReceiptService.markRead(
                request.getRoomId(), request.getUserId(), request.getSeq());

        observer.onNext(MarkReadResponse.newBuilder()
                .setChanged(result.changed())
                .setMinReadSeq(result.minReadSeq())
                .build());
        observer.onCompleted();
    }

    @Override
    public void sync(SyncRequest request, StreamObserver<SyncResponse> observer) {
        SyncResponse.Builder response = SyncResponse.newBuilder();

        request.getRoomsList().forEach(cursor -> {
            var delta = queryService.sync(cursor.getRoomId(), cursor.getLastSeq());
            RoomDelta.Builder builder = RoomDelta.newBuilder()
                    .setRoomId(delta.roomId())
                    .setLastSeq(delta.lastSeq())
                    .setRequiresFullReload(delta.requiresFullReload());
            delta.messages().forEach(m -> builder.addMessages(messageMapper.toProto(m)));
            response.addRooms(builder);
        });

        observer.onNext(response.build());
        observer.onCompleted();
    }

    @Override
    public void deleteMessage(DeleteMessageRequest request,
                              StreamObserver<DeleteMessageResponse> observer) {
        try {
            deleteService.delete(request.getRoomId(), request.getSeq(), request.getRequester());
            observer.onNext(DeleteMessageResponse.newBuilder()
                    .setRoomId(request.getRoomId())
                    .setSeq(request.getSeq())
                    .build());
            observer.onCompleted();
        } catch (BusinessException e) {
            observer.onError(toStatus(e).asRuntimeException());
        }
    }

    /**
     * 과거 메시지 페이징.
     *
     * <p>{@code sync} 가 {@code requiresFullReload} 를 돌려준 뒤 클라이언트가
     * 회복하는 경로이기도 합니다. 이게 없으면 200건 넘게 밀린 방은
     * 영영 빈 화면으로 남습니다.
     */
    @Override
    public void loadHistory(LoadHistoryRequest request,
                            StreamObserver<LoadHistoryResponse> observer) {
        try {
            var page = queryService.loadHistory(
                    request.getRoomId(), request.getUserId(),
                    request.getBeforeSeq(), request.getLimit());

            LoadHistoryResponse.Builder response = LoadHistoryResponse.newBuilder()
                    .setHasMore(page.hasMore());
            page.messages().forEach(m -> response.addMessages(messageMapper.toProto(m)));

            observer.onNext(response.build());
            observer.onCompleted();

        } catch (BusinessException e) {
            observer.onError(toStatus(e).asRuntimeException());
        }
    }

    private Status toStatus(BusinessException e) {
        Status status = switch (e.errorCode()) {
            case ROOM_NOT_FOUND, USER_NOT_FOUND -> Status.NOT_FOUND;
            case NOT_ROOM_MEMBER -> Status.PERMISSION_DENIED;
            case INVALID_REQUEST -> Status.INVALID_ARGUMENT;
            case RATE_LIMITED -> Status.RESOURCE_EXHAUSTED;
            default -> Status.INTERNAL;
        };
        return status.withDescription(e.errorCode().name() + ": " + e.getMessage());
    }
}
