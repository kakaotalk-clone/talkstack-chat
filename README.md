# talkstack-chat

메시지 seq 발번 · 저장 · 읽음 처리. **MongoDB `kakao_msg`** 를 단독 소유합니다.

| 모듈 | 역할 |
|---|---|
| `chat-domain` | 순수 도메인. Spring 도 Mongo 도 protobuf 도 모릅니다 |
| `chat-app` | gRPC 서버(9092). gateway 가 호출 |
| `chat-consumer` | Kafka 컨슈머 (fanout·push). Phase 3 |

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
