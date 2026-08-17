package com.kakaoclone.chat.consumer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Kafka 컨슈머 프로세스.
 *
 * <p>fanout(수신자에게 릴레이) 과 push(미접속자에게 Web Push) 를 담당합니다.
 * chat-app 과 별도 프로세스인 이유는 <b>부하 특성이 다르기</b> 때문입니다 —
 * fanout 은 메시지 1건당 참여자 수만큼 일이 늘어나므로 독립적으로 스케일해야 합니다.
 *
 * <p>Phase 3 에서 구현합니다. Phase 0 은 프로세스가 뜨는 것까지만 확인합니다.
 */
@SpringBootApplication
public class ConsumerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConsumerApplication.class, args);
    }
}
