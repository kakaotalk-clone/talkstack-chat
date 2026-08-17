plugins {
    id("org.springframework.boot")
}

dependencies {
    implementation(project(":chat-domain"))

    // gRPC 아티팩트 버전을 한 곳으로 강제 (혼합되면 InternalGlobalInterceptors 오류)
    implementation(platform("io.grpc:grpc-bom:1.63.0"))
    implementation("com.kakaoclone:gen-java:1.0.0-SNAPSHOT")
    implementation("net.devh:grpc-server-spring-boot-starter:3.1.0.RELEASE")

    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.kafka:spring-kafka")

    runtimeOnly("com.mysql:mysql-connector-j")
    runtimeOnly("com.h2database:h2")

    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:mysql")
    testImplementation("org.awaitility:awaitility")
}
