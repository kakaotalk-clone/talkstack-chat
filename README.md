# talkstack-chat

메시지 seq 발번 · 저장 · 읽음 처리. **MongoDB `kakao_msg`** 를 단독 소유합니다.

## 모듈 3개, 서버 2개

`chat-domain` 은 실행되지 않습니다. `@SpringBootApplication` 이 없는 라이브러리입니다.

| 모듈 | 서버인가 | 역할 | 줄 수 |
|---|---|---|---|
| `chat-domain` | ✗ 라이브러리 | 순수 도메인. Spring 도 Mongo 도 protobuf 도 모릅니다 | 322 |
| `chat-app` | ✓ | gRPC 서버(**9095**). gateway 가 호출 | 1,270 |
| `chat-consumer` | ✓ | Kafka 컨슈머 (fanout·push) | 449 |

```
chat-domain/    message/{Message, MessageRepository, MessageEventPublisher, ...}
                read/ReadReceiptRepository
                room/RoomMemberPort                        ← 포트는 전부 여기

chat-app/       message/presentation/    ChatGrpcService (유일한 진입점)
                message/application/     MessageCommandService · QueryService · DeleteService
                                         SeqAllocator
                message/infrastructure/  MessageMongoRepository · KafkaMessageEventPublisher
                read/                    ReadReceiptService · RedisReadReceiptRepository
                room/infrastructure/     CachedRoomMemberAdapter

chat-consumer/  fanout/  MessageCreatedConsumer · ReadUpdatedConsumer · MessageDeletedConsumer
                         SessionLocator · GatewayRelayer
                push/    PushRequestPublisher
```

**HTTP 컨트롤러가 없습니다.** 8082 포트는 actuator/prometheus 전용이고,
요청은 전부 gRPC(9095)로 들어옵니다.

### 왜 chat-app 과 chat-consumer 를 나눴나

부하 특성이 다릅니다.

```
메시지 1건 저장  →  chat-app:      1회
                    chat-consumer: 참여자 수만큼
```

200명 방에 메시지 하나가 오면 fanout 워커는 **200배의 일**을 합니다. 한 프로세스에 두면
그룹 채팅 트래픽이 늘 때 메시지 저장까지 같이 느려집니다. 나눠두면 워커만 인스턴스를 늘립니다.

리포가 아니라 **모듈**로 나눈 이유는 둘이 `chat-domain` 을 공유하기 때문입니다.
리포를 나누면 도메인 모델을 또 하나의 protocol 저장소로 만들어 배포해야 합니다.
다만 `chat-app` 과 `chat-consumer` 는 **서로를 전혀 모르므로**(둘 다 `chat-domain` 만 봄)
나중에 7번째 리포로 떼어낼 수 있습니다.

### 두 서버는 서로를 호출하지 않습니다

```
chat-app  ──Kafka(message.created)──►  chat-consumer
```

그래서 **chat-consumer 가 죽어 있어도 메시지 저장은 정상 동작합니다.**
실시간 전달만 밀렸다가 워커가 살아나면 따라잡습니다.

컨슈머 그룹이 `chat-fanout` 인데 talkstack-api 의 `room-updater` 와 다릅니다.
같은 `message.created` 이벤트를 양쪽이 **각자** 받아야 하므로 그룹을 나눠야 합니다.
같은 그룹으로 두면 둘이 파티션을 나눠 가져 각자 절반씩만 처리합니다.

## 왜 MongoDB인가

저장소는 **"트랜잭션이 필요한가"** 로 갈랐습니다.
users·friends·rooms 는 방 생성 시 여러 행을 원자적으로 써야 해서 MySQL(talkstack-api),
messages 는 그럴 일이 없어서 MongoDB입니다.

| | |
|---|---|
| 트랜잭션 | 단일 도큐먼트 쓰기. Mongo 가 원자성 보장 → **커넥션 풀 경합 자체가 없음** |
| 조인 | 없음. 발신자 정보는 클라이언트가 가진 친구 목록에서 붙임 |
| 스키마 | TEXT·IMAGE·FILE 페이로드가 전부 다름. 도큐먼트는 필요한 필드만 담음 |
| 샤딩 | `sh.shardCollection(..., {r: 'hashed'})` — 라우팅 코드를 짤 필요 없음 |
| 보존 | TTL 인덱스 한 줄 |

**초당 6,000건이 지나가는 경로에 `@Transactional` 이 하나도 없습니다.**
ARCHITECTURE.md §6-A 의 HikariCP 계산은 이제 talkstack-api 에만 적용됩니다.

## 핵심 두 가지

