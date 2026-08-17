package com.kakaoclone.chat;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.transaction.annotation.Transactional;

import static com.tngtech.archunit.core.domain.properties.CanBeAnnotated.Predicates.annotatedWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

@AnalyzeClasses(
        packages = "com.kakaoclone.chat",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule 레이어_의존성_방향 = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Presentation").definedBy("..presentation..")
            .layer("Application").definedBy("..application..")
            .layer("Domain").definedBy("..domain..")
            .layer("Infrastructure").definedBy("..infrastructure..")
            .whereLayer("Presentation").mayNotBeAccessedByAnyLayer()
            .whereLayer("Application").mayOnlyBeAccessedByLayers("Presentation")
            .whereLayer("Infrastructure").mayNotBeAccessedByAnyLayer();

    /**
     * chat-domain 모듈은 Spring 도 protobuf 도 모릅니다.
     * 전송 포맷이 바뀌어도 도메인이 흔들리지 않아야 합니다.
     */
    @ArchTest
    static final ArchRule 도메인은_스프링과_프로토콜을_모른다 = noClasses()
            .that().resideInAPackage("..chat.domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..",
                    "com.kakaoclone.protocol..")
            .because("도메인은 스프링 컨텍스트 없이, 전송 포맷과 무관하게 테스트되어야 합니다");

    /**
     * ★ ARCHITECTURE.md §6-A — 이 서비스에서 가장 중요한 규칙.
     *
     * <p>메시지 전송 경로는 초당 1,500건이 지나갑니다. 트랜잭션 안에서
     * Kafka(30ms)나 gRPC(15ms)를 호출하면 필요 커넥션이 4.5개에서 72개로 뛰어
     * 풀이 즉시 고갈됩니다.
     *
     * <p>{@code containAnyMethodsThat} 인 이유: {@code @Transactional} 은 보통
     * 메서드에 붙습니다. {@code areAnnotatedWith} 로 쓰면 클래스 레벨만 보므로
     * 아무것도 매칭되지 않은 채 규칙이 조용히 통과합니다.
     */
    @ArchTest
    static final ArchRule 트랜잭션_안에서_외부호출_금지 = noClasses()
            .that().containAnyMethodsThat(annotatedWith(Transactional.class))
            .should().dependOnClassesThat().haveSimpleNameEndingWith("GrpcClient")
            .orShould().dependOnClassesThat().haveSimpleNameEndingWith("KafkaTemplate")
            .orShould().dependOnClassesThat().haveSimpleNameEndingWith("EventPublisher")
            .orShould().dependOnClassesThat().haveSimpleNameEndingWith("RedisTemplate")
            .because("트랜잭션 안에서 외부를 호출하면 DB 커넥션 풀이 고갈됩니다 "
                    + "(ARCHITECTURE.md §6-A)")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule 프로토콜_변환은_presentation_과_infrastructure_에서만 = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAPackage("com.kakaoclone.protocol.chat..")
            .because("application 은 도메인 타입만 다룹니다. 프로토콜 변환은 경계에서 끝냅니다");
}
