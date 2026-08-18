plugins {
    java
    id("org.springframework.boot") version "3.3.5" apply false
    id("io.spring.dependency-management") version "1.1.6"
}

// Boot 3.3.5 의 기본값은 1.19.8 (docker-java 3.3.6) 이고, 이 조합은 Docker Engine
// API 1.32 로 접속합니다. Docker 29.x 는 1.40 미만을 거부하므로 컨테이너가 아예 뜨지 않습니다.
val testcontainersVersion = "1.21.4"

allprojects {
    group = "com.kakaoclone"
    version = "0.0.1-SNAPSHOT"

    repositories {
        // talkstack-protocol 은 로컬 ~/.m2 에서 가져옵니다 (원격 저장소 없음)
        mavenLocal()
        mavenCentral()
    }
}

subprojects {
    // java-library : chat-domain 이 common-java 를 api 로 노출해
    // chat-app / chat-consumer 가 별도 선언 없이 쓰게 합니다
    apply(plugin = "java-library")
    apply(plugin = "io.spring.dependency-management")

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(17))
        }
    }

    // Boot BOM 이 관리하는 Testcontainers 버전을 덮어씁니다.
    // BOM import 보다 먼저 설정해야 적용됩니다.
    // Gradle 의 platform() BOM 으로는 안 됩니다 — dependency-management 플러그인이
    // 더 우선하므로 이 프로퍼티를 바꿔야 합니다.
    extra["testcontainers.version"] = testcontainersVersion

    the<io.spring.gradle.dependencymanagement.dsl.DependencyManagementExtension>().apply {
        imports {
            mavenBom(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES)
        }
    }

    dependencies {
        "compileOnly"("org.projectlombok:lombok")
        "annotationProcessor"("org.projectlombok:lombok")
        "testCompileOnly"("org.projectlombok:lombok")
        "testAnnotationProcessor"("org.projectlombok:lombok")

        "testImplementation"("org.springframework.boot:spring-boot-starter-test")
        "testImplementation"("com.tngtech.archunit:archunit-junit5:1.3.0")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.add("-parameters")
    }

    // ★ 여기에 excludeTags 를 넣으면 안 됩니다.
    //   configureEach 는 integrationTest 에도 적용되므로 include 와 exclude 가
    //   동시에 걸려 아무것도 매칭되지 않고 "0건 실행 후 성공"이 됩니다.
    //   공통 설정만 두고, 태그 필터는 각 태스크에서 지정합니다.
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        systemProperty("file.encoding", "UTF-8")
        testLogging {
            events("passed", "skipped", "failed")
        }
    }

    tasks.named<Test>("test") {
        useJUnitPlatform {
            excludeTags("slow")
        }
    }

    // ★ 태스크 설정 블록 안에서는 리시버가 Test 라 the<SourceSetContainer>() 가
    //   Project 로 해석되지 않습니다. 반드시 밖에서 잡아두고 넘겨야 합니다.
    //   이걸 빠뜨리면 classpath 가 비어 "테스트 0건 실행 후 성공"이 됩니다.
    val testSourceSet = the<SourceSetContainer>()["test"]

    tasks.register<Test>("integrationTest") {
        description = "Testcontainers 가 필요한 통합 테스트 (Docker 필요)"
        group = "verification"
        testClassesDirs = testSourceSet.output.classesDirs
        classpath = testSourceSet.runtimeClasspath
        useJUnitPlatform {
            includeTags("slow")
        }
        systemProperty("file.encoding", "UTF-8")
        testLogging {
            events("passed", "skipped", "failed")
            // Testcontainers 가 Docker 환경을 찾는 과정은 테스트 stdout 으로 나갑니다.
            // 이걸 켜두지 않으면 컨테이너가 안 뜰 때 원인을 볼 수 없습니다.
            showStandardStreams = true
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
        shouldRunAfter(tasks.named("test"))
    }
}
