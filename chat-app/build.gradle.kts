plugins {
    id("org.springframework.boot")
}

dependencies {
    implementation(project(":chat-domain"))

    // gRPC 아티팩트 버전을 한 곳으로 강제 (혼합되면 InternalGlobalInterceptors 오류)
    implementation(platform("io.grpc:grpc-bom:1.63.0"))
    implementation("com.kakaoclone:gen-java:1.0.0-SNAPSHOT")
    implementation("net.devh:grpc-server-spring-boot-starter:3.1.0.RELEASE")
    // api 의 RoomService 호출 (방 멤버 조회, 캐시 미스 시에만)
    implementation("net.devh:grpc-client-spring-boot-starter:3.1.0.RELEASE")

    // ★ 메시지는 MongoDB.
    //   단건 append + 조인 없음 + 트랜잭션 불필요 → 관계형이 줄 수 있는 게 없습니다.
    //   대신 네이티브 샤딩·유연한 스키마·TTL 인덱스를 얻습니다.
    //   users/friends/rooms 는 talkstack-api 가 MySQL 로 다룹니다 (트랜잭션 필요).
    implementation("org.springframework.boot:spring-boot-starter-data-mongodb")

    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.kafka:spring-kafka")

    // 이 서비스는 gRPC 로만 요청을 받지만, HTTP 서버는 필요합니다 —
    // actuator 의 /health 와 /prometheus 를 노출해야 Phase 4 부하테스트에서
    // 스레드·처리량을 관찰할 수 있습니다. 이게 없으면 Prometheus 가 긁을 대상이 없습니다.
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("io.micrometer:micrometer-registry-prometheus")

    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:mongodb")
    testImplementation("org.awaitility:awaitility")
}

// Dockerfile 이 이름으로 복사하므로 고정합니다.
// jar 를 끄지 않으면 build/libs 에 app.jar 와 *-plain.jar 두 개가 생깁니다.
tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") {
    archiveFileName.set("app.jar")
}
tasks.named<Jar>("jar") {
    enabled = false
}
