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
     * ARCHITECTURE.md §6-A — 다만 이 서비스에서는 <b>선제적 가드</b>입니다.
     *
     * <p>메시지 저장이 MongoDB 단일 도큐먼트 쓰기로 바뀌면서 이 경로에는
     * 트랜잭션이 아예 없어졌습니다. 지킬 대상이 없으니 지금은 통과만 합니다
     * ({@code allowEmptyShould(true)}).
     *
     * <p>그래도 남겨두는 이유: 나중에 "메시지 저장 + 방 메타 갱신을 원자적으로"
     * 같은 요구가 생겨 Mongo 멀티 도큐먼트 트랜잭션을 도입하는 순간,
     * 같은 함정이 그대로 되살아납니다. 그때 이 규칙이 먼저 잡습니다.
     *
     * <p>실제로 이 규칙이 일하는 곳은 MySQL 을 쓰는 talkstack-api 입니다.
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

    /**
     * 도메인이 저장소 종류를 모르게 유지합니다.
     *
     * <p>{@code Message} 는 MySQL 시절에도 불변 POJO 였고 MongoDB 로 옮긴 뒤에도
     * 그대로였습니다 — 저장소 교체가 도메인에 한 줄도 닿지 않았다는 뜻입니다.
     * 매핑은 {@code MessageDocument} 가 전담합니다.
     */
    @ArchTest
    static final ArchRule 도메인은_몽고DB를_모른다 = noClasses()
            .that().resideInAnyPackage("..chat.domain..", "..application..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework.data.mongodb..",
                    "com.mongodb..")
            .because("저장소 교체가 도메인·유스케이스에 닿지 않아야 합니다");

    @ArchTest
    static final ArchRule 프로토콜_변환은_presentation_과_infrastructure_에서만 = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAPackage("com.kakaoclone.protocol.chat..")
            .because("application 은 도메인 타입만 다룹니다. 프로토콜 변환은 경계에서 끝냅니다");
}
