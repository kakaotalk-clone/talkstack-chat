package com.kakaoclone.chat.room.infrastructure;

import com.kakaoclone.chat.domain.room.RoomMemberPort;
import com.kakaoclone.common.error.BusinessException;
import com.kakaoclone.common.error.ErrorCode;
import com.kakaoclone.common.redis.RedisKeys;
import com.kakaoclone.protocol.room.GetRoomMembersRequest;
import com.kakaoclone.protocol.room.RoomServiceGrpc;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * 방 멤버 조회: Redis 캐시 → 미스 시 talkstack-api gRPC → 캐시 워밍.
 *
 * <p>캐시는 talkstack-api 도 같은 키({@code room:{id}:members})로 씁니다. 방을 만들거나
 * 멤버가 바뀌면 api 가 무효화하고, 다음 조회 때 누가 먼저 오든 채워 넣습니다.
 * 키 이름은 {@code RedisKeys} 로 공유하므로 어긋날 일이 없습니다.
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class CachedRoomMemberAdapter implements RoomMemberPort {

    private static final Duration TTL = Duration.ofMinutes(10);

    private final StringRedisTemplate redis;

    @GrpcClient("room-service")
    private RoomServiceGrpc.RoomServiceBlockingStub roomService;

    @Override
    public List<Long> findActiveMemberIds(long roomId) {
        Set<String> cached = redis.opsForSet().members(RedisKeys.roomMembers(roomId));
        if (cached != null && !cached.isEmpty()) {
            return cached.stream().map(Long::valueOf).toList();
        }
        return loadAndCache(roomId);
    }

    /**
     * 캐시 미스 시 talkstack-api 를 호출할 때의 상한.
     *
     * <p><b>데드라인이 없으면 위험합니다.</b> blocking 스텁은 상대가 응답하지 않으면
     * 무한정 기다립니다 — api 가 잠깐 내려가면 chat 의 요청 스레드가 하나씩 묶여
     * 결국 서비스 전체가 멈춥니다. 이 경로는 캐시 미스 때만 타므로 짧게 잡습니다.
     */
    private static final long DEADLINE_MS = 2_000;

    private List<Long> loadAndCache(long roomId) {
        List<Long> memberIds;
        try {
            memberIds = roomService
                    .withDeadlineAfter(DEADLINE_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .getRoomMembers(GetRoomMembersRequest.newBuilder().setRoomId(roomId).build())
                    .getUserIdsList();
        } catch (StatusRuntimeException e) {
            log.error("방 멤버 조회 실패: roomId={}, status={}", roomId, e.getStatus(), e);
            throw new BusinessException(ErrorCode.UPSTREAM_UNAVAILABLE, "방 정보를 가져올 수 없습니다");
        }

        if (memberIds.isEmpty()) {
            // 빈 결과를 캐시하면 방이 생긴 직후 잘못된 값이 10분간 굳습니다
            throw new BusinessException(ErrorCode.ROOM_NOT_FOUND);
        }

        String key = RedisKeys.roomMembers(roomId);
        redis.opsForSet().add(key, memberIds.stream().map(String::valueOf).toArray(String[]::new));
        redis.expire(key, TTL);
        return memberIds;
    }
}
