# syntax=docker/dockerfile:1

FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN ./gradlew --no-daemon dependencies > /dev/null
COPY src src
RUN ./gradlew --no-daemon bootJar -x test && cp build/libs/*-1.0.jar /app.jar

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 app && mkdir -p /media && chown app /media
USER app
COPY --from=build /app.jar /app/app.jar
ENV VIDEO_HOME=/media/
VOLUME ["/media"]
EXPOSE 8082
HEALTHCHECK --interval=30s --timeout=3s --start-period=30s \
  CMD ["sh", "-c", "exec 3<>/dev/tcp/127.0.0.1/8082 && printf 'GET /actuator/health/liveness HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q UP <&3"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
