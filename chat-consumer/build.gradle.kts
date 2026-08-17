plugins {
    id("org.springframework.boot")
}

// Kafka 컨슈머 전용 프로세스.
// chat-app 을 의존하지 않습니다 — Phase 4 에서 7번째 리포로 떼어낼 수 있도록
// 모듈 경계를 지킵니다.
dependencies {
    implementation(project(":chat-domain"))

    implementation(platform("io.grpc:grpc-bom:1.63.0"))
    implementation("com.kakaoclone:gen-java:1.0.0-SNAPSHOT")

    implementation("org.springframework.boot:spring-boot-starter")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("io.micrometer:micrometer-registry-prometheus")
    implementation("org.springframework.kafka:spring-kafka")
}
