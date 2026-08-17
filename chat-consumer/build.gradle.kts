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

// Dockerfile 이 이름으로 복사하므로 고정합니다.
// jar 를 끄지 않으면 build/libs 에 app.jar 와 *-plain.jar 두 개가 생깁니다.
tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") {
    archiveFileName.set("app.jar")
}
tasks.named<Jar>("jar") {
    enabled = false
}
