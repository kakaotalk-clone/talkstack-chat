package com.kakaoclone.chat.domain.message;


/**
 * 메시지 생성 이벤트 발행 계약.
 *
 * <p>구현은 {@code infrastructure} 의 Kafka 어댑터입니다.
 * 이름이 {@code *EventPublisher} 로 끝나는 것이 중요합니다 — ArchUnit 규칙이
 * 이 명명으로 "외부 호출"을 식별해 트랜잭션 안에 들어오는 것을 막습니다.
 */
public interface MessageEventPublisher {

    /**
     * 논블로킹으로 발행합니다. {@code send().get()} 처럼 기다리면
     * 요청 스레드가 그만큼 묶입니다.
     *
     * @param memberIds fanout 대상(발신자 포함). 이벤트에 실어 보내면 컨슈머가
     *                  방 정보를 다시 조회하지 않아도 됩니다 — 메시지 1건당
     *                  왕복 한 번을 줄이는 게 초당 수천 건에서는 큽니다.
     */
    void publishMessageCreated(Message message, java.util.List<Long> memberIds);
}
