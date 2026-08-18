package com.kakaoclone.chat;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * talkstack-chat — 메시지 seq 발번 · 저장 · 읽음 처리.
 *
 * <p>Gateway 가 gRPC 로 호출합니다. {@code kakao_msg} DB 를 단독 소유하며
 * {@code kakao_core} 를 직접 조회하지 않습니다 — 방 멤버는 Redis 캐시,
 * 미스 시 talkstack-api 의 RoomService gRPC 로 가져옵니다.
 *
 * <p>Spring MVC(Tomcat) + 플랫폼 스레드입니다. Virtual Threads 는 쓰지 않습니다 —
 * 필요 스레드가 계산상 15개라 기본 200개로 충분합니다 (ARCHITECTURE.md §6-A).
 */
@SpringBootApplication
public class ChatApplication {

    public static void main(String[] args) {
        SpringApplication.run(ChatApplication.class, args);
    }
}
