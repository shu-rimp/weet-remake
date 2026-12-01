# ---- build: 서버(ARM)에서 바로 빌드한다. 테스트는 Testcontainers가 Docker를 써야 해서 여기서는 돌리지 않는다
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# 의존성 먼저 받아서 레이어 캐시: 소스만 바뀌면 이 단계는 다시 하지 않는다
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null

COPY src src
RUN ./gradlew --no-daemon bootJar -x test \
 && cp "$(ls build/libs/*.jar | grep -v plain)" app.jar

# ---- run
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 1001 app
COPY --from=build /workspace/app.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
