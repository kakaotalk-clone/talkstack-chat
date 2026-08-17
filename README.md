# kakao-chat

메시지 seq 발번 · 저장 · 읽음 처리. `kakao_msg` DB 를 단독 소유합니다.

| 모듈 | 역할 |
|---|---|
| `chat-domain` | 순수 도메인. Spring 도 protobuf 도 모릅니다 |
| `chat-app` | gRPC 서버(9092). gateway 가 호출 |
| `chat-consumer` | Kafka 컨슈머 (fanout·push). Phase 3 |

## 핵심 두 가지

**seq 발번** — 방 단위 단조 증가. Redis `INCR` 이지만 재시작 시 1로 되돌아가면
delta sync 가 통째로 깨지므로, "첫 발번일 때만 DB 에서 복구"를 Lua 로 원자화했습니다.
(`common-java/resources/redis/seq_allocate.lua`)

**읽음 처리** — Redis Sorted Set (member=userId, score=lastReadSeq).
미읽음 인원 수는 `ZCOUNT key -inf (seq` 로 **O(log N)**. 200명 방에서도 멤버를 순회하지 않습니다.
순서가 뒤바뀐 이벤트는 `mark_read.lua` 가 무시합니다.

## 트랜잭션 규칙

`MessageCommandService` 에 `@Transactional` 이 **없는 것은 의도된 설계**입니다.
DB 쓰기는 `MessageWriter` 안에서만 일어납니다. 트랜잭션 안에서 Kafka·gRPC 를
호출하면 DB 점유가 3ms → 48ms 가 되고, 필요 커넥션이 4.5개 → 72개로 뛰어
풀이 고갈됩니다. `ArchitectureTest` 가 강제합니다.

## 테스트

```powershell
.\gradlew.bat test              # Docker 불필요
.\gradlew.bat integrationTest   # Testcontainers(Redis) 필요
```

`integrationTest` 에 seq 동시성(1000 스레드 중복·누락 검증)과 읽음 순서 역전
테스트가 들어 있습니다.
