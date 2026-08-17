plugins {
    id("org.springframework.boot")
}

dependencies {
    implementation(project(":chat-domain"))

    // gRPC 아티팩트 버전을 한 곳으로 강제 (혼합되면 InternalGlobalInterceptors 오류)
    implementation(platform("io.grpc:grpc-bom:1.63.0"))
    implementation("com.kakaoclone:gen-java:1.0.0-SNAPSHOT")
    implementation("net.devh:grpc-server-spring-boot-starter:3.1.0.RELEASE")

    // ★ 메시지는 MongoDB.
    //   단건 append + 조인 없음 + 트랜잭션 불필요 → 관계형이 줄 수 있는 게 없습니다.
    //   대신 네이티브 샤딩·유연한 스키마·TTL 인덱스를 얻습니다.
    //   users/friends/rooms 는 kakao-api 가 MySQL 로 다룹니다 (트랜잭션 필요).
    implementation("org.springframework.boot:spring-boot-starter-data-mongodb")

    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.kafka:spring-kafka")

    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:mongodb")
    testImplementation("org.awaitility:awaitility")
}
