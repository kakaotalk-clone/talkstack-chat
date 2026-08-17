plugins {
    java
    id("org.springframework.boot") version "3.3.5" apply false
    id("io.spring.dependency-management") version "1.1.6"
}

allprojects {
    group = "com.kakaoclone"
    version = "0.0.1-SNAPSHOT"

    repositories {
        // kakao-protocol 을 로컬 ~/.m2 에서 가져옵니다 (원격 저장소 없음)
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

    tasks.withType<Test>().configureEach {
        useJUnitPlatform {
            excludeTags("slow")
        }
        systemProperty("file.encoding", "UTF-8")
        testLogging {
            events("passed", "skipped", "failed")
        }
    }

    tasks.register<Test>("integrationTest") {
        description = "Testcontainers 가 필요한 통합 테스트 (Docker 필요)"
        group = "verification"
        testClassesDirs = the<SourceSetContainer>()["test"].output.classesDirs
        classpath = the<SourceSetContainer>()["test"].runtimeClasspath
        useJUnitPlatform {
            includeTags("slow")
        }
        systemProperty("file.encoding", "UTF-8")
        shouldRunAfter(tasks.named("test"))
    }
}