**seq 발번** — 방 단위 단조 증가. Redis `INCR` 이지만 재시작 시 1로 되돌아가면
delta sync 가 통째로 깨지므로, "첫 발번일 때만 저장소에서 복구"를 Lua 로 원자화했습니다.
(`talkstack-protocol/common-java/resources/redis/seq_allocate.lua`)

**읽음 처리** — Redis Sorted Set (member=userId, score=lastReadSeq).
미읽음 인원 수는 `ZCOUNT key -inf (seq` 로 **O(log N)**. 200명 방에서도 멤버를 순회하지 않습니다.
순서가 뒤바뀐 이벤트는 `mark_read.lua` 가 무시합니다.

## 전송 경로 (MessageCommandService.send)

순서 자체가 설계입니다.

```java
// 0) 방 참여자 확인 — 권한 검증과 fanout 대상 확보를 한 번에
List<Long> memberIds = roomMemberPort.findActiveMemberIds(roomId);
if (!memberIds.contains(senderId)) throw new BusinessException(NOT_ROOM_MEMBER);

// 1) 멱등성 빠른 경로 — 대부분의 재전송은 여기서 걸립니다
var existing = messageRepository.findByClientMessageId(roomId, clientMessageId);
if (existing.isPresent()) return duplicated(existing.get());

// 2) seq 발번 (Redis Lua, 원자적)
long seq = seqAllocator.next(roomId);

// 3) 저장 — 동시 재전송은 uk_room_client_msg 유니크 인덱스가 막습니다
try { messageRepository.save(message); }
catch (DuplicateMessageException e) { /* 발번한 seq 는 버림 */ }

// 4) 읽음 집합 정리 — 이벤트 발행보다 먼저여야 미읽음 수가 맞습니다
readReceiptService.ensureMembers(roomId, memberIds);
readReceiptService.markSelfRead(roomId, senderId, seq);

// 5) 이벤트 발행 — 실패해도 저장을 되돌리지 않습니다
eventPublisher.publishMessageCreated(message, memberIds);
```

멱등성 방어가 **두 겹**인 이유: 조회만으로는 동시 재전송을 못 막습니다.
두 요청이 나란히 "없다"를 보고 둘 다 저장하기 때문입니다. 반대로 인덱스만 두면
재전송마다 예외가 나고 seq 도 매번 낭비됩니다.

**과거 메시지 조회에도 참여자 검증이 있습니다.** 전송에는 있는데 조회에 빠지기 쉬운데,
그러면 `roomId` 만 바꿔가며 남의 대화를 읽을 수 있습니다.

## 조회 두 방향 — SYNC 와 HISTORY

```
        과거 ←──────────────────── seq ────────────────────→ 최신
                    HISTORY(before_seq)        SYNC(last_seq)
                    위로 스크롤                 재접속 따라잡기
```

둘 다 필요합니다. SYNC 는 밀린 양이 `SYNC_LIMIT`(200)을 넘으면 **메시지를 0건 보내고**
`requiresFullReload=true` 만 세웁니다 — 프레임 하나가 수 MB 가 되는 걸 막기 위해서입니다.
그 신호를 받은 클라이언트는 로컬 캐시를 버리고 HISTORY 로 최신 페이지부터 다시 받습니다.

## 인덱스

```js
{ r: 1, s: -1 }  unique   // idx_room_seq        — 조회 패턴과 정확히 일치
{ r: 1, c: 1 }   unique   // uk_room_client_msg  — 멱등성 최종 방어선
```

필드명이 한 글자인 이유: MongoDB 는 도큐먼트마다 필드 이름을 저장합니다.
1억 건이면 이름 문자열만 GB 단위가 됩니다.

스키마 원본은 `talkstack-infra/mongo/init/` 에 있습니다.
`auto-index-creation: true` 로 기동 시에도 만들어지지만, 운영에서는 꺼야 합니다 —
대용량 컬렉션에 인덱스를 걸면 애플리케이션 기동이 그 시간만큼 멈춥니다.

## 실행

```powershell
# 사전: talkstack-protocol publishToMavenLocal + Mongo/Redis 기동
.\gradlew.bat :chat-app:bootRun
.\gradlew.bat :chat-app:bootRun --args='--spring.profiles.active=docker'
```

## 테스트

```powershell
.\gradlew.bat test              # 도메인·ArchUnit (Docker 불필요, 수 초)
.\gradlew.bat integrationTest   # Testcontainers(Mongo + Redis) 필요
```

`integrationTest` 에 seq 동시성(1000 스레드 중복·누락 검증), Redis 유실 복구,
읽음 순서 역전 방어 테스트가 들어 있습니다.
