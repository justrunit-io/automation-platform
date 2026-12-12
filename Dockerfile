# Build context: repository root (see docker-compose.yml).
# /Dockerfile and server/Dockerfile are two copies of this recipe. Keep them the same.
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /build
COPY pom.xml .
COPY server/pom.xml server/pom.xml
COPY agent/pom.xml agent/pom.xml
# Prefetch deps for better layer caching (ignore failures if parent modules need sources)
RUN mvn -pl server -am dependency:go-offline -B || true
COPY server ./server
COPY agent ./agent
RUN mvn -pl server -am -DskipTests package -B \
 && cp server/target/automation-server-*.jar /build/app.jar

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN apk add --no-cache wget \
 && addgroup -S app && adduser -S -G app app \
 && mkdir -p /app/data/artifacts && chown -R app:app /app
COPY --from=build /build/app.jar /app/app.jar
USER app
EXPOSE 8080
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0"
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=12 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health/liveness | grep -q UP || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
