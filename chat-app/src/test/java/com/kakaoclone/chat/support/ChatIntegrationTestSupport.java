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
        // Kafka 없이 돌립니다. 발행 실패는 저장을 되돌리지 않으므로 검증에 영향이 없습니다.
        registry.add("spring.kafka.bootstrap-servers", () -> "localhost:1");

        // ★ 이걸 짧게 잡지 않으면 테스트가 통째로 멈춥니다.
        //   KafkaTemplate.send() 는 토픽 메타데이터를 못 받으면 max.block.ms
        //   (기본 60초) 동안 호출 스레드를 붙잡습니다. 읽음 처리마다 60초씩
        //   걸려 7개 테스트에 7분이 걸렸습니다.
        registry.add("spring.kafka.producer.properties.max.block.ms", () -> "300");
        registry.add("spring.kafka.producer.properties.delivery.timeout.ms", () -> "1000");
        registry.add("spring.kafka.producer.properties.request.timeout.ms", () -> "500");

        // ★ gRPC 서버를 끕니다(-1 = 비활성).
        //   켜두면 개발 중 bootRun 으로 띄워둔 chat-app 과 9095 를 놓고 충돌해
        //   "Address already in use" 로 컨텍스트가 아예 못 뜹니다.
        //   이 테스트들은 gRPC 진입점을 쓰지 않고 서비스 계층을 직접 호출합니다.
        registry.add("grpc.server.port", () -> "-1");

        // 방 멤버 조회 gRPC 도 쓰지 않습니다 (붙지 못하는 주소로 고정)
        registry.add("grpc.client.room-service.address", () -> "static://localhost:1");
    }
}
