# 멀티모듈이므로 MODULE 로 어떤 부트 JAR 을 담을지 고릅니다.
#   docker build --build-arg MODULE=chat-app      .
#   docker build --build-arg MODULE=chat-consumer .
#
# 호스트에서 미리 빌드한 JAR 을 담기만 합니다 (talkstack-protocol 이 로컬 ~/.m2 에 있으므로).
# 사전: ./gradlew bootJar
FROM eclipse-temurin:17-jre-alpine

ARG MODULE=chat-app
WORKDIR /app
COPY ${MODULE}/build/libs/app.jar app.jar

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseZGC"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
