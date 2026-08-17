// 순수 도메인 모듈.
// Spring 도, 프로토콜(protobuf)도 의존하지 않습니다 — 스프링 컨텍스트 없이
// 단위 테스트할 수 있어야 하고, 전송 포맷이 바뀌어도 흔들리지 않아야 합니다.
dependencies {
    api("com.kakaoclone:common-java:1.0.0-SNAPSHOT")
    compileOnly("jakarta.persistence:jakarta.persistence-api")
}
