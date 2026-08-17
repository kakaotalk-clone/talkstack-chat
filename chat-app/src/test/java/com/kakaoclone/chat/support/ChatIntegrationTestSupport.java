package com.kakaoclone.chat.support;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Redis + MongoDB 가 필요한 통합 테스트의 공통 베이스.
 *
 * <p>{@code @Tag("slow")} 이므로 {@code ./gradlew test} 에서는 제외되고
 * {@code ./gradlew integrationTest} 에서만 돕니다. <b>Docker 데몬이 필요합니다.</b>
 *
 * <p>컨테이너는 {@code static} 이라 클래스당 한 번만 뜨고,
 * {@code ~/.testcontainers.properties} 에 {@code testcontainers.reuse.enable=true}
 * 를 넣으면 실행 간에도 재사용됩니다 (반복 실행이 훨씬 빨라집니다).
 */
@Tag("slow")
@Testcontainers
@ActiveProfiles("local")
@SpringBootTest
public abstract class ChatIntegrationTestSupport {

    protected static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                    .withExposedPorts(6379)
                    .withReuse(true);

    /**
     * MongoDBContainer 는 단일 노드 replica set 으로 뜹니다.
     * 지금은 필요 없지만, Phase 3 에서 Change Streams 를 실험한다면 그때 필요합니다.
     */
    protected static final MongoDBContainer MONGO =
            new MongoDBContainer(DockerImageName.parse("mongo:7"))
                    .withReuse(true);

    static {
        REDIS.start();
        MONGO.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.data.mongodb.uri",
                () -> MONGO.getReplicaSetUrl("kakao_msg_test"));
        // Kafka 없이 돌리기 위해 프로듀서가 붙지 못하는 주소를 줍니다.
        // 발행 실패는 로그만 남고 저장을 되돌리지 않으므로 테스트에 영향이 없습니다.
        registry.add("spring.kafka.bootstrap-servers", () -> "localhost:1");
    }
}
