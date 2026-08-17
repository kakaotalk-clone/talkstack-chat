package com.kakaoclone.chat.support;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Redis 가 필요한 통합 테스트의 공통 베이스.
 *
 * <p>{@code @Tag("slow")} 이므로 {@code ./gradlew test} 에서는 제외되고
 * {@code ./gradlew integrationTest} 에서만 돕니다. Docker 데몬이 필요합니다.
 *
 * <p>컨테이너는 {@code static} 이라 클래스당 한 번만 뜨고,
 * {@code testcontainers.reuse.enable=true} 를 켜면 실행 간에도 재사용됩니다.
 */
@Tag("slow")
@Testcontainers
@ActiveProfiles("local")
@SpringBootTest
public abstract class RedisTestSupport {

    protected static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                    .withExposedPorts(6379)
                    .withReuse(true);

    static {
        REDIS.start();
    }

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        // Kafka 없이 돌리기 위해 프로듀서를 무력화합니다
        registry.add("spring.kafka.bootstrap-servers", () -> "localhost:1");
    }
}
